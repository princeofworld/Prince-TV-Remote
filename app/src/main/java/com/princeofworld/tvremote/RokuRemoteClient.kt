package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL

/** Roku External Control Protocol client. Network access must be enabled on the TV. */
internal class RokuRemoteClient(private val host: String) {
    fun sendAndroidKey(keyCode: Int) {
        val key = when (keyCode) {
            19 -> "Up"
            20 -> "Down"
            21 -> "Left"
            22 -> "Right"
            23 -> "Select"
            4 -> "Back"
            3 -> "Home"
            24 -> "VolumeUp"
            25 -> "VolumeDown"
            else -> throw IllegalArgumentException("Unsupported Roku key code: $keyCode")
        }
        request("POST", "/keypress/$key")
    }

    private fun request(method: String, path: String): String {
        val connection = URL("http://$host:8060$path").openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = method
            connection.connectTimeout = 2500
            connection.readTimeout = 2500
            connection.doInput = true
            if (method == "POST") connection.doOutput = true
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("Roku ECP returned HTTP $code")
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        fun isRoku(host: String): Boolean = runCatching {
            val connection = URL("http://$host:8060/query/device-info").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 900
                connection.readTimeout = 900
                if (connection.responseCode !in 200..299) return false
                val xml = connection.inputStream.bufferedReader().use { it.readText() }
                xml.contains("<device-type>Roku", ignoreCase = true) &&
                    xml.contains("<is-tv>true</is-tv>", ignoreCase = true)
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }
}