package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL

/** Roku External Control Protocol client. Network access must be enabled on the TV. */
internal class RokuRemoteClient(private val host: String) {
    fun sendAndroidKey(keyCode: Int) {
        request("POST", "/keypress/${keyName(keyCode)}")
    }

    fun launchApp(app: TVApp) {
        val xml = request("GET", "/query/apps")
        val candidates = when (app) {
            TVApp.YOUTUBE -> setOf("youtube")
            TVApp.NETFLIX -> setOf("netflix")
            TVApp.PLAY_STORE -> setOf("play store", "google play")
            TVApp.CHROME -> setOf("chrome")
            TVApp.INSTAGRAM -> setOf("instagram")
        }
        val installed = Regex("""<app\s+id="([^"]+)"[^>]*>([^<]+)</app>""").findAll(xml)
            .firstOrNull { it.groupValues[2].trim().lowercase() in candidates }
            ?: throw IllegalStateException("${app.label} is not installed on this Roku TV.")
        request("POST", "/launch/${installed.groupValues[1]}")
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
        internal fun keyName(keyCode: Int): String = when (keyCode) {
            19 -> "Up"
            20 -> "Down"
            21 -> "Left"
            22 -> "Right"
            23 -> "Select"
            4 -> "Back"
            3 -> "Home"
            24 -> "VolumeUp"
            25 -> "VolumeDown"
            26 -> "PowerOff"
            164 -> "VolumeMute"
            166 -> "ChannelUp"
            167 -> "ChannelDown"
            else -> throw IllegalArgumentException("Unsupported Roku key code: $keyCode")
        }

        /**
         * Roku ECP /query/device-info identifies the manufacturer with <vendor-name>Roku</vendor-name>.
         * It does not guarantee a <device-type>Roku</device-type> element, so checking only that
         * element silently rejects genuine Roku TVs.
         */
        internal fun isRokuDeviceInfo(xml: String): Boolean {
            val vendor = Regex(
                "<vendor-name>\\s*Roku\\s*</vendor-name>",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(xml)
            val isTv = Regex(
                "<is-tv>\\s*true\\s*</is-tv>",
                RegexOption.IGNORE_CASE
            ).containsMatchIn(xml)
            return vendor && isTv
        }

        fun isRoku(host: String): Boolean = runCatching {
            val connection = URL("http://$host:8060/query/device-info").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 1500
                connection.readTimeout = 1500
                if (connection.responseCode !in 200..299) return false
                val xml = connection.inputStream.bufferedReader().use { it.readText() }
                isRokuDeviceInfo(xml)
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(false)
    }
}
