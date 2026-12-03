package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * DIAL (Discovery And Launch) client. All requests go to the selected TV's LAN address;
 * this class deliberately never queries the phone's PackageManager or starts phone intents.
 */
internal class DialRemoteClient(private val host: String) {
    fun launchApp(appName: String) {
        require(appName in APP_NAMES) { "Unsupported TV app: $appName" }
        val encoded = URLEncoder.encode(appName, "UTF-8")
        val connection = URL("http://$host:8008/apps/$encoded").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 2500
            connection.readTimeout = 4000
            connection.doOutput = true
            connection.setRequestProperty("Content-Length", "0")
            val status = connection.responseCode
            if (status !in 200..299 && status != HttpURLConnection.HTTP_NO_CONTENT) {
                throw IllegalStateException("TV DIAL returned HTTP $status")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal val APP_NAMES = setOf("YouTube", "Netflix", "PlayStore", "Chrome", "Instagram")
    }
}
