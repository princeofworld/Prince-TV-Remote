package com.princeofworld.tvremote

import android.content.Context
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Samsung Smart TV local remote-control channel.
 * First pairing requires approval on the TV; the returned token is stored per TV.
 */
internal class SamsungRemoteClient(context: Context, private val host: String) {
    private val preferences = context.applicationContext.getSharedPreferences("tv_remote", Context.MODE_PRIVATE)

    fun connect(): Session {
        val token = preferences.getString("samsung_token_$host", null)
        connectOnPort(8002, true, token)?.let { return it }
        return connectOnPort(8001, false, token)
            ?: throw IllegalStateException("Samsung TV did not approve or accept the remote connection. Check the TV permission prompt and network settings.")
    }

    private fun connectOnPort(port: Int, tls: Boolean, token: String?): Session? {
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        val latch = CountDownLatch(1)
        val connected = AtomicBoolean(false)
        val receivedToken = AtomicReference<String?>(null)
        val encodedName = URLEncoder.encode(
            Base64.encodeToString("Prince TV Remote".toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
            "UTF-8"
        )
        val scheme = if (tls) "wss" else "ws"
        val tokenQuery = token?.let { "&token=${URLEncoder.encode(it, "UTF-8")}" } ?: ""
        val request = Request.Builder()
            .url("$scheme://$host:$port/api/v2/channels/samsung.remote.control?name=$encodedName$tokenQuery")
            .build()

        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val message = JSONObject(text)
                    when (message.optString("event")) {
                        "ms.channel.connect" -> {
                            receivedToken.set(
                                message.optJSONObject("data")?.optString("token")
                                    ?.takeIf { it.isNotBlank() && it != "null" }
                            )
                            connected.set(true)
                            latch.countDown()
                        }
                        "ms.channel.unauthorized" -> Unit
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                latch.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!connected.get()) latch.countDown()
            }
        })

        val completed = latch.await(35, TimeUnit.SECONDS)
        if (!completed || !connected.get()) {
            socket.cancel()
            client.dispatcher.executorService.shutdown()
            return null
        }
        receivedToken.get()?.let { preferences.edit().putString("samsung_token_$host", it).apply() }
        return Session(socket, client)
    }

    internal class Session(
        private val socket: WebSocket,
        private val client: OkHttpClient
    ) : Closeable {
        fun launchApp(app: TVApp) {
            val appId = app.samsungAppId ?: throw IllegalStateException("${app.label} is not available through the Samsung TV app-launch protocol.")
            val payload = JSONObject().put("method", "ms.channel.emit").put("params", JSONObject()
                .put("event", "ed.apps.launch").put("to", "host")
                .put("data", JSONObject().put("appId", appId).put("action_type", "NATIVE_LAUNCH")))
            check(socket.send(payload.toString())) { "Samsung TV app-launch command could not be sent." }
        }

        fun sendKey(keyCode: Int) {
            val key = keyName(keyCode)
            val payload = JSONObject()
                .put("method", "ms.remote.control")
                .put(
                    "params",
                    JSONObject()
                        .put("Cmd", "Click")
                        .put("DataOfCmd", key)
                        .put("Option", "false")
                        .put("TypeOfRemote", "SendRemoteKey")
                )
            check(socket.send(payload.toString())) { "Samsung TV connection is closed." }
        }

        override fun close() {
            socket.close(1000, "Remote closed")
            client.dispatcher.executorService.shutdown()
        }
    }

    companion object {
        /** Prefer the secure Samsung channel, falling back to legacy plain WebSocket. */
        internal fun preferredApiPort(secureReachable: Boolean, plainReachable: Boolean): Int? = when {
            secureReachable -> 8002
            plainReachable -> 8001
            else -> null
        }

        internal fun keyName(keyCode: Int): String = when (keyCode) {
            19 -> "KEY_UP"
            20 -> "KEY_DOWN"
            21 -> "KEY_LEFT"
            22 -> "KEY_RIGHT"
            23 -> "KEY_ENTER"
            4 -> "KEY_RETURN"
            3 -> "KEY_HOME"
            24 -> "KEY_VOLUP"
            25 -> "KEY_VOLDOWN"
            26 -> "KEY_POWER"
            164 -> "KEY_MUTE"
            166 -> "KEY_CHUP"
            167 -> "KEY_CHDOWN"
            else -> throw IllegalArgumentException("Unsupported Samsung key code: $keyCode")
        }

        internal fun isSamsungApiResponse(body: String): Boolean =
            body.contains("\"device\"") &&
                body.contains("\"remote\"") &&
                body.contains("Samsung", ignoreCase = true)

        private fun isSamsungApiAt(host: String, port: Int, secure: Boolean): Boolean = runCatching {
            val scheme = if (secure) "https" else "http"
            val connection = URL("$scheme://$host:$port/api/v2/").openConnection() as HttpURLConnection
            try {
                if (connection is HttpsURLConnection) {
                    val trustManager = object : X509TrustManager {
                        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
                        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                    }
                    val sslContext = SSLContext.getInstance("TLS").apply {
                        init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
                    }
                    connection.sslSocketFactory = sslContext.socketFactory
                    connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
                connection.connectTimeout = 1200
                connection.readTimeout = 1200
                connection.requestMethod = "GET"
                connection.responseCode in 200..299 &&
                    isSamsungApiResponse(connection.inputStream.bufferedReader().use { it.readText() })
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)

        internal fun detectApiPort(host: String): Int? {
            val secureReachable = isSamsungApiAt(host, 8002, true)
            val plainReachable = !secureReachable && isSamsungApiAt(host, 8001, false)
            return preferredApiPort(secureReachable, plainReachable)
        }

        fun isSamsung(host: String): Boolean = detectApiPort(host) != null
    }
}
