package com.princeofworld.tvremote

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Android TV DIAL transport; all requests are sent to the selected TV's LAN address. */
internal object AndroidTvAppLauncher {
    fun launch(host: String, app: TVApp) {
        val appName = URLEncoder.encode(app.androidDialName, "UTF-8")
        val connection = URL("http://$host:8008/apps/$appName").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 4000
            connection.readTimeout = 5000
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("${app.label} launch was rejected by Android TV (HTTP $code).")
        } finally {
            connection.disconnect()
        }
    }
}
