package com.princeofworld.tvremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

private val Night = Color(0xFF12161D)
private val Panel = Color(0xFF1C2431)
private val PanelLight = Color(0xFF293548)
private val Cyan = Color(0xFF28D7F2)
private val Blue = Color(0xFF55A8FF)
private val Mint = Color(0xFF54E7C3)
private val Muted = Color(0xFF98A6BA)
private val Pink = Color(0xFFFF5D83)
private val Amber = Color(0xFFFFC44D)

class ComposeRemoteActivity : ComponentActivity() {
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val generation = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanTimeout = Runnable { scanning = false; if (discovered.isEmpty()) status = "No TV found yet. Check same Wi-Fi/hotspot and keep the TV awake." }
    private val discovered = mutableStateListOf<DiscoveredTv>()
    private var status by mutableStateOf("Searching for TVs on this Wi-Fi…")
    private var scanning by mutableStateOf(false)
    private var selected by mutableStateOf<DiscoveredTv?>(null)
    private var pairingHost by mutableStateOf<DiscoveredTv?>(null)
    private var pin by mutableStateOf("")
    private var pairError by mutableStateOf<String?>(null)
    private var remote by mutableStateOf<AtvRemoteClient.RemoteSession?>(null)
    private var samsung by mutableStateOf<SamsungRemoteClient.Session?>(null)
    private var lg by mutableStateOf<LgWebOsRemoteClient.Session?>(null)
    private var hotspot: HotspotIpDiscovery? = null
    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null
    private var multicast: WifiManager.MulticastLock? = null
    private val client by lazy { AtvRemoteClient(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Night, surface = Panel, primary = Cyan,
                onBackground = Color.White, onSurface = Color.White
            )) {
                PrinceRemoteScreen(
                    status = status,
                    connected = isConnected(),
                    scanning = scanning,
                    onScan = ::scan,
                    onPower = { sendKey(26) },
                    onKey = ::sendKey,
                    onShortcut = ::launchShortcut,
                    onSettings = { status = "Choose Wi-Fi discovery or Connect by IP to pair a TV." },
                    onBack = { sendKey(4) },
                    onHome = { sendKey(3) },
                    devices = discovered,
                    onSelectDevice = ::connect,
                    onManualIp = ::manualIp,
                    onDismissPair = ::cancelPairing,
                    pairingHost = pairingHost,
                    pin = pin,
                    onPinChange = { pin = it.take(6) },
                    pairError = pairError,
                    onPair = ::finishPairing
                )
            }
        }
    }

    private fun scan() {
        generation.incrementAndGet()
        pendingPairing?.close()
        pendingPairing = null
        discovered.clear()
        scanning = true
        stopDiscovery()
        mainHandler.removeCallbacks(scanTimeout)
        mainHandler.postDelayed(scanTimeout, 15_000)
        status = "Searching Android / Google TV, Samsung, LG webOS and Roku…"
        val manager = getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        nsd = manager
        multicast = wifi.createMulticastLock("PrinceTvComposeDiscovery").apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        val active = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) { }
            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.contains("_androidtvremote2._tcp")) return
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { }
                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        val host = serviceInfo.host?.hostAddress ?: return
                        runOnUiThread { addDevice(DiscoveredTv(serviceInfo.serviceName ?: host, host, serviceInfo.port)) }
                    }
                })
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) { }
            override fun onDiscoveryStopped(serviceType: String) { }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { }
        }
        listener = active
        runCatching { manager.discoverServices("_androidtvremote2._tcp.", NsdManager.PROTOCOL_DNS_SD, active) }
        hotspot?.stop()
        hotspot = HotspotIpDiscovery { tv -> runOnUiThread { addDevice(tv) } }.also { it.start() }
    }

    private fun addDevice(tv: DiscoveredTv) {
        if (discovered.none { it.host == tv.host && it.protocol == tv.protocol }) {
            discovered.add(tv)
            status = "Found ${discovered.size} TV candidate(s). Pair to confirm compatibility."
        }
        scanning = false
        mainHandler.removeCallbacks(scanTimeout)
    }

    private fun connect(tv: DiscoveredTv) {
        val attempt = generation.incrementAndGet()
        closeSessions()
        selected = tv
        if (tv.protocol == TvProtocol.ROKU_ECP) {
            status = "Roku TV selected. Local ECP remote is ready."
            return
        }
        status = "Waiting for ${tv.name} approval…"
        worker.execute {
            try {
                when (tv.protocol) {
                    TvProtocol.SAMSUNG_TIZEN -> {
                        val session = SamsungRemoteClient(this, tv.host).connect()
                        if (generation.get() != attempt) { session.close(); return@execute }
                        samsung = session
                    }
                    TvProtocol.LG_WEBOS -> {
                        val session = LgWebOsRemoteClient(this, tv.host).connect()
                        if (generation.get() != attempt) { session.close(); return@execute }
                        lg = session
                    }
                    else -> {
                        val pairing = client.beginPairing(tv.host)
                        if (generation.get() != attempt) { pairing.close(); return@execute }
                        runOnUiThread {
                            pairingHost = tv
                            status = "Enter the 6-character code shown on your TV."
                        }
                        pendingPairing = pairing
                        return@execute
                    }
                }
                runOnUiThread { status = "Connected to ${tv.name}. Remote controls are ready." }
            } catch (e: Exception) {
                runOnUiThread { status = "Connection failed: ${e.message ?: "Check TV approval and retry."}" }
            }
        }
    }

    @Volatile private var pendingPairing: AtvRemoteClient.Pairing? = null

    private fun cancelPairing() {
        generation.incrementAndGet()
        pendingPairing?.close()
        pendingPairing = null
        pairingHost = null
        pin = ""
        pairError = null
        status = "Pairing cancelled. Connect to a TV to use the remote."
    }

    private fun finishPairing() {
        val pairing = pendingPairing ?: run { pairError = "Start pairing again."; return }
        val code = pin.trim()
        if (!code.matches(Regex("[0-9a-fA-F]{6}"))) { pairError = "Enter all 6 hexadecimal characters."; return }
        val attempt = generation.get()
        pairError = null
        status = "Verifying pairing code…"
        worker.execute {
            try {
                val session = pairing.finish(code)
                if (generation.get() != attempt) { session.close(); return@execute }
                remote = session
                pendingPairing = null
                runOnUiThread {
                    pairingHost = null
                    pin = ""
                    status = "Connected to ${selected?.name}. Remote is ready."
                }
            } catch (e: Exception) {
                runOnUiThread { pairError = e.message ?: "Pairing failed. Check the code and retry." }
            }
        }
    }

    private fun manualIp() {
        status = "Use the TV's IPv4 address on the same Wi-Fi, then select Android TV / Samsung / LG / Roku from the device list. Manual IP is available from the scan dialog."
        scan()
    }

    private fun isConnected(): Boolean = when (selected?.protocol) {
        TvProtocol.ROKU_ECP -> selected != null
        TvProtocol.SAMSUNG_TIZEN -> samsung != null
        TvProtocol.LG_WEBOS -> lg != null
        TvProtocol.ANDROID_TV_REMOTE_V2 -> remote != null
        null -> false
    }

    private fun requireConnection(): Boolean {
        if (isConnected()) return true
        Toast.makeText(this, "Connect TV first", Toast.LENGTH_SHORT).show()
        status = "Connect TV first to use the remote."
        return false
    }

    private fun sendKey(key: Int) {
        if (!requireConnection()) return
        val tv = selected ?: return
        val r = remote
        val s = samsung
        val l = lg
        worker.execute {
            try {
                when (tv.protocol) {
                    TvProtocol.ROKU_ECP -> RokuRemoteClient(tv.host).sendAndroidKey(key)
                    TvProtocol.SAMSUNG_TIZEN -> s?.sendKey(key) ?: error("Reconnect to the Samsung TV.")
                    TvProtocol.LG_WEBOS -> l?.sendKey(key) ?: error("Reconnect to the LG TV.")
                    TvProtocol.ANDROID_TV_REMOTE_V2 -> r?.sendKey(key) ?: error("Pair with the Android TV first.")
                }
            } catch (e: Exception) {
                runOnUiThread { status = "Remote command unavailable: ${e.message}" }
            }
        }
    }

    private fun launchShortcut(packageName: String) {
        if (!requireConnection()) return
        Toast.makeText(this, "TV app launch is not supported by the connected TV protocol yet.", Toast.LENGTH_LONG).show()
        status = "Shortcut selected: $packageName. TV app-launch support is not available in this protocol driver yet."
    }

    private fun closeSessions() {
        remote?.close(); remote = null
        samsung?.close(); samsung = null
        lg?.close(); lg = null
        pendingPairing?.close(); pendingPairing = null
    }

    private fun stopDiscovery() {
        listener?.let { l -> nsd?.let { manager -> runCatching { manager.stopServiceDiscovery(l) } } }
        listener = null
        mainHandler.removeCallbacks(scanTimeout)
        multicast?.let { if (it.isHeld) runCatching { it.release() } }
        multicast = null
        hotspot?.stop()
        hotspot = null
    }

    override fun onDestroy() {
        generation.incrementAndGet()
        stopDiscovery()
        closeSessions()
        worker.shutdownNow()
        super.onDestroy()
    }
}

@Composable
private fun PrinceRemoteScreen(
    status: String, connected: Boolean, scanning: Boolean,
    onScan: () -> Unit, onPower: () -> Unit, onKey: (Int) -> Unit,
    onShortcut: (String) -> Unit, onSettings: () -> Unit,
    onBack: () -> Unit, onHome: () -> Unit,
    devices: List<DiscoveredTv>, onSelectDevice: (DiscoveredTv) -> Unit,
    onManualIp: () -> Unit, onDismissPair: () -> Unit,
    pairingHost: DiscoveredTv?, pin: String, onPinChange: (String) -> Unit,
    pairError: String?, onPair: () -> Unit
) {
    var showDevices by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var protocol by remember { mutableStateOf(TvProtocol.ANDROID_TV_REMOTE_V2) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF10151C), Night, Color(0xFF171D29))))) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                GlowIconButton(Icons.Default.PowerSettingsNew, Pink, "Power", onPower, 54)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Smart TV Remote", color = Color(0xFFE4EAF4), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Mint else Amber))
                        Spacer(Modifier.width(6.dp))
                        Text(if (connected) "CONNECTED" else "NOT CONNECTED", color = Muted, fontSize = 9.sp, letterSpacing = 1.2.sp)
                    }
                }
                GlowIconButton(Icons.Default.Wifi, if (connected) Cyan else Muted, "Wi-Fi", { showDevices = true; onScan() }, 54)
            }
            Spacer(Modifier.height(12.dp))
            Text(status, color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center, lineHeight = 15.sp, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(18.dp))
            DPad(onKey)
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                VerticalControl("VOL", onPlus = { onKey(24) }, onMinus = { onKey(25) }, accent = Blue)
                GlowIconButton(Icons.Default.VolumeOff, Muted, "Mute", { onKey(164) }, 58)
                VerticalControl("CH", onPlus = { onKey(166) }, onMinus = { onKey(167) }, accent = Mint)
            }
            Spacer(Modifier.height(25.dp))
            Text("QUICK LAUNCH", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(12.dp))
            val apps = listOf(
                Shortcut("YouTube", "▶", Color(0xFFFF4F57), "com.google.android.youtube"),
                Shortcut("Play Store", "▶", Color(0xFF43D6A3), "com.android.vending"),
                Shortcut("Chrome", "◉", Amber, "com.android.chrome"),
                Shortcut("Netflix", "N", Color(0xFFE50914), "com.netflix.mediaclient"),
                Shortcut("Instagram", "◎", Color(0xFFE66BB6), "com.instagram.android")
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                apps.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { app ->
                            ShortcutTile(app, Modifier.weight(1f)) { onShortcut(app.packageName) }
                        }
                        if (row.size < 3) repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(28.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                GlowIconButton(Icons.Default.ArrowBack, Muted, "Back", onBack, 58)
                GlowIconButton(Icons.Default.Home, Muted, "Home", onHome, 58)
                GlowIconButton(Icons.Default.Settings, Muted, "Settings", onSettings, 58)
            }
            Spacer(Modifier.height(18.dp))
        }
    }
    if (showDevices) {
        AlertDialog(
            onDismissRequest = { showDevices = false },
            containerColor = Panel,
            title = { Text("Discover TVs", color = Color.White) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(if (scanning) "Scanning local Wi-Fi / hotspot…" else "Select a TV candidate. Pairing confirms compatibility.", color = Muted, fontSize = 12.sp)
                    if (scanning) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), color = Cyan, strokeWidth = 2.dp)
                    devices.forEach { tv ->
                        Surface(
                            Modifier.fillMaxWidth().padding(top = 8.dp).clickable { onSelectDevice(tv); showDevices = false },
                            color = PanelLight, shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(tv.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${tv.host} · ${tv.protocol.name.replace('_', ' ')}", color = Muted, fontSize = 10.sp)
                            }
                        }
                    }
                    if (devices.isEmpty()) Text("No TVs found yet. Keep the TV awake and on the same Wi-Fi/hotspot.", color = Muted, modifier = Modifier.padding(top = 12.dp))
                    TextButton(onClick = { onScan() }) { Text("Scan again", color = Cyan) }
                    TextButton(onClick = { showManual = true; showDevices = false }) { Text("Connect by IP", color = Cyan) }
                }
            },
            confirmButton = { TextButton(onClick = { showDevices = false }) { Text("Close", color = Muted) } }
        )
    }
    if (showManual) {
        AlertDialog(
            onDismissRequest = { showManual = false },
            containerColor = Panel,
            title = { Text("Connect by TV IP") },
            text = {
                Column {
                    TextField(value = ip, onValueChange = { ip = it }, label = { Text("TV IPv4 address") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    TvProtocol.values().forEach { item ->
                        Row(Modifier.fillMaxWidth().clickable { protocol = item }, verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.material3.RadioButton(selected = protocol == item, onClick = { protocol = item })
                            Text(item.name.replace('_', ' '), color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val valid = runCatching {
                        val parsed = java.net.InetAddress.getByName(ip.trim())
                        parsed is java.net.Inet4Address && parsed.hostAddress == ip.trim()
                    }.getOrDefault(false)
                    if (valid) {
                        onSelectDevice(DiscoveredTv("TV at $ip", ip.trim(), when (protocol) {
                            TvProtocol.ANDROID_TV_REMOTE_V2 -> 6467
                            TvProtocol.SAMSUNG_TIZEN -> 8002
                            TvProtocol.LG_WEBOS -> 3001
                            TvProtocol.ROKU_ECP -> 8060
                        }, protocol))
                        showManual = false
                    }
                }) { Text("Connect", color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { showManual = false }) { Text("Cancel", color = Muted) } }
        )
    }
    if (pairingHost != null) {
        AlertDialog(
            onDismissRequest = onDismissPair,
            containerColor = Panel,
            title = { Text("Pair with ${pairingHost.name}", color = Color.White) },
            text = {
                Column {
                    Text("Enter the six-character code displayed on your TV.", color = Muted)
                    Spacer(Modifier.height(8.dp))
                    TextField(value = pin, onValueChange = onPinChange, singleLine = true, label = { Text("TV pairing code") })
                    if (pairError != null) Text(pairError, color = Pink, fontSize = 12.sp)
                }
            },
            confirmButton = { TextButton(onClick = onPair) { Text("Pair", color = Cyan) } },
            dismissButton = { TextButton(onClick = onDismissPair) { Text("Cancel", color = Muted) } }
        )
    }
}

private data class Shortcut(val title: String, val symbol: String, val color: Color, val packageName: String)

@Composable
private fun ShortcutTile(app: Shortcut, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier.height(94.dp).shadow(12.dp, RoundedCornerShape(18.dp), ambientColor = app.color.copy(alpha = .22f), spotColor = app.color.copy(alpha = .30f))
            .border(1.dp, app.color.copy(alpha = .7f), RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        color = Color(0xFF171E29), shape = RoundedCornerShape(18.dp)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(app.symbol, color = app.color, fontSize = 31.sp, fontWeight = FontWeight.Bold)
            Text(app.title, color = Color(0xFFDDE5F1), fontSize = 10.sp)
        }
    }
}

@Composable
private fun DPad(onKey: (Int) -> Unit) {
    Box(
        Modifier.size(300.dp).shadow(20.dp, CircleShape, ambientColor = Blue.copy(alpha = .16f), spotColor = Blue.copy(alpha = .2f))
            .background(Brush.radialGradient(listOf(Color(0xFF35465E), Color(0xFF202B3C), Color(0xFF192231))), CircleShape)
            .border(2.dp, Color(0xFF40536D), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        DPadKey("⌃", Blue, Modifier.align(Alignment.TopCenter).padding(top = 18.dp)) { onKey(19) }
        DPadKey("‹", Mint, Modifier.align(Alignment.CenterStart).padding(start = 17.dp)) { onKey(21) }
        DPadKey("›", Mint, Modifier.align(Alignment.CenterEnd).padding(end = 17.dp)) { onKey(22) }
        DPadKey("⌄", Blue, Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp)) { onKey(20) }
        Surface(
            Modifier.size(112.dp).border(2.dp, Color(0xFF4A5E79), CircleShape).clickable { onKey(23) },
            shape = CircleShape, color = Brush.verticalGradient(listOf(Color(0xFF485A73), Color(0xFF283548))).let { PanelLight },
            shadowElevation = 10.dp
        ) {
            Box(contentAlignment = Alignment.Center) { Text("OK", color = Color(0xFFE6EDF8), fontSize = 28.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun DPadKey(label: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(76.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = color, fontSize = 38.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun VerticalControl(label: String, onPlus: () -> Unit, onMinus: () -> Unit, accent: Color) {
    Surface(
        Modifier.width(78.dp).height(164.dp).shadow(14.dp, RoundedCornerShape(40.dp), ambientColor = accent.copy(alpha = .25f), spotColor = accent.copy(alpha = .25f))
            .border(2.dp, accent.copy(alpha = .65f), RoundedCornerShape(40.dp)),
        shape = RoundedCornerShape(40.dp), color = Color(0xFF202A3A)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            Text("+", color = accent, fontSize = 28.sp, modifier = Modifier.clickable(onClick = onPlus))
            Text(label, color = Color(0xFFD7DFEC), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text("−", color = accent, fontSize = 28.sp, modifier = Modifier.clickable(onClick = onMinus))
        }
    }
}

@Composable
private fun GlowIconButton(icon: ImageVector, tint: Color, label: String, onClick: () -> Unit, size: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            Modifier.size(size.dp).shadow(14.dp, CircleShape, ambientColor = tint.copy(alpha = .28f), spotColor = tint.copy(alpha = .3f))
                .border(1.dp, tint.copy(alpha = .55f), CircleShape).clickable(onClick = onClick),
            shape = CircleShape, color = Panel
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size((size * .48f).dp)) }
        }
        if (label == "Mute") Text(label, color = Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
    }
}
