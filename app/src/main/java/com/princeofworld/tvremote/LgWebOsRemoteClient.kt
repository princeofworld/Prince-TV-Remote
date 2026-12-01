package com.princeofworld.tvremote

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.Closeable
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** LG webOS SSAP remote. First registration requires the user to approve the prompt on the TV. */
internal class LgWebOsRemoteClient(context: Context, private val host: String) {
    private val preferences = context.applicationContext.getSharedPreferences("tv_remote", Context.MODE_PRIVATE)

    fun connect(): Session {
        val savedKey = preferences.getString("lg_webos_key_$host", null)
        connectOnPort(3001, true, savedKey)?.let { return it }
        return connectOnPort(3000, false, savedKey)
            ?: throw IllegalStateException("LG webOS did not complete registration. Approve the connection prompt on the TV and check local network access.")
    }

    private fun connectOnPort(port: Int, secure: Boolean, savedKey: String?): Session? {
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(trustManager), SecureRandom()) }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustManager)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        val connected = CountDownLatch(1)
        val socketRef = AtomicReference<WebSocket?>(null)
        val newKey = AtomicReference<String?>(null)
        val failed = AtomicReference<Throwable?>(null)
        val scheme = if (secure) "wss" else "ws"
        val request = Request.Builder().url("$scheme://$host:$port/").build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socketRef.set(webSocket)
                val register = JSONObject()
                    .put("type", "register")
                    .put("id", "prince_register")
                    .put("payload", registrationPayload(savedKey))
                webSocket.send(register.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val message = JSONObject(text)
                    when (message.optString("type")) {
                        "registered" -> {
                            newKey.set(message.optJSONObject("payload")?.optString("client-key")?.takeIf { it.isNotBlank() && it != "null" } ?: savedKey)
                            connected.countDown()
                        }
                        "error" -> {
                            failed.set(IllegalStateException(message.optJSONObject("payload")?.optString("error") ?: "LG webOS registration failed"))
                            connected.countDown()
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                failed.set(t)
                connected.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (connected.count > 0) {
                    failed.set(IllegalStateException("LG TV closed the registration channel."))
                    connected.countDown()
                }
            }
        })
        socketRef.set(socket)
        if (!connected.await(30, TimeUnit.SECONDS)) {
            socket.cancel()
            client.dispatcher.executorService.shutdown()
            return null
        }
        if (failed.get() != null || socketRef.get() == null) {
            socket.cancel()
            client.dispatcher.executorService.shutdown()
            return null
        }
        newKey.get()?.let { preferences.edit().putString("lg_webos_key_$host", it).apply() }
        return Session(socket, client)
    }

    internal class Session(private val socket: WebSocket, private val client: OkHttpClient) : Closeable {
        private val requestId = AtomicInteger(0)

        fun sendKey(keyCode: Int) {
            val uri = commandUri(keyCode)
            val message = JSONObject()
                .put("type", "request")
                .put("id", "prince_key_${requestId.incrementAndGet()}")
                .put("uri", uri)
                .put("payload", JSONObject())
            check(socket.send(message.toString())) { "LG webOS connection is closed." }
        }

        override fun close() {
            socket.close(1000, "Remote closed")
            client.dispatcher.executorService.shutdown()
        }
    }

    companion object {
        internal fun commandUri(keyCode: Int): String = when (keyCode) {
            19 -> "ssap://com.webos.service.ime/sendUp"
            20 -> "ssap://com.webos.service.ime/sendDown"
            21 -> "ssap://com.webos.service.ime/sendLeft"
            22 -> "ssap://com.webos.service.ime/sendRight"
            23 -> "ssap://com.webos.service.ime/sendEnter"
            4 -> "ssap://com.webos.service.ime/sendBack"
            3 -> "ssap://system.launcher/launch"
            24 -> "ssap://audio/volumeUp"
            25 -> "ssap://audio/volumeDown"
            else -> throw IllegalArgumentException("Unsupported LG webOS key code: $keyCode")
        }

        internal fun registrationPayload(clientKey: String?): JSONObject {
            val manifest = JSONObject()
                .put("manifestVersion", 1)
                .put("appVersion", "1.0")
                .put("signed", JSONObject()
                    .put("created", "20261201")
                    .put("appId", "com.princeofworld.tvremote")
                    .put("vendorId", "com.princeofworld"))
                .put("permissions", org.json.JSONArray(listOf(
                    "CONTROL_AUDIO", "CONTROL_INPUT_TEXT", "CONTROL_MOUSE_AND_KEYBOARD",
                    "CONTROL_POWER", "LAUNCH", "LAUNCH_WEBAPP", "READ_CURRENT_CHANNEL",
                    "READ_RUNNING_APPS", "READ_TV_CHANNEL_LIST", "WRITE_NOTIFICATION_TOAST"
                )))
            val payload = JSONObject().put("manifest", manifest)
            if (!clientKey.isNullOrBlank()) payload.put("client-key", clientKey)
            return payload
        }
    }
}
