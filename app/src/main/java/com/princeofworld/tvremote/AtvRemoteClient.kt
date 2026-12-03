package com.princeofworld.tvremote

import android.content.Context
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * Small Android TV Remote v2 client. It implements the wire framing and the subset of
 * protobuf messages required for pairing and navigation; no TV-side app or ADB is used.
 */
class AtvRemoteClient(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("tv_remote", Context.MODE_PRIVATE)
    private val clientId: String by lazy {
        preferences.getString("client_id", null) ?: java.util.UUID.randomUUID().toString().also {
            preferences.edit().putString("client_id", it).apply()
        }
    }
    private val password = "PrinceTVRemoteLocal".toCharArray()
    private val keyStore: KeyStore by lazy { loadIdentity() }

    fun beginPairing(host: String): Pairing {
        val socket = createSocket(host, 6467, null)
        socket.soTimeout = 60_000
        val serverCertificate = socket.session.peerCertificates.first() as X509Certificate
        val input = socket.inputStream
        val output = socket.outputStream

        val request = ProtoWriter().apply {
            stringField(1, "atvremote")
            stringField(2, "Prince TV Remote")
        }.toByteArray()
        writeOuter(output, 10, request)
        expect(readOuter(input), 11, "pairing request acknowledgement")

        val encoding = ProtoWriter().apply {
            varintField(1, 3)
            varintField(2, 6)
        }.toByteArray()
        val options = ProtoWriter().apply {
            bytesField(1, encoding)
            varintField(3, 1)
        }.toByteArray()
        writeOuter(output, 20, options)
        expect(readOuter(input), 20, "TV pairing options")

        val configuration = ProtoWriter().apply {
            bytesField(1, encoding)
            varintField(2, 1)
        }.toByteArray()
        writeOuter(output, 30, configuration)
        expect(readOuter(input), 31, "TV pairing configuration acknowledgement")

        return Pairing(host, socket, serverCertificate, input, output)
    }

    inner class Pairing internal constructor(
        private val host: String,
        private val socket: SSLSocket,
        private val serverCertificate: X509Certificate,
        private val input: InputStream,
        private val output: OutputStream
    ) : Closeable {
        fun finish(pin: String): RemoteSession {
            val normalized = pin.trim().uppercase()
            require(normalized.matches(Regex("[0-9A-F]{6}"))) { "Enter the six-character code shown on the TV." }
            val secret = pairingSecret(normalized, serverCertificate)
            val secretMessage = ProtoWriter().apply { bytesField(1, secret) }.toByteArray()
            writeOuter(output, 40, secretMessage)
            val response = readOuter(input)
            expect(response, 41, "pairing confirmation")
            val ack = response.firstOrNull { it.number == 41 }?.bytes?.let(::parseFields)
            val acknowledgedSecret = ack?.firstOrNull { it.number == 1 }?.bytes
            if (acknowledgedSecret != null && !acknowledgedSecret.contentEquals(secret)) {
                throw IllegalStateException("The TV returned an invalid pairing confirmation.")
            }
            socket.close()
            preferences.edit().putString("pin_${host}", fingerprint(serverCertificate)).apply()
            return connect(host)
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }

    fun pairedFingerprint(host: String): String? = preferences.getString("pin_${host}", null)

    fun connect(host: String, expectedFingerprint: String? = null): RemoteSession {
        val expected = expectedFingerprint ?: pairedFingerprint(host)
            ?: throw IllegalStateException("This TV has not been paired on this phone.")
        val socket = createSocket(host, 6466, expected)
        socket.soTimeout = 30_000
        val session = RemoteSession(socket)
        session.start()
        // Bind the already-verified TV identity to its current IP after DHCP changes.
        preferences.edit().putString("pin_${host}", expected).apply()
        return session
    }

    inner class RemoteSession internal constructor(private val socket: SSLSocket) : Closeable {
        private val output = socket.outputStream
        @Volatile private var active = 0
        @Volatile private var closed = false
        private val ready = java.util.concurrent.CountDownLatch(1)

        fun start() {
            Thread({
                try {
                    while (!closed) {
                        val fields = readDelimited(socket.inputStream)?.let(::parseFields) ?: break
                        val configure = fields.firstOrNull { it.number == 1 }
                        if (configure != null) {
                            val configureFields = parseFields(configure.bytes ?: ByteArray(0))
                            val supported = configureFields.firstOrNull { it.number == 1 }?.numberValue?.toInt() ?: 0
                            active = supported and REQUESTED_FEATURES
                            val deviceInfo = ProtoWriter().apply {
                                stringField(1, android.os.Build.MODEL ?: "Android")
                                stringField(2, android.os.Build.MANUFACTURER ?: "Android")
                                varintField(3, 1) // Android client
                                stringField(4, android.os.Build.VERSION.RELEASE ?: "1")
                                stringField(5, "Prince TV Remote")
                                stringField(6, "1.0.0")
                            }.toByteArray()
                            val configReply = ProtoWriter().apply {
                                varintField(1, active.toLong())
                                bytesField(2, deviceInfo)
                            }.toByteArray()
                            sendRemote(1, configReply)
                        }
                        // The TV's SET_ACTIVE (field 2) is an empty notification.
                        // The phone must reply with the negotiated feature bitmask; an empty
                        // reply leaves some Android TV Remote Service versions waiting forever.
                        if (fields.any { it.number == 2 }) {
                            val activeReply = ProtoWriter().apply {
                                varintField(1, active.toLong())
                            }.toByteArray()
                            sendRemote(2, activeReply)
                            ready.countDown()
                        }
                        // Some Remote Service builds emit REMOTE_START after SET_ACTIVE.
                        // Accept it as a readiness signal too; it does not enable extra features.
                        if (fields.any { it.number == 40 }) {
                            ready.countDown()
                        }
                        val ping = fields.firstOrNull { it.number == 8 }
                        if (ping != null) {
                            val pingValue = parseFields(ping.bytes ?: ByteArray(0))
                                .firstOrNull { it.number == 1 }?.numberValue ?: 0L
                            sendRemote(9, ProtoWriter().apply { varintField(1, pingValue) }.toByteArray())
                        }
                        if (fields.any { it.number == 3 }) {
                            throw IllegalStateException("TV reported a remote protocol error.")
                        }
                    }
                } catch (_: Exception) {
                    // A closed or sleeping TV ends the remote session; callers see controls stop responding.
                } finally {
                    closed = true
                    ready.countDown()
                    runCatching { socket.close() }
                }
            }, "tv-remote-reader").apply { isDaemon = true }.start()
            if (!ready.await(15, java.util.concurrent.TimeUnit.SECONDS)) {
                close()
                throw IllegalStateException("TV did not finish the remote connection handshake.")
            }
            if (closed) throw IllegalStateException("TV closed the remote connection.")
        }

        @Synchronized
        fun sendKey(keyCode: Int) {
            check(!closed) { "Remote connection is closed. Pair and connect again." }
            val key = ProtoWriter().apply {
                varintField(1, keyCode.toLong())
                varintField(2, 3) // SHORT key press
            }.toByteArray()
            sendRemote(10, key)
        }

        @Synchronized
        private fun sendRemote(field: Int, payload: ByteArray) {
            val writer = ProtoWriter().apply { bytesField(field, payload) }
            writeDelimited(output, writer.toByteArray())
        }

        override fun close() {
            closed = true
            runCatching { socket.close() }
        }
    }

    private fun createSocket(host: String, port: Int, expectedFingerprint: String?): SSLSocket {
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, password)
        }.keyManagers
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                val cert = chain?.firstOrNull() ?: throw java.security.cert.CertificateException("TV did not present a certificate")
                if (expectedFingerprint != null && fingerprint(cert) != expectedFingerprint) {
                    throw java.security.cert.CertificateException("TV certificate changed since pairing.")
                }
            }
        }
        val context = SSLContext.getInstance("TLS").apply {
            init(keyManagers, arrayOf(trust), SecureRandom())
        }
        val socket = context.socketFactory.createSocket() as SSLSocket
        socket.tcpNoDelay = true
        socket.connect(InetSocketAddress(host, port), 10_000)
        socket.startHandshake()
        return socket
    }

    private fun loadIdentity(): KeyStore {
        val file = java.io.File(appContext.filesDir, "tvremote-client.p12")
        val store = KeyStore.getInstance("PKCS12")
        if (file.exists()) {
            file.inputStream().use { store.load(it, password) }
            if (store.containsAlias(KEY_ALIAS)) {
                val existing = store.getCertificate(KEY_ALIAS) as? X509Certificate
                // The previous app used one shared certificate subject on every phone.
                // Reissue that legacy identity once so TVs can pair multiple phones.
                if (existing?.subjectX500Principal?.name != "CN=Prince TV Remote") return store
                store.deleteEntry(KEY_ALIAS)
            }
        } else store.load(null, password)

        val pair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.generateKeyPair()
        val name = X500Name("CN=Prince TV Remote $clientId")
        val now = System.currentTimeMillis()
        val certificateHolder = JcaX509v3CertificateBuilder(
            name, BigInteger.valueOf(now), Date(now - 86_400_000L),
            Date(now + 3_153_600_000_000L), name, pair.public
        ).build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        val certificate = JcaX509CertificateConverter().getCertificate(certificateHolder)
        store.setKeyEntry(KEY_ALIAS, pair.private, password, arrayOf(certificate))
        file.outputStream().use { store.store(it, password) }
        return store
    }

    private fun pairingSecret(code: String, server: X509Certificate): ByteArray {
        val clientKey = (keyStore.getCertificate(KEY_ALIAS).publicKey as? RSAPublicKey)
            ?: error("Client certificate is not RSA.")
        val serverKey = (server.publicKey as? RSAPublicKey)
            ?: error("TV certificate is not RSA.")
        val codeBytes = ByteArray(3) { i -> code.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(unsigned(clientKey.modulus))
            update(unsigned(clientKey.publicExponent))
            update(unsigned(serverKey.modulus))
            update(unsigned(serverKey.publicExponent))
            update(codeBytes, 1, 2)
        }.digest()
        require(digest[0] == codeBytes[0]) { "The code check failed. Recheck the six characters shown on the TV." }
        return digest
    }

    private fun unsigned(value: BigInteger): ByteArray {
        val bytes = value.toByteArray()
        return if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, bytes.size) else bytes
    }

    private fun fingerprint(certificate: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }

    private fun expect(fields: List<PField>, number: Int, label: String) {
        val status = fields.firstOrNull { it.number == 2 }?.numberValue
        if (status != null && status != 200L) throw IllegalStateException("TV rejected $label (status $status).")
        if (fields.none { it.number == number }) throw IllegalStateException("Unexpected TV response during $label.")
    }

    private fun readOuter(input: InputStream): List<PField> {
        return try {
            parseFields(
                readDelimited(input)
                    ?: throw EOFException("The TV ended the pairing TLS session before replying.")
            )
        } catch (error: EOFException) {
            throw IllegalStateException(
                "TV closed the pairing session before its protocol acknowledgement. " +
                    "Check that Android TV Remote Service is enabled and running, wake the TV, " +
                    "then restart the TV and retry. If it still fails, reset the TV's " +
                    "Android TV Remote Service app data and retry pairing.",
                error
            )
        }
    }

    private fun writeOuter(output: OutputStream, payloadField: Int, payload: ByteArray) {
        val outer = ProtoWriter().apply {
            varintField(1, 2)
            varintField(2, 200)
            bytesField(payloadField, payload)
        }
        writeDelimited(output, outer.toByteArray())
    }

    private data class PField(val number: Int, val wire: Int, val numberValue: Long = 0, val bytes: ByteArray? = null)

    private fun parseFields(data: ByteArray): List<PField> {
        val result = ArrayList<PField>()
        var index = 0
        while (index < data.size) {
            val tag = readVarint(data, index)
            index = tag.second
            val number = (tag.first.toInt() ushr 3)
            val wire = (tag.first.toInt() and 7)
            when (wire) {
                0 -> {
                    val value = readVarint(data, index)
                    result += PField(number, wire, value.first)
                    index = value.second
                }
                1 -> { require(index + 8 <= data.size); result += PField(number, wire); index += 8 }
                2 -> {
                    val length = readVarint(data, index)
                    index = length.second
                    val size = length.first.toInt()
                    require(size >= 0 && index + size <= data.size)
                    result += PField(number, wire, bytes = data.copyOfRange(index, index + size))
                    index += size
                }
                5 -> { require(index + 4 <= data.size); result += PField(number, wire); index += 4 }
                else -> throw IllegalArgumentException("Unsupported protobuf wire type $wire")
            }
        }
        return result
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int> {
        var value = 0L
        var shift = 0
        var index = start
        while (index < data.size && shift < 64) {
            val b = data[index++].toInt() and 0xff
            value = value or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return value to index
            shift += 7
        }
        throw IllegalArgumentException("Invalid protobuf varint.")
    }

    private fun readDelimited(input: InputStream): ByteArray? {
        val first = input.read()
        if (first < 0) return null
        var length = (first and 0x7f).toLong()
        var shift = 7
        var b = first
        while (b and 0x80 != 0) {
            b = input.read()
            if (b < 0 || shift >= 35) throw EOFException("Invalid protobuf length prefix.")
            length = length or ((b and 0x7f).toLong() shl shift)
            shift += 7
        }
        require(length in 0..1_048_576) { "Invalid protobuf message length." }
        val bytes = ByteArray(length.toInt())
        var offset = 0
        while (offset < bytes.size) {
            val count = input.read(bytes, offset, bytes.size - offset)
            if (count < 0) throw EOFException("Truncated protobuf message.")
            offset += count
        }
        return bytes
    }

    private fun writeDelimited(output: OutputStream, bytes: ByteArray) {
        var value = bytes.size
        while (value and 0x7f.inv() != 0) {
            output.write((value and 0x7f) or 0x80)
            value = value ushr 7
        }
        output.write(value)
        output.write(bytes)
        output.flush()
    }

    private class ProtoWriter {
        private val output = java.io.ByteArrayOutputStream()
        fun varintField(field: Int, value: Long) {
            writeVarint(((field shl 3) or 0).toLong())
            writeVarint(value)
        }
        fun bytesField(field: Int, value: ByteArray) {
            writeVarint(((field shl 3) or 2).toLong())
            writeVarint(value.size.toLong())
            output.write(value)
        }
        fun stringField(field: Int, value: String) = bytesField(field, value.toByteArray(Charsets.UTF_8))
        fun toByteArray(): ByteArray = output.toByteArray()
        private fun writeVarint(input: Long) {
            var value = input
            while (value and 0x7f.inv().toLong() != 0L) {
                output.write(((value.toInt() and 0x7f) or 0x80))
                value = value ushr 7
            }
            output.write(value.toInt())
        }
    }

    private companion object {
        const val KEY_ALIAS = "prince-tv-remote"
        // This client implements ping + key injection only. Do not negotiate
        // power/volume feature channels until their protocol handlers exist.
        const val REQUESTED_FEATURES = 1 or 2
    }
}
