package com.princeofworld.tvremote

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.Closeable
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
internal class LgWebOsRemoteClient(context: Context, private val host: String, private val credentialHost: String = host) {
    private val preferences = context.applicationContext.getSharedPreferences("tv_remote", Context.MODE_PRIVATE)

    fun connect(): Session {
        val savedKey = preferences.getString("lg_webos_key_$credentialHost", null)
        connectOnPort(3001, true, savedKey)?.let { return it }
        return connectOnPort(3000, false, savedKey)
            ?: throw IllegalStateException("LG webOS did not complete registration. Approve the connection prompt on the TV and check local network access.")
    }

    fun hasSavedCredential(): Boolean = !preferences.getString("lg_webos_key_$credentialHost", null).isNullOrBlank()

    fun pairedDeviceId(): String? = preferences.getString("lg_webos_key_$host", null)
        ?.let { java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }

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
        val ready = CountDownLatch(1)
        val failed = AtomicReference<Throwable?>(null)
        val keyResult = AtomicReference<String?>(null)
        val pointerSocket = AtomicReference<WebSocket?>(null)
        val scheme = if (secure) "wss" else "ws"
        val control = client.newWebSocket(Request.Builder().url("$scheme://$host:$port/").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "register").put("id", "prince_register").put("payload", registrationPayload(savedKey)).toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val message = JSONObject(text)
                    when {
                        message.optString("type") == "registered" -> {
                            keyResult.set(message.optJSONObject("payload")?.optString("client-key")?.takeIf { it.isNotBlank() && it != "null" } ?: savedKey)
                            webSocket.send(JSONObject().put("type", "request").put("id", "prince_pointer").put("uri", "ssap://com.webos.service.networkinput/getPointerInputSocket").put("payload", JSONObject()).toString())
                        }
                        message.optString("id") == "prince_pointer" -> {
                            val path = message.optJSONObject("payload")?.optString("socketPath")
                            if (path.isNullOrBlank() || path == "null") {
                                failed.set(IllegalStateException("LG TV did not provide a pointer input socket."))
                                ready.countDown()
                            } else {
                                val pointerUrl = if (path.startsWith("ws://") || path.startsWith("wss://")) path else "$scheme://$host:$port$path"
                                val pointer = client.newWebSocket(Request.Builder().url(pointerUrl).build(), object : WebSocketListener() {
                                    override fun onOpen(webSocket: WebSocket, response: Response) { pointerSocket.set(webSocket); ready.countDown() }
                                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failed.set(t); ready.countDown() }
                                })
                                pointerSocket.set(pointer)
                            }
                        }
                        message.optString("type") == "error" -> {
                            failed.set(IllegalStateException(message.optJSONObject("payload")?.optString("error") ?: "LG webOS registration failed"))
                            ready.countDown()
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failed.set(t); ready.countDown() }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (ready.count > 0) { failed.set(IllegalStateException("LG TV closed the registration channel.")); ready.countDown() } }
        })
        if (!ready.await(30, TimeUnit.SECONDS) || failed.get() != null || pointerSocket.get() == null) {
            control.cancel()
            pointerSocket.get()?.cancel()
            client.dispatcher.executorService.shutdown()
            return null
        }
        keyResult.get()?.let { preferences.edit().putString("lg_webos_key_$host", it).putString("lg_webos_key_$credentialHost", it).apply() }
        return Session(control, pointerSocket.get()!!, client)
    }

    internal class Session(private val control: WebSocket, private val pointer: WebSocket, private val client: OkHttpClient) : Closeable {
        private val requestId = AtomicInteger(0)

        fun sendKey(keyCode: Int) {
            when (keyCode) {
                19 -> sendPointer("UP")
                20 -> sendPointer("DOWN")
                21 -> sendPointer("LEFT")
                22 -> sendPointer("RIGHT")
                23 -> sendPointer("ENTER")
                4 -> sendPointer("BACK")
                3 -> sendPointer("HOME")
                24 -> sendSsap(volumeUri(24))
                25 -> sendSsap(volumeUri(25))
                26 -> sendSsap("ssap://system/turnOff")
                164 -> sendSsap("ssap://audio/setMute", JSONObject().put("mute", true))
                166 -> sendSsap("ssap://tv/channelUp")
                167 -> sendSsap("ssap://tv/channelDown")
                else -> throw IllegalArgumentException("Unsupported LG webOS key code: $keyCode")
            }
        }

        private fun sendPointer(name: String) { check(pointer.send(pointerCommand(name))) { "LG webOS pointer connection is closed." } }

        private fun sendSsap(uri: String, payload: JSONObject = JSONObject()) {
            val message = JSONObject().put("type", "request").put("id", "prince_command_${requestId.incrementAndGet()}").put("uri", uri).put("payload", payload)
            check(control.send(message.toString())) { "LG webOS connection is closed." }
        }

        override fun close() { pointer.close(1000, "Remote closed"); control.close(1000, "Remote closed"); client.dispatcher.executorService.shutdown() }
    }
    companion object {
        /** Prefer the secure webOS SSAP channel, falling back to legacy plain WebSocket. */
        internal fun preferredPort(secureReachable: Boolean, plainReachable: Boolean): Int? = when {
            secureReachable -> 3001
            plainReachable -> 3000
            else -> null
        }

        internal fun pointerCommand(name: String): String {
            require(name in setOf("UP", "DOWN", "LEFT", "RIGHT", "ENTER", "BACK", "HOME"))
            return "type:button\nname:$name\n\n"
        }

        internal fun volumeUri(keyCode: Int): String = when (keyCode) {
            24 -> "ssap://audio/volumeUp"
            25 -> "ssap://audio/volumeDown"
            else -> throw IllegalArgumentException("Unsupported LG webOS volume key code: $keyCode")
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
            val payload = JSONObject().put("pairingType", "PROMPT").put("manifest", manifest)
            if (!clientKey.isNullOrBlank()) payload.put("client-key", clientKey)
            return payload
        }
    }
}
