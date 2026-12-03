package com.princeofworld.tvremote

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

enum class TvProtocol { ANDROID_TV_REMOTE_V2, ROKU_ECP, SAMSUNG_TIZEN, LG_WEBOS }

data class DiscoveredTv(
    val name: String,
    val host: String,
    val port: Int,
    val protocol: TvProtocol = TvProtocol.ANDROID_TV_REMOTE_V2
)

class MainActivity : Activity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val connectionGeneration = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pairedDeviceStore by lazy { PairedDeviceStore(this) }
    @Volatile private var autoReconnectTarget: PairedTv? = null
    @Volatile private var autoReconnectCandidateBusy = false
    private var autoReconnectChecked = false
    private val autoReconnectTimeout = Runnable {
        if (autoReconnectTarget != null && selectedTv == null) {
            autoReconnectTarget = null
            autoReconnectCandidateBusy = false
            hotspotIpDiscovery?.stop()
            hotspotIpDiscovery = null
            discovery.stop()
            statusText.text = "●  NOT CONNECTED"
        }
    }
    private lateinit var client: AtvRemoteClient
    private lateinit var discovery: TvDiscovery
    private var hotspotIpDiscovery: HotspotIpDiscovery? = null
    private val hotspotFallback = Runnable {
        if (!isFinishing && !isDestroyed) {
            statusText.text = if (autoReconnectTarget != null) "•  CONNECTING..." else "mDNS scan running; checking the local network too…"
            hotspotIpDiscovery?.stop()
            val pairedTarget = autoReconnectTarget
            hotspotIpDiscovery = HotspotIpDiscovery(::onTvFound).also { scanner ->
                if (pairedTarget != null) scanner.startFor(pairedTarget.protocol) else scanner.start()
            }
        }
    }
    private lateinit var statusText: TextView
    private lateinit var deviceList: LinearLayout
    private var connectionSheet: Dialog? = null
    private lateinit var remotePanel: View
    @Volatile private var remoteSession: AtvRemoteClient.RemoteSession? = null
    @Volatile private var samsungSession: SamsungRemoteClient.Session? = null
    @Volatile private var lgSession: LgWebOsRemoteClient.Session? = null
    @Volatile private var selectedTv: DiscoveredTv? = null
    private val knownHosts = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        client = AtvRemoteClient(this)
        statusText = findViewById(R.id.statusText)
        deviceList = findViewById(R.id.deviceList)
        remotePanel = findViewById(R.id.remotePanel)
        remotePanel.visibility = View.VISIBLE
        discovery = TvDiscovery(this, ::onTvFound)

        findViewById<Button>(R.id.wifiButton).setOnClickListener { showConnectionOptions() }
        findViewById<TextView>(R.id.settingsButton).setOnClickListener { showAboutDeveloper() }
        findViewById<Button>(R.id.youtubeButton).setOnClickListener { launchTvApp("com.google.android.youtube.tv", "com.google.android.youtube", "YouTube") }
        findViewById<Button>(R.id.playStoreButton).setOnClickListener { launchTvApp("com.android.vending", "Play Store") }
        findViewById<Button>(R.id.chromeButton).setOnClickListener { launchTvApp("com.android.chrome", "Chrome") }
        findViewById<Button>(R.id.netflixButton).setOnClickListener { launchTvApp("com.netflix.ninja", "com.netflix.mediaclient", "Netflix") }
        findViewById<Button>(R.id.instagramButton).setOnClickListener { launchTvApp("com.instagram.android", "Instagram") }
        bindRemoteButtons()
        statusText.text = "●  NOT CONNECTED"
    }

    override fun onStart() {
        super.onStart()
        autoReconnectLastDevice()
    }

    override fun onResume() {
        super.onResume()
        autoReconnectLastDevice()
    }

    override fun onStop() {
        mainHandler.removeCallbacks(autoReconnectTimeout)
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        discovery.stop()
        autoReconnectTarget = null
        autoReconnectCandidateBusy = false
        connectionGeneration.incrementAndGet()
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        selectedTv = null
        autoReconnectChecked = false
        super.onStop()
    }

    private fun autoReconnectLastDevice() {
        if (autoReconnectChecked || isFinishing || isDestroyed) return
        autoReconnectChecked = true
        if (selectedTv != null) return
        val saved = pairedDeviceStore.last()
        if (saved == null) {
            statusText.text = "●  NOT CONNECTED"
            return
        }
        autoReconnectTarget = saved
        statusText.text = "•  CONNECTING..."
        val attempt = connectionGeneration.incrementAndGet()
        worker.execute {
            val connected = runCatching {
                val tv = DiscoveredTv(saved.displayName, saved.ip, portFor(saved.protocol), saved.protocol)
                val identity = reconnectToSavedTv(tv, saved)
                identity
            }
            mainHandler.post {
                if (connectionGeneration.get() != attempt || isFinishing || isDestroyed) return@post
                connected.onSuccess { identity ->
                    finishAutoReconnect(
                        DiscoveredTv(saved.displayName, saved.ip, portFor(saved.protocol), saved.protocol),
                        saved,
                        identity
                    )
                }.onFailure {
                    startAutoReconnectScan(saved, attempt)
                }
            }
        }
    }

    private fun portFor(protocol: TvProtocol): Int = when (protocol) {
        TvProtocol.ANDROID_TV_REMOTE_V2 -> 6467
        TvProtocol.SAMSUNG_TIZEN -> 8002
        TvProtocol.LG_WEBOS -> 3001
        TvProtocol.ROKU_ECP -> 8060
    }

    /** Reuses only credentials already granted during the original pairing. */
    private fun reconnectToSavedTv(tv: DiscoveredTv, saved: PairedTv): String {
        return when (tv.protocol) {
            TvProtocol.ANDROID_TV_REMOTE_V2 -> {
                val session = client.connect(tv.host, saved.deviceId.takeIf { it.isNotBlank() })
                remoteSession?.close()
                remoteSession = session
                client.pairedFingerprint(tv.host) ?: saved.deviceId
            }
            TvProtocol.SAMSUNG_TIZEN -> {
                val samsung = SamsungRemoteClient(this, tv.host, saved.ip)
                check(samsung.hasSavedCredential()) { "Saved Samsung authorization is unavailable." }
                val session = samsung.connect()
                samsungSession?.close()
                samsungSession = session
                samsung.pairedDeviceId() ?: saved.deviceId
            }
            TvProtocol.LG_WEBOS -> {
                val lg = LgWebOsRemoteClient(this, tv.host, saved.ip)
                check(lg.hasSavedCredential()) { "Saved LG authorization is unavailable." }
                val session = lg.connect()
                lgSession?.close()
                lgSession = session
                lg.pairedDeviceId() ?: saved.deviceId
            }
            TvProtocol.ROKU_ECP -> {
                check(RokuRemoteClient.isRoku(tv.host)) { "Saved Roku TV is not reachable." }
                val identity = RokuRemoteClient.deviceIdentity(tv.host)
                if (saved.deviceId.startsWith("roku:") && identity != saved.deviceId) {
                    throw IllegalStateException("A different Roku device responded at the saved address.")
                }
                identity ?: saved.deviceId
            }
        }
    }

    private fun startAutoReconnectScan(saved: PairedTv, attempt: Int) {
        if (connectionGeneration.get() != attempt || autoReconnectTarget == null) return
        statusText.text = "•  CONNECTING..."
        runCatching { discovery.start() }
        mainHandler.removeCallbacks(hotspotFallback)
        mainHandler.postDelayed(hotspotFallback, 900)
        mainHandler.removeCallbacks(autoReconnectTimeout)
        mainHandler.postDelayed(autoReconnectTimeout, 10_000)
    }

    private fun finishAutoReconnect(tv: DiscoveredTv, saved: PairedTv, identity: String) {
        if (autoReconnectTarget == null || isFinishing || isDestroyed) return
        autoReconnectTarget = null
        mainHandler.removeCallbacks(autoReconnectTimeout)
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        discovery.stop()
        selectedTv = tv
        pairedDeviceStore.save(saved.copy(ip = tv.host, deviceId = identity))
        remotePanel.visibility = View.VISIBLE
        statusText.text = "●  CONNECTED: ${saved.displayName}"
    }

    private fun persistPairedTv(tv: DiscoveredTv, identity: String?) {
        val id = identity?.takeIf { it.isNotBlank() }
            ?: "${tv.protocol.name.lowercase()}:${tv.name.lowercase()}"
        pairedDeviceStore.save(
            PairedTv(tv.host, tv.protocol.name, tv.protocol, tv.name, id)
        )
        autoReconnectTarget = null
        mainHandler.removeCallbacks(autoReconnectTimeout)
    }

    private fun showConnectionOptions() {
        connectionSheet?.dismiss()
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(24))
            background = GradientDrawable().apply {
                setColor(AndroidColor.rgb(21, 28, 41))
                cornerRadii = floatArrayOf(dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f, 0f, 0f)
            }
        }
        root.addView(TextView(this).apply {
            text = "Connect to TV"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(AndroidColor.WHITE)
        })
        root.addView(TextView(this).apply {
            text = "Choose discovery on the same Wi-Fi / phone hotspot, or enter the TV IP address."
            textSize = 14f
            setTextColor(AndroidColor.rgb(174, 188, 208))
            setPadding(0, dp(6), 0, dp(14))
        })
        fun actionButton(label: String, action: () -> Unit) {
            root.addView(Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(8) })
        }
        actionButton("Scan same Wi-Fi / phone hotspot") { startScan() }
        actionButton("Connect using TV IP") { showManualIpEntry() }
        root.addView(TextView(this).apply {
            text = "AVAILABLE TVs"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(AndroidColor.rgb(130, 153, 184))
            setPadding(0, dp(10), 0, dp(6))
        })
        deviceList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(deviceList, LinearLayout.LayoutParams(-1, dp(180)))
        val dialog = Dialog(this)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(-1, -2)
            setGravity(Gravity.BOTTOM)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0.62f }
        }
        dialog.setOnDismissListener { if (connectionSheet === dialog) connectionSheet = null }
        connectionSheet = dialog
        dialog.show()
        dialog.window?.setLayout(-1, -2)
        dialog.window?.setGravity(Gravity.BOTTOM)
    }

    private fun showAboutDeveloper() {
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
            setBackgroundColor(AndroidColor.TRANSPARENT)
        }

        val heading = TextView(this).apply {
            text = "♛  About Developer"
            textSize = 22f
            setTextColor(AndroidColor.rgb(241, 244, 255))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(18))
        }
        content.addView(heading)

        fun addInfoCard(label: String, value: String, action: (() -> Unit)? = null) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(AndroidColor.rgb(32, 43, 62))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), AndroidColor.rgb(57, 73, 96))
                }
                if (action != null) {
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action() }
                }
            }
            val labelView = TextView(this).apply {
                text = label.uppercase()
                textSize = 11f
                setTextColor(AndroidColor.rgb(166, 181, 202))
            }
            val valueView = TextView(this).apply {
                text = value
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(AndroidColor.WHITE)
                setPadding(0, dp(4), 0, 0)
            }
            card.addView(labelView)
            card.addView(valueView)
            content.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
        }

        addInfoCard("Developer", "Prince")
        addInfoCard("Mobile  ·  Tap to call", "7842374273") {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:7842374273")))
        }
        addInfoCard("Instagram  ·  Tap to open profile", "@princeurfsmart") {
            val profile = Uri.parse("https://www.instagram.com/princeurfsmart/")
            try {
                startActivity(Intent(Intent.ACTION_VIEW, profile))
            } catch (_: Exception) {
                Toast.makeText(this, "No app available to open Instagram", Toast.LENGTH_SHORT).show()
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setView(content)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(AndroidColor.rgb(21, 28, 41))
                cornerRadius = dp(22).toFloat()
            })
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(AndroidColor.rgb(86, 214, 192))
        }
        dialog.show()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(AndroidColor.rgb(21, 28, 41))
            cornerRadius = dp(22).toFloat()
        })
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(AndroidColor.rgb(86, 214, 192))
    }

    private fun startScan() {
        autoReconnectTarget = null
        autoReconnectChecked = true
        autoReconnectCandidateBusy = false
        mainHandler.removeCallbacks(autoReconnectTimeout)
        connectionGeneration.incrementAndGet()
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        selectedTv = null
        remotePanel.visibility = View.VISIBLE

        knownHosts.clear()
        deviceList.removeAllViews()
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        statusText.text = "Searching for supported Android / Google TV, Samsung, LG webOS and Roku TVs on this local network…"
        // Always schedule the unicast subnet scan, even if Android NSD/mDNS
        // is unavailable, filtered by a hotspot, or throws on this device.
        runCatching { discovery.start() }.onFailure {
            statusText.text = "mDNS unavailable; checking Wi-Fi / hotspot subnet…"
        }
        mainHandler.postDelayed(hotspotFallback, 900)
    }

    private fun onTvFound(tv: DiscoveredTv) {
        runOnUiThread {
            val saved = autoReconnectTarget
            if (saved != null) {
                if (tv.protocol != saved.protocol || autoReconnectCandidateBusy) return@runOnUiThread
                autoReconnectCandidateBusy = true
                val attempt = connectionGeneration.get()
                val candidate = DiscoveredTv(saved.displayName, tv.host, tv.port, saved.protocol)
                worker.execute {
                    val result = runCatching { reconnectToSavedTv(candidate, saved) }
                    mainHandler.post {
                        autoReconnectCandidateBusy = false
                        if (connectionGeneration.get() != attempt || autoReconnectTarget == null) return@post
                        result.onSuccess { identity -> finishAutoReconnect(candidate, saved, identity) }
                    }
                }
                return@runOnUiThread
            }
            val key = "${tv.host}:${tv.port}"
            if (!knownHosts.add(key)) return@runOnUiThread
            val button = Button(this).apply {
                text = "${tv.name}\n${tv.host}"
                isAllCaps = false
                setOnClickListener { beginPairing(tv) }
            }
            deviceList.addView(button)
            statusText.text = "Found ${knownHosts.size} network candidate(s). Compatibility is confirmed only after protocol pairing succeeds."
        }
    }

    private fun showManualIpEntry() {
        val field = EditText(this).apply {
            hint = "TV IP address (example: 192.168.43.120)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 1
        }
        val labels = arrayOf("Android TV / Google TV", "Samsung Smart TV", "LG webOS TV", "Roku TV")
        val protocols = arrayOf(TvProtocol.ANDROID_TV_REMOTE_V2, TvProtocol.SAMSUNG_TIZEN, TvProtocol.LG_WEBOS, TvProtocol.ROKU_ECP)
        var selected = 0
        val dialog = AlertDialog.Builder(this)
            .setTitle("Connect by TV IP")
            .setMessage("Choose the TV platform, then enter its IP address. Approve pairing on the TV when asked.")
            .setSingleChoiceItems(labels, 0) { _, which -> selected = which }
            .setView(field)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Connect", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ip = field.text.toString().trim()
                val valid = runCatching {
                    val parsed = java.net.InetAddress.getByName(ip)
                    parsed is java.net.Inet4Address && parsed.hostAddress == ip
                }.getOrDefault(false)
                if (!valid) { field.error = "Enter a valid IPv4 address"; return@setOnClickListener }
                val protocol = protocols[selected]
                val port = when (protocol) {
                    TvProtocol.ANDROID_TV_REMOTE_V2 -> 6467
                    TvProtocol.SAMSUNG_TIZEN -> 8002
                    TvProtocol.LG_WEBOS -> 3001
                    TvProtocol.ROKU_ECP -> 8060
                }
                dialog.dismiss()
                beginPairing(DiscoveredTv("${labels[selected]} at $ip", ip, port, protocol))
            }
        }
        dialog.show()
    }
    private fun beginPairing(tv: DiscoveredTv) {
        autoReconnectTarget = null
        mainHandler.removeCallbacks(autoReconnectTimeout)
        val attempt = connectionGeneration.incrementAndGet()
        selectedTv = tv
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        if (tv.protocol == TvProtocol.ROKU_ECP) {
            remoteSession?.close()
            remoteSession = null
            remotePanel.visibility = View.VISIBLE
            statusText.text = "Verifying Roku TV and local ECP access…"
            worker.execute {
                try {
                    if (!RokuRemoteClient.isRoku(tv.host)) {
                        throw IllegalStateException("This device did not identify itself as a Roku TV with ECP enabled.")
                    }
                    // A successful device-info response proves the ECP endpoint is reachable.
                    if (connectionGeneration.get() != attempt) return@execute
                    val identity = RokuRemoteClient.deviceIdentity(tv.host)
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post
                        persistPairedTv(tv, identity)
                        remotePanel.visibility = View.VISIBLE
                        statusText.text = "●  CONNECTED: ${tv.name}"
                        Toast.makeText(this, "Roku TV verified", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post
                        remotePanel.visibility = View.VISIBLE
                        statusText.text = "Roku connection failed: " + (error.message ?: "Check Roku network access.")
                        Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        if (tv.protocol == TvProtocol.SAMSUNG_TIZEN) {
            remoteSession?.close()
            remoteSession = null
            samsungSession?.close()
            samsungSession = null
            statusText.text = "Waiting for Samsung TV approval… Accept the remote-control prompt on the TV."
            worker.execute {
                try {
                    val samsungClient = SamsungRemoteClient(this, tv.host)
                    val session = samsungClient.connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    samsungSession = session
                    val identity = samsungClient.pairedDeviceId()
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }
                        persistPairedTv(tv, identity)
                        remotePanel.visibility = View.VISIBLE
                        statusText.text = "●  CONNECTED: ${tv.name}"
                        Toast.makeText(this, "Samsung TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        statusText.text = "Samsung connection failed: " + (error.message ?: "Check the TV approval prompt and try again.")
                        Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        if (tv.protocol == TvProtocol.LG_WEBOS) {
            statusText.text = "Waiting for LG webOS approval… Accept the connection prompt on the TV."
            worker.execute {
                try {
                    val lgClient = LgWebOsRemoteClient(this, tv.host)
                    val session = lgClient.connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    lgSession = session
                    val identity = lgClient.pairedDeviceId()
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }
                        persistPairedTv(tv, identity)
                        remotePanel.visibility = View.VISIBLE
                        statusText.text = "●  CONNECTED: ${tv.name}"
                        Toast.makeText(this, "LG TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        statusText.text = "LG webOS connection failed: " + (error.message ?: "Check the TV approval prompt and retry.")
                        Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        statusText.text = "Checking Android TV Remote v2 compatibility (EVM / Chinese OEM models included when supported) at ${tv.host}…"
        worker.execute {
            try {
                val pairing = client.beginPairing(tv.host)
                if (connectionGeneration.get() != attempt) { pairing.close(); return@execute }
                mainHandler.post {
                    if (connectionGeneration.get() != attempt) { pairing.close(); return@post }
                    val pinInput = EditText(this).apply {
                        hint = "6-character code shown on TV"
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                        maxLines = 1
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Pair with ${tv.name}")
                        .setMessage("Enter the six-character code displayed on your TV.")
                        .setView(pinInput)
                        .setNegativeButton("Cancel") { _, _ ->
                            pairing.close()
                            statusText.text = "Pairing cancelled."
                        }
                        .setPositiveButton("Pair", null)
                        .create().also { dialog ->
                            dialog.setOnShowListener {
                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                    val code = pinInput.text.toString()
                                    if (!code.trim().matches(Regex("[0-9a-fA-F]{6}"))) {
                                        pinInput.error = "Enter all 6 hexadecimal characters"
                                        return@setOnClickListener
                                    }
                                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                                    statusText.text = "Verifying pairing code…"
                                    worker.execute {
                                        try {
                                            val session = pairing.finish(code)
                                            if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                                            remoteSession = session
                                            val identity = client.pairedFingerprint(tv.host)
                                            mainHandler.post {
                                                if (connectionGeneration.get() != attempt) { session.close(); return@post }
                                                dialog.dismiss()
                                                persistPairedTv(tv, identity)
                                                remotePanel.visibility = View.VISIBLE
                                                statusText.text = "●  CONNECTED: ${tv.name}"
                                                Toast.makeText(this, "TV paired successfully", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (error: Exception) {
                                            pairing.close()
                                            mainHandler.post {
                                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                                statusText.text = "Pairing failed: ${error.message ?: "Unknown error"}"
                                                Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                }
                            }
                            dialog.show()
                        }
                }
            } catch (error: Exception) {
                val detail = when (error) {
                    is java.net.ConnectException ->
                        "Port 6467 is reachable, but the device did not accept Android TV Remote v2 pairing. This scan result alone does not prove the TV supports this protocol. Other TV brands need their own network protocol driver."
                    is java.net.SocketTimeoutException ->
                        "The TV pairing service on port 6467 did not respond. Check the TV service and local network, then scan again."
                    else -> error.message ?: "Connection failed"
                }
                mainHandler.post {
                    statusText.text = "Could not start pairing: $detail"
                    Toast.makeText(this, statusText.text, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun launchTvApp(vararg packageNames: String) {
        for (packageName in packageNames.dropLast(1)) {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null && runCatching { startActivity(intent) }.isSuccess) return
        }
        Toast.makeText(this, "${packageNames.last()} is not installed or cannot be launched on this TV.", Toast.LENGTH_SHORT).show()
    }

    private fun bindRemoteButtons() {
        findViewById<Button>(R.id.powerButton).setOnClickListener { sendKey(26) }
        findViewById<Button>(R.id.upButton).setOnClickListener { sendKey(19) }
        findViewById<Button>(R.id.downButton).setOnClickListener { sendKey(20) }
        findViewById<Button>(R.id.leftButton).setOnClickListener { sendKey(21) }
        findViewById<Button>(R.id.rightButton).setOnClickListener { sendKey(22) }
        findViewById<Button>(R.id.okButton).setOnClickListener { sendKey(23) }
        findViewById<Button>(R.id.backButton).setOnClickListener { sendKey(4) }
        findViewById<Button>(R.id.homeButton).setOnClickListener { sendKey(3) }
        findViewById<Button>(R.id.volumeUpButton).setOnClickListener { sendKey(24) }
        findViewById<Button>(R.id.volumeDownButton).setOnClickListener { sendKey(25) }
        findViewById<Button>(R.id.channelUpButton).setOnClickListener { sendKey(166) }
        findViewById<Button>(R.id.channelDownButton).setOnClickListener { sendKey(167) }
        findViewById<Button>(R.id.muteButton).setOnClickListener { sendKey(164) }
    }

    private fun sendKey(keyCode: Int) {
        val tv = selectedTv
        if (tv?.protocol == TvProtocol.ROKU_ECP) {
            worker.execute {
                try {
                    RokuRemoteClient(tv.host).sendAndroidKey(keyCode)
                } catch (error: Exception) {
                    mainHandler.post {
                        statusText.text = "Roku remote command failed: " + (error.message ?: "Check Roku network access.")
                    }
                }
            }
            return
        }
        if (tv?.protocol == TvProtocol.SAMSUNG_TIZEN) {
            val samsung = samsungSession
            if (samsung == null) {
                Toast.makeText(this, "Connect to a Samsung TV first.", Toast.LENGTH_SHORT).show()
                return
            }
            worker.execute {
                try {
                    samsung.sendKey(keyCode)
                } catch (error: Exception) {
                    mainHandler.post {
                        statusText.text = "Samsung remote command failed: " + (error.message ?: "Reconnect to the TV.")
                        samsungSession?.close()
                        samsungSession = null
                        remotePanel.visibility = View.VISIBLE
                    }
                }
            }
            return
        }
        if (tv?.protocol == TvProtocol.LG_WEBOS) {
            val lg = lgSession
            if (lg == null) { Toast.makeText(this, "Connect to an LG TV first.", Toast.LENGTH_SHORT).show(); return }
            worker.execute {
                try { lg.sendKey(keyCode) }
                catch (error: Exception) { mainHandler.post {
                    statusText.text = "LG webOS remote command failed: " + (error.message ?: "Reconnect to the TV.")
                    lgSession?.close(); lgSession = null; remotePanel.visibility = View.VISIBLE
                } }
            }
            return
        }
        val session = remoteSession
        if (session == null) {
            Toast.makeText(this, "Pair with a TV first.", Toast.LENGTH_SHORT).show()
            return
        }
        worker.execute {
            try {
                session.sendKey(keyCode)
            } catch (error: Exception) {
                mainHandler.post {
                    statusText.text = "Remote disconnected: ${error.message ?: "Reconnect and pair again."}"
                    remotePanel.visibility = View.VISIBLE
                    remoteSession?.close()
                    remoteSession = null
                }
            }
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(autoReconnectTimeout)
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        discovery.stop()
        remoteSession?.close()
        samsungSession?.close()
        lgSession?.close()
        worker.shutdownNow()
        super.onDestroy()
    }
}

private class TvDiscovery(context: Context, private val onFound: (DiscoveredTv) -> Unit) {
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private var listener: NsdManager.DiscoveryListener? = null

    @Suppress("DEPRECATION")
    fun start() {
        stop()
        multicastLock = wifi.createMulticastLock("PrinceTvRemoteDiscovery").apply {
            setReferenceCounted(false)
            acquire()
        }
        val activeListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_androidtvremote2._tcp")) return
                manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        onFound(DiscoveredTv(info.serviceName ?: host, host, info.port))
                    }
                })
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
        }
        listener = activeListener
        manager.discoverServices("_androidtvremote2._tcp.", NsdManager.PROTOCOL_DNS_SD, activeListener)
    }

    @Suppress("DEPRECATION")
    fun stop() {
        listener?.let { runCatching { manager.stopServiceDiscovery(it) } }
        listener = null
        multicastLock?.let { lock -> if (lock.isHeld) lock.release() }
        multicastLock = null
    }
}
