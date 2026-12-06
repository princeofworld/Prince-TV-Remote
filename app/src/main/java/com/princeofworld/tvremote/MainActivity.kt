package com.princeofworld.tvremote

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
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
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as ComposeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TvProtocol { ANDROID_TV_REMOTE_V2, ROKU_ECP, SAMSUNG_TIZEN, LG_WEBOS }

data class DiscoveredTv(
    val name: String,
    val host: String,
    val port: Int,
    val protocol: TvProtocol = TvProtocol.ANDROID_TV_REMOTE_V2
)

class MainActivity : ComponentActivity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val connectionGeneration = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val _connectionStatus = MutableStateFlow("NOT CONNECTED")
    private val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()
    private val connectionDetail = mutableStateOf("Connect to a TV over Wi-Fi or enter its IP address.")
    private val connectivityManager by lazy { getSystemService(ConnectivityManager::class.java) }
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val retryHandler = Handler(Looper.getMainLooper())
    private var retryRunnable: Runnable? = null
    private val retryInProgress = AtomicBoolean(false)
    private val discoveredTvs = linkedMapOf<String, DiscoveredTv>()
    @Volatile private var wasConnected = false
    private lateinit var client: AtvRemoteClient
    private lateinit var discovery: TvDiscovery
    private var hotspotIpDiscovery: HotspotIpDiscovery? = null
    private val hotspotFallback = Runnable {
        if (!isFinishing && !isDestroyed) {
            setConnectionDetail("mDNS scan running; checking the local network too…")
            hotspotIpDiscovery?.stop()
            hotspotIpDiscovery = HotspotIpDiscovery(::onTvFound).also { it.start() }
        }
    }
    private var statusText: TextView? = null
    private var deviceList: LinearLayout? = null
    private var connectionSheet: Dialog? = null
    @Volatile private var remoteSession: AtvRemoteClient.RemoteSession? = null
    @Volatile private var samsungSession: SamsungRemoteClient.Session? = null
    @Volatile private var lgSession: LgWebOsRemoteClient.Session? = null
    @Volatile private var selectedTv: DiscoveredTv? = null
    private val knownHosts = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        client = AtvRemoteClient(this)
        discovery = TvDiscovery(this, ::onTvFound)
        setContent {
            MaterialTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color(0xFF0F1318),
                    bottomBar = {
                        RemoteBottomBar(
                            onBack = { sendKey(4) },
                            onHome = { sendKey(3) },
                            onSettings = { showAboutDeveloper() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                ) { contentPadding ->
                    Box(
                        Modifier.fillMaxSize()
                            .background(Color(0xFF0F1318))
                            .padding(contentPadding)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(250.dp)
                                .background(Brush.radialGradient(listOf(Color(0x2639D8E8), Color(0x0839D8E8), Color.Transparent)))
                                .align(Alignment.TopCenter)
                        )
                        Column(
                            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                                .padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            RemoteHeader(onPower = { sendKey(26) }, onConnect = { showConnectionOptions() }, status = connectionStatus.collectAsState().value)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier.fillMaxWidth().padding(top = 2.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ComposeDpad(
                                    onUp = { sendKey(19) }, onDown = { sendKey(20) },
                                    onLeft = { sendKey(21) }, onRight = { sendKey(22) },
                                    onOk = { sendKey(23) }
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 12.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RemoteSidePill("VOLUME", "VOL +", "VOL −", { sendKey(24) }, { sendKey(25) })
                                MuteControl(onMute = { sendKey(164) }, modifier = Modifier.padding(horizontal = 18.dp))
                                RemoteSidePill("CHANNEL", "CH +", "CH −", { sendKey(166) }, { sendKey(167) })
                            }
                            ComposeText("QUICK LAUNCH", color = Color(0xFF8FA7BC), fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.Start).padding(top = 18.dp, bottom = 8.dp))
                            NeonDivider()
                            QuickLaunchRow(listOf(TVApp.YOUTUBE, TVApp.PLAY_STORE, TVApp.CHROME, TVApp.NETFLIX, TVApp.INSTAGRAM)) { launchTvApp(it) }
                        }


                    }
                }
            }
        }
        registerNetworkCallback()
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
        deviceList?.let { root.addView(it, LinearLayout.LayoutParams(-1, dp(180))) }
        discoveredTvs.values.forEach(::addTvButton)
        statusText = TextView(this).apply {
            text = connectionDetail.value
            textSize = 12f
            setTextColor(AndroidColor.rgb(145, 170, 190))
            setPadding(0, dp(4), 0, dp(8))
        }
        statusText?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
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
        addInfoCard("Contact", "7842374273")
        addInfoCard("Instagram", "@princeurfsmart")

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
        connectionGeneration.incrementAndGet()
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        selectedTv = null
        wasConnected = false
        retryRunnable?.let { retryHandler.removeCallbacks(it) }
        _connectionStatus.value = "CONNECTING..."
        setConnectionDetail("Searching local Wi-Fi / hotspot network…")

        knownHosts.clear()
        discoveredTvs.clear()
        deviceList?.removeAllViews()
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        setConnectionDetail("Searching for supported Android / Google TV, Samsung, LG webOS and Roku TVs on this local network…")
        // Always schedule the unicast subnet scan, even if Android NSD/mDNS
        // is unavailable, filtered by a hotspot, or throws on this device.
        runCatching { discovery.start() }.onFailure {
            setConnectionDetail("mDNS unavailable; checking Wi-Fi / hotspot subnet…")
        }
        mainHandler.postDelayed(hotspotFallback, 900)
    }

    private fun onTvFound(tv: DiscoveredTv) {
        runOnUiThread {
            val key = "${tv.host}:${tv.port}"
            discoveredTvs[key] = tv
            if (!knownHosts.add(key)) return@runOnUiThread
            addTvButton(tv)
            setConnectionDetail("Found ${knownHosts.size} network candidate(s). Compatibility is confirmed only after protocol pairing succeeds.")
        }
    }

    private fun addTvButton(tv: DiscoveredTv) {
        val button = Button(this).apply {
            text = "${tv.name}\\n${tv.host}  •  ${tv.port}"
            isAllCaps = false
            setOnClickListener { beginPairing(tv) }
        }
        deviceList?.addView(button)
    }

    private fun setConnectionDetail(message: String) {
        connectionDetail.value = message
        statusText?.text = message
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
                val valid = TvIpAddressValidator.isValidIpv4(ip)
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
        val attempt = connectionGeneration.incrementAndGet()
        selectedTv = tv
        wasConnected = false
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        discovery.stop()
        _connectionStatus.value = "CONNECTING..."
        setConnectionDetail("Connecting to ${tv.host}…")
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        if (tv.protocol == TvProtocol.ANDROID_TV_REMOTE_V2 && tv.port == 6466) {
            worker.execute {
                try {
                    val session = client.connect(tv.host)
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    remoteSession = session
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }
                        wasConnected = true
                        _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                        setConnectionDetail("Existing Android TV pairing restored.")
                    }
                } catch (_: Exception) {
                    if (connectionGeneration.get() != attempt) return@execute
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post
                        beginPairing(tv.copy(port = 6467))
                    }
                }
            }
            return
        }
        if (tv.protocol == TvProtocol.ROKU_ECP) {
            remoteSession?.close()
            remoteSession = null
            setConnectionDetail("Verifying Roku TV and local ECP access…")
            worker.execute {
                try {
                    if (!RokuRemoteClient.isRoku(tv.host)) {
                        throw IllegalStateException("This device did not identify itself as a Roku TV with ECP enabled.")
                    }
                    // A successful device-info response proves the ECP endpoint is reachable.
                    if (connectionGeneration.get() != attempt) return@execute
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post
                        wasConnected = true

                        _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                        setConnectionDetail("Roku TV verified on the local network. Remote controls are ready.")
                        Toast.makeText(this, "Roku TV verified", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post
                        wasConnected = false

                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Roku connection failed: " + (error.message ?: "Check Roku network access."))
                        Toast.makeText(this, connectionDetail.value, Toast.LENGTH_LONG).show()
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
            setConnectionDetail("Waiting for Samsung TV approval… Accept the remote-control prompt on the TV.")
            worker.execute {
                try {
                    val session = SamsungRemoteClient(this, tv.host).connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    samsungSession = session
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }
                        wasConnected = true

                        _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                        setConnectionDetail("Samsung TV connected. Remote controls are ready.")
                        Toast.makeText(this, "Samsung TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        wasConnected = false

                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Samsung connection failed: " + (error.message ?: "Check the TV approval prompt and try again."))
                        Toast.makeText(this, connectionDetail.value, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        if (tv.protocol == TvProtocol.LG_WEBOS) {
            setConnectionDetail("Waiting for LG webOS approval… Accept the connection prompt on the TV.")
            worker.execute {
                try {
                    val session = LgWebOsRemoteClient(this, tv.host).connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    lgSession = session
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }
                        wasConnected = true

                        _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                        setConnectionDetail("LG webOS connected. Remote controls are ready.")
                        Toast.makeText(this, "LG TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        wasConnected = false

                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("LG webOS connection failed: " + (error.message ?: "Check the TV approval prompt and retry."))
                        Toast.makeText(this, connectionDetail.value, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        setConnectionDetail("Checking Android TV Remote v2 compatibility (EVM / Chinese OEM models included when supported) at ${tv.host}…")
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
                            wasConnected = false

                            _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Pairing cancelled.")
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
                                    setConnectionDetail("Verifying pairing code…")
                                    worker.execute {
                                        try {
                                            val session = pairing.finish(code)
                                            if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                                            remoteSession = session
                                            mainHandler.post {
                                                if (connectionGeneration.get() != attempt) { session.close(); return@post }
                                                dialog.dismiss()
                                                wasConnected = true

                                                _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                        setConnectionDetail("Connected to ${tv.name}. Remote is ready.")
                                                Toast.makeText(this, "TV paired successfully", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (error: Exception) {
                                            pairing.close()
                                            mainHandler.post {
                                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                                wasConnected = false

                                                _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Pairing failed: ${error.message ?: "Unknown error"}")
                                                Toast.makeText(this, connectionDetail.value, Toast.LENGTH_LONG).show()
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
                    wasConnected = false

                    _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Could not start pairing: $detail")
                    Toast.makeText(this, connectionDetail.value, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun launchTvApp(app: TVApp) {
        val tv = selectedTv
        if (tv == null || !wasConnected) { Toast.makeText(this, "TV not connected. Enter IP or connect Wi-Fi", Toast.LENGTH_SHORT).show(); return }
        worker.execute {
            try {
                when (tv.protocol) {
                    TvProtocol.ANDROID_TV_REMOTE_V2 -> AndroidTvAppLauncher.launch(tv.host, app)
                    TvProtocol.SAMSUNG_TIZEN -> (samsungSession ?: throw IllegalStateException("Connect to the Samsung TV first.")).launchApp(app)
                    TvProtocol.LG_WEBOS -> (lgSession ?: throw IllegalStateException("Connect to the LG TV first.")).launchApp(app)
                    TvProtocol.ROKU_ECP -> RokuRemoteClient(tv.host).launchApp(app)
                }
                mainHandler.post { Toast.makeText(this, "${app.label} launch command sent to TV", Toast.LENGTH_SHORT).show() }
            } catch (error: Exception) {
                mainHandler.post { Toast.makeText(this, error.message ?: "TV could not launch ${app.label}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun sendKey(keyCode: Int) {
        val tv = selectedTv
        if (tv == null || !wasConnected) {
            Toast.makeText(this, "TV not connected. Enter IP or connect Wi-Fi", Toast.LENGTH_SHORT).show()
            return
        }
        if (tv?.protocol == TvProtocol.ROKU_ECP) {
            worker.execute {
                try {
                    RokuRemoteClient(tv.host).sendAndroidKey(keyCode)
                } catch (error: Exception) {
                    mainHandler.post {
                        wasConnected = false
                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Roku remote command failed: " + (error.message ?: "Check Roku network access."))
                        scheduleKnownTvReconnect(2_000)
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
                        wasConnected = false

                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Samsung remote command failed: " + (error.message ?: "Reconnect to the TV."))
                        samsungSession?.close()
                        samsungSession = null
                        scheduleKnownTvReconnect(2_000)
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
                    wasConnected = false

                    _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("LG webOS remote command failed: " + (error.message ?: "Reconnect to the TV."))
                    scheduleKnownTvReconnect(2_000)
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
                    wasConnected = false

                    _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Remote disconnected: ${error.message ?: "Reconnect and pair again."}")
                    remoteSession?.close()
                    remoteSession = null
                    scheduleKnownTvReconnect(2_000)
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                retryHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (selectedTv != null && !wasConnected && _connectionStatus.value == "NOT CONNECTED") {
                        scheduleKnownTvReconnect(2_000)
                    } else if (selectedTv == null) {
                        startBackgroundDiscovery()
                    }
                }
            }

            override fun onLost(network: Network) {
                retryHandler.post {
                    hotspotIpDiscovery?.stop()
                    hotspotIpDiscovery = null
                    discovery.stop()
                    discoveredTvs.clear()
                    knownHosts.clear()
                    if (selectedTv != null) {
                        closeRemoteSessions()
                        wasConnected = false
                        _connectionStatus.value = "NOT CONNECTED"
                        setConnectionDetail("Wi-Fi / hotspot lost. Waiting for network to return…")
                    }
                }
            }
        }
        networkCallback = callback
        runCatching { connectivityManager.registerDefaultNetworkCallback(callback) }
            .onFailure { networkCallback = null; setConnectionDetail("Network reconnect monitoring could not start.") }
    }

    private fun startBackgroundDiscovery() {
        hotspotIpDiscovery?.stop()
        runCatching { discovery.start() }
        hotspotIpDiscovery = HotspotIpDiscovery(::onTvFound).also { it.start() }
        setConnectionDetail("Network available. Searching for TVs on this Wi-Fi / hotspot…")
    }

    private fun closeRemoteSessions() {
        remoteSession?.close(); remoteSession = null
        samsungSession?.close(); samsungSession = null
        lgSession?.close(); lgSession = null
    }

    private fun scheduleKnownTvReconnect(delayMillis: Long) {
        retryRunnable?.let { retryHandler.removeCallbacks(it) }
        val task = Runnable { reconnectKnownTv() }
        retryRunnable = task
        retryHandler.postDelayed(task, delayMillis)
    }

    private fun reconnectKnownTv() {
        val tv = selectedTv ?: return
        if (wasConnected || !retryInProgress.compareAndSet(false, true)) return
        _connectionStatus.value = "CONNECTING..."
        setConnectionDetail("Reconnecting to ${tv.name} at ${tv.host}…")
        worker.execute {
            var android: AtvRemoteClient.RemoteSession? = null
            var samsung: SamsungRemoteClient.Session? = null
            var lg: LgWebOsRemoteClient.Session? = null
            try {
                when (tv.protocol) {
                    TvProtocol.ANDROID_TV_REMOTE_V2 -> android = client.connect(tv.host)
                    TvProtocol.SAMSUNG_TIZEN -> samsung = SamsungRemoteClient(this, tv.host).connect()
                    TvProtocol.LG_WEBOS -> lg = LgWebOsRemoteClient(this, tv.host).connect()
                    TvProtocol.ROKU_ECP -> check(RokuRemoteClient.isRoku(tv.host)) { "Roku TV is not reachable." }
                }
                mainHandler.post {
                    remoteSession = android
                    samsungSession = samsung
                    lgSession = lg
                    wasConnected = true
                    _connectionStatus.value = "CONNECTED: ${tv.name} (${tv.host})"
                    setConnectionDetail("TV connection restored automatically.")
                }
            } catch (error: Exception) {
                mainHandler.post {
                    wasConnected = false
                    _connectionStatus.value = "NOT CONNECTED"
                    setConnectionDetail("Reconnect failed: ${error.message ?: "TV is not reachable yet."}")
                    if (!isFinishing && !isDestroyed) scheduleKnownTvReconnect(15_000)
                }
            } finally {
                retryInProgress.set(false)
            }
        }
    }

    override fun onDestroy() {
        networkCallback?.let { callback -> runCatching { connectivityManager.unregisterNetworkCallback(callback) } }
        networkCallback = null
        retryRunnable?.let { retryHandler.removeCallbacks(it) }
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        discovery.stop()
        closeRemoteSessions()
        worker.shutdownNow()
        super.onDestroy()
    }

}

@Composable
private fun RemoteHeader(onPower: () -> Unit, onConnect: () -> Unit, status: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.size(42.dp).background(Color(0xFF273344), CircleShape)
            .border(1.dp, Color(0xFF3A5269), CircleShape).clickable(onClick = onPower),
            contentAlignment = Alignment.Center) {
            ComposeText("⏻", color = Color(0xFFFF646B), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ComposeText("Smart TV Remote", color = Color(0xFFE3EAF5), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            val statusColor = when {
                status.startsWith("CONNECTED:") -> Color(0xFF5CE4C7)
                status == "CONNECTING..." -> Color(0xFFFFB86B)
                else -> Color(0xFF9AA9BA)
            }
            ComposeText(status, color = statusColor, fontSize = 9.sp, maxLines = 1)
        }
        Box(Modifier.size(46.dp).background(Color(0xFF203448), CircleShape)
            .border(1.dp, Color(0xFF35C9E8), CircleShape).clickable(onClick = onConnect),
            contentAlignment = Alignment.Center) {
            ComposeText("⌁", color = Color(0xFF36D9F4), fontSize = 29.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ComposeDpad(onUp: () -> Unit, onDown: () -> Unit, onLeft: () -> Unit, onRight: () -> Unit, onOk: () -> Unit) {
    Box(
        Modifier.size(220.dp).testTag("remote-dpad")
            .background(Brush.radialGradient(listOf(Color(0xFF254B5A), Color(0xFF172331), Color(0xFF101923))), CircleShape)
            .border(2.dp, Color(0xFF39D8E8), CircleShape)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(76.dp).background(Color(0xFF0F1318), CircleShape).border(1.dp, Color(0xFF3B7180), CircleShape).clickable(onClick = onOk), contentAlignment = Alignment.Center) {
            ComposeText("OK", color = Color.White, fontWeight = FontWeight.ExtraBold)
        }
        DpadKey("▲", Modifier.align(Alignment.TopCenter), onUp)
        DpadKey("▼", Modifier.align(Alignment.BottomCenter), onDown)
        DpadKey("◀", Modifier.align(Alignment.CenterStart), onLeft)
        DpadKey("▶", Modifier.align(Alignment.CenterEnd), onRight)
    }
}

@Composable
private fun DpadKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).background(Color(0xFF203344), CircleShape).border(1.dp, Color(0xFF37C8D8), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        ComposeText(label, color = Color(0xFFEAFBFF), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RemoteSidePill(title: String, up: String, down: String, onUp: () -> Unit, onDown: () -> Unit) {
    Column(Modifier.width(76.dp).height(150.dp)
        .testTag(if (title == "VOLUME") "volume-pill" else "channel-pill")
        .background(Brush.verticalGradient(listOf(Color(0xFF34445B), Color(0xFF202B3E))), RoundedCornerShape(38.dp))
        .border(2.dp, if (title == "VOLUME") Color(0xFF65B9FF) else Color(0xFF55DCC5), RoundedCornerShape(38.dp))
        .padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly) {
        PillKey("+", onUp)
        ComposeText(if (title == "VOLUME") "VOL" else "CH", color = Color(0xFFD5DFEF), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        PillKey("−", onDown)
    }
}

@Composable
private fun MuteControl(onMute: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.testTag("mute-control"), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(54.dp).background(Color(0xFF263246), CircleShape)
            .border(1.dp, Color(0xFF46566F), CircleShape).clickable(onClick = onMute),
            contentAlignment = Alignment.Center) {
            ComposeText("◖", color = Color(0xFFB8C7D9), fontSize = 25.sp)
        }
        ComposeText("Mute", color = Color(0xFFAAB6C8), fontSize = 12.sp)
    }
}

@Composable
private fun NeonDivider() {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).height(1.dp)
            .background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF1C7885), Color(0xFF4BE4F0), Color(0xFF1C7885), Color.Transparent)))
    )
}

@Composable
private fun PillKey(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 48.dp, height = 42.dp)
            .background(Color(0xFF203747), RoundedCornerShape(15.dp))
            .border(1.dp, Color(0xFF285D6B), RoundedCornerShape(15.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        ComposeText(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 10.sp)
    }
}

@Composable
private fun QuickLaunchRow(apps: List<TVApp>, onLaunch: (TVApp) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        apps.chunked(3).forEach { rowApps ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowApps.forEach { app ->
                    val (glyph, accent, tile) = when (app) {
                        TVApp.YOUTUBE -> Triple("▶", Color(0xFFFF454D), Color(0xFF241F2B))
                        TVApp.PLAY_STORE -> Triple("▶", Color(0xFF32D6B0), Color(0xFF202B3A))
                        TVApp.CHROME -> Triple("◉", Color(0xFFFFC34D), Color(0xFF252B35))
                        TVApp.NETFLIX -> Triple("N", Color(0xFFE33B48), Color(0xFF08090D))
                        TVApp.INSTAGRAM -> Triple("◎", Color(0xFFE56AD6), Color(0xFF30223D))
                    }
                    Column(Modifier.weight(1f).height(94.dp)
                        .testTag("quick-launch-${app.name.lowercase()}")
                        .background(tile, RoundedCornerShape(18.dp))
                        .border(1.5.dp, accent, RoundedCornerShape(18.dp))
                        .clickable { onLaunch(app) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        ComposeText(glyph, color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp)
                    }
                }
                repeat(3 - rowApps.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun NeonAction(label: String, onClick: () -> Unit, fill: Color = Color(0xFF203747)) {
    Box(Modifier.background(fill, RoundedCornerShape(24.dp)).border(1.dp, Color(0xFF42D5E6), RoundedCornerShape(24.dp)).clickable(onClick = onClick).padding(horizontal = 13.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        ComposeText(label, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RemoteBottomBar(onBack: () -> Unit, onHome: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier.navigationBarsPadding().testTag("remote-bottom-bar"), color = Color(0xFF0F1318), shadowElevation = 12.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            BottomNavButton("←", "Back", onBack)
            BottomNavButton("⌂", "Home", onHome)
            BottomNavButton("⚙", "Settings", onSettings)
        }
    }
}

@Composable
private fun BottomNavButton(symbol: String, label: String, onClick: () -> Unit) {
    Column(Modifier.testTag("bottom-${label.lowercase()}").clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).background(Color(0xFF182335), CircleShape).border(1.dp, Color(0xFF4DD8E8), CircleShape), contentAlignment = Alignment.Center) {
            ComposeText(symbol, color = Color(0xFFB8C8E0), fontWeight = FontWeight.SemiBold)
        }
        ComposeText(label, color = Color(0xFFB8C8E0), modifier = Modifier.padding(top = 3.dp))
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
