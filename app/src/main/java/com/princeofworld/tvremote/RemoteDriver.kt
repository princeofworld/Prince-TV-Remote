package com.princeofworld.tvremote

import android.content.Context
import java.io.Closeable

/** Logical keys shared by every supported TV protocol. */
enum class RemoteKey(val androidCode: Int) {
    UP(19), DOWN(20), LEFT(21), RIGHT(22), OK(23), BACK(4), HOME(3),
    VOLUME_UP(24), VOLUME_DOWN(25), POWER(26), MUTE(164),
    CHANNEL_UP(166), CHANNEL_DOWN(167);

    companion object {
        fun fromAndroidCode(code: Int): RemoteKey =
            entries.firstOrNull { it.androidCode == code }
                ?: throw IllegalArgumentException("Unsupported remote key: $code")
    }
}

enum class AppTarget(val displayName: String, val rokuId: String?) {
    YOUTUBE("YouTube", "837"), NETFLIX("Netflix", "12"),
    PLAY_STORE("Play Store", null), CHROME("Chrome", null), INSTAGRAM("Instagram", null)
}

interface RemoteDriver : Closeable {
    fun sendKey(key: RemoteKey)
    fun launchApp(app: AppTarget)
    /** onPinRequired(true) means this protocol needs a user pairing/approval step. */
    fun connect(ip: String, onPinRequired: (Boolean) -> Unit)
    fun disconnect()
    override fun close() = disconnect()
}

data class PairedTv(
    val ip: String,
    val brand: String,
    val protocol: TvProtocol,
    val displayName: String,
    val deviceId: String = ""
)

/**
 * Persists non-secret device identity only. Protocol credentials remain in the
 * existing protocol clients' per-TV storage; do not duplicate tokens/certificates here.
 */
class PairedDeviceStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("paired_tv_devices", Context.MODE_PRIVATE)

    fun save(device: PairedTv) {
        prefs.edit()
            .putString("last_ip", device.ip)
            .putString("last_brand", device.brand)
            .putString("last_protocol", device.protocol.name)
            .putString("last_name", device.displayName)
            .putString("last_device_id", device.deviceId)
            .putString("credential_ref", device.ip)
            .putLong("paired_at", System.currentTimeMillis())
            .apply()
    }

    fun last(): PairedTv? {
        val ip = prefs.getString("last_ip", null) ?: return null
        val protocol = runCatching { TvProtocol.valueOf(prefs.getString("last_protocol", null) ?: "") }.getOrNull()
            ?: return null
        return PairedTv(
            ip = ip,
            brand = prefs.getString("last_brand", protocol.name) ?: protocol.name,
            protocol = protocol,
            displayName = prefs.getString("last_name", ip) ?: ip,
            deviceId = prefs.getString("last_device_id", "") ?: ""
        )
    }

    fun clear() { prefs.edit().clear().apply() }
}

/** Owns exactly one active protocol driver; switching TVs closes the previous session. */
class TVRemoteService {
    @Volatile private var active: RemoteDriver? = null
    @Volatile var connectedDevice: PairedTv? = null
        private set

    @Synchronized
    fun switchTo(device: PairedTv, driver: RemoteDriver, onPinRequired: (Boolean) -> Unit) {
        active?.disconnect()
        active = driver
        connectedDevice = device
        driver.connect(device.ip) { required ->
            if (required) onPinRequired(true) else onPinRequired(false)
        }
    }

    fun sendKey(key: RemoteKey) {
        checkNotNull(active) { "Connect to a TV first." }.sendKey(key)
    }

    fun launchApp(app: AppTarget) {
        checkNotNull(active) { "Connect to a TV first." }.launchApp(app)
    }

    @Synchronized
    fun disconnect() {
        active?.disconnect()
        active = null
        connectedDevice = null
    }
}

class AndroidTvDriver(context: Context) : RemoteDriver {
    private val client = AtvRemoteClient(context)
    private var session: AtvRemoteClient.RemoteSession? = null
    override fun connect(ip: String, onPinRequired: (Boolean) -> Unit) {
        try {
            session = client.connect(ip)
            onPinRequired(false)
        } catch (error: Exception) {
            if (error.message?.contains("not been paired", ignoreCase = true) == true) onPinRequired(true)
            else throw error
        }
    }
    override fun sendKey(key: RemoteKey) = checkNotNull(session) { "Android TV is not connected." }.sendKey(key.androidCode)
    override fun launchApp(app: AppTarget) { throw UnsupportedOperationException("App launch is not available for this Android TV Remote v2 session yet.") }
    override fun disconnect() { session?.close(); session = null }
}

class SamsungTvDriver(context: Context) : RemoteDriver {
    private val appContext = context.applicationContext
    private var session: SamsungRemoteClient.Session? = null
    private var host: String? = null
    override fun connect(ip: String, onPinRequired: (Boolean) -> Unit) {
        session = SamsungRemoteClient(appContext, ip).connect()
        host = ip
        onPinRequired(false)
    }
    override fun sendKey(key: RemoteKey) = checkNotNull(session) { "Samsung TV is not connected." }.sendKey(key.androidCode)
    override fun launchApp(app: AppTarget) { throw UnsupportedOperationException("Samsung app launch requires an app id supported by the TV.") }
    override fun disconnect() { session?.close(); session = null; host = null }
}

class LgWebOsDriver(context: Context) : RemoteDriver {
    private val appContext = context.applicationContext
    private var session: LgWebOsRemoteClient.Session? = null
    override fun connect(ip: String, onPinRequired: (Boolean) -> Unit) {
        session = LgWebOsRemoteClient(appContext, ip).connect()
        onPinRequired(false)
    }
    override fun sendKey(key: RemoteKey) = checkNotNull(session) { "LG webOS TV is not connected." }.sendKey(key.androidCode)
    override fun launchApp(app: AppTarget) { throw UnsupportedOperationException("LG app launch is not available in this remote session yet.") }
    override fun disconnect() { session?.close(); session = null }
}

class RokuDriver : RemoteDriver {
    private var host: String? = null
    override fun connect(ip: String, onPinRequired: (Boolean) -> Unit) {
        check(RokuRemoteClient.isRoku(ip)) { "Roku ECP did not identify a Roku TV at $ip." }
        host = ip
        onPinRequired(false)
    }
    override fun sendKey(key: RemoteKey) = RokuRemoteClient(checkNotNull(host) { "Roku TV is not connected." }).sendAndroidKey(key.androidCode)
    override fun launchApp(app: AppTarget) {
        val id = app.rokuId ?: throw UnsupportedOperationException("${app.displayName} has no configured Roku channel id.")
        RokuRemoteClient.launch(checkNotNull(host) { "Roku TV is not connected." }, id)
    }
    override fun disconnect() { host = null }
}

object RemoteDriverFactory {
    fun create(context: Context, protocol: TvProtocol): RemoteDriver = when (protocol) {
        TvProtocol.ANDROID_TV_REMOTE_V2 -> AndroidTvDriver(context)
        TvProtocol.SAMSUNG_TIZEN -> SamsungTvDriver(context)
        TvProtocol.LG_WEBOS -> LgWebOsDriver(context)
        TvProtocol.ROKU_ECP -> RokuDriver()
    }
}
