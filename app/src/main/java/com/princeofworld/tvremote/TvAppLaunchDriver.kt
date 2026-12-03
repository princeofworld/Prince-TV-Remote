package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Sends DIAL launch requests directly to the selected TV over the local network.
 * No phone-side app resolution or launch APIs are used.
 */
internal class TvAppLaunchDriver(private val tvHost: String) {
    fun launch(appName: String) {
        require(appName in SUPPORTED_APPS) { "Unsupported TV app: $appName" }
        val encodedName = URLEncoder.encode(appName, "UTF-8")
        val connection = URL("http://$tvHost:8008/apps/$encodedName").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 2500
            connection.readTimeout = 4000
            connection.doOutput = true
            connection.setRequestProperty("Content-Length", "0")
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IllegalStateException("TV launch endpoint returned HTTP $responseCode")
            }
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private val SUPPORTED_APPS = setOf("YouTube", "Netflix", "PlayStore", "Chrome", "Instagram")
    }
}
