package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL

/** Roku External Control Protocol client. Network access must be enabled on the TV. */
internal class RokuRemoteClient(private val host: String) {
    fun sendAndroidKey(keyCode: Int) {
        request("POST", "/keypress/${keyName(keyCode)}")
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

        fun launch(host: String, appId: String) {
            require(appId.matches(Regex("[0-9]+"))) { "Invalid Roku channel id." }
            val connection = URL("http://$host:8060/launch/$appId").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 2500
                connection.readTimeout = 2500
                connection.doOutput = true
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("Roku app launch failed with HTTP ${connection.responseCode}")
                }
            } finally {
                connection.disconnect()
            }
        }

        internal fun deviceIdentityFromXml(xml: String): String? {
            if (!isRokuDeviceInfo(xml)) return null
            val serial = Regex("<serial-number>\\s*([^<]+)\\s*</serial-number>", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.trim()
            val udn = Regex("<udn>\\s*([^<]+)\\s*</udn>", RegexOption.IGNORE_CASE)
                .find(xml)?.groupValues?.getOrNull(1)?.trim()
            return (serial ?: udn)?.takeIf { it.isNotBlank() }?.let { "roku:$it" }
        }

        fun deviceIdentity(host: String): String? = runCatching {
            val connection = URL("http://$host:8060/query/device-info").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 1500
                connection.readTimeout = 1500
                if (connection.responseCode !in 200..299) return null
                val xml = connection.inputStream.bufferedReader().use { it.readText() }
                deviceIdentityFromXml(xml)
            } finally {
                connection.disconnect()
            }
        }.getOrNull()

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
