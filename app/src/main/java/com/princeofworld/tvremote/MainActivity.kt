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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

class MainActivity : ComponentActivity() {
    private var status by mutableStateOf("●  NOT CONNECTED")
    private val discoveredTvs = mutableStateListOf<DiscoveredTv>()
    private fun setStatus(value: CharSequence) { status = value.toString() }
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val connectionGeneration = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var client: AtvRemoteClient
    private lateinit var discovery: TvDiscovery
    private var hotspotIpDiscovery: HotspotIpDiscovery? = null
    private val hotspotFallback = Runnable {
        if (!isFinishing && !isDestroyed) {
            setStatus("mDNS scan running; checking the local network too…")
            hotspotIpDiscovery?.stop()
            hotspotIpDiscovery = HotspotIpDiscovery(::onTvFound).also { it.start() }
        }
    }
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
            PrinceRemoteScreen(status, discoveredTvs,
                onPower = { sendKey(26) }, onScan = { startScan() },
                onManualIp = { showManualIpEntry() }, onSelectTv = { beginPairing(it) },
                onKey = { sendKey(it) }, onAbout = { showAboutDeveloper() },
                onLaunchApp = { name -> when(name) {
                    "YouTube" -> launchTvApp("com.google.android.youtube.tv","com.google.android.youtube","YouTube")
                    "Play Store" -> launchTvApp("com.android.vending","Play Store")
                    "Chrome" -> launchTvApp("com.android.chrome","Chrome")
                    "Netflix" -> launchTvApp("com.netflix.ninja","com.netflix.mediaclient","Netflix")
                    "Instagram" -> launchTvApp("com.instagram.android","Instagram")
                } }
            )
        }
    }

    private fun showConnectionOptions() = Unit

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
        connectionGeneration.incrementAndGet()
        remoteSession?.close()
        remoteSession = null
        samsungSession?.close()
        samsungSession = null
        lgSession?.close()
        lgSession = null
        selectedTv = null


        knownHosts.clear()
        discoveredTvs.clear()
        mainHandler.removeCallbacks(hotspotFallback)
        hotspotIpDiscovery?.stop()
        hotspotIpDiscovery = null
        setStatus("Searching for supported Android / Google TV, Samsung, LG webOS and Roku TVs on this local network…")
        // Always schedule the unicast subnet scan, even if Android NSD/mDNS
        // is unavailable, filtered by a hotspot, or throws on this device.
        runCatching { discovery.start() }.onFailure {
            setStatus("mDNS unavailable; checking Wi-Fi / hotspot subnet…")
        }
        mainHandler.postDelayed(hotspotFallback, 900)
    }

    private fun onTvFound(tv: DiscoveredTv) {
        runOnUiThread {
            val key = "${tv.host}:${tv.port}"
            if (!knownHosts.add(key)) return@runOnUiThread
            if (discoveredTvs.none { it.host == tv.host && it.port == tv.port }) discoveredTvs.add(tv)
            setStatus("Found ${knownHosts.size} network candidate(s). Compatibility is confirmed only after protocol pairing succeeds.")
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

            setStatus("Verifying Roku TV and local ECP access…")
            worker.execute {
                try {
                    if (!RokuRemoteClient.isRoku(tv.host)) {
                        throw IllegalStateException("This device did not identify itself as a Roku TV with ECP enabled.")
                    }
                    // A successful device-info response proves the ECP endpoint is reachable.
                    if (connectionGeneration.get() != attempt) return@execute
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post

                        setStatus("Roku TV verified on the local network. Remote controls are ready.")
                        Toast.makeText(this, "Roku TV verified", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) return@post

                        setStatus("Roku connection failed: " + (error.message ?: "Check Roku network access."))
                        Toast.makeText(this, status, Toast.LENGTH_LONG).show()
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
            setStatus("Waiting for Samsung TV approval… Accept the remote-control prompt on the TV.")
            worker.execute {
                try {
                    val session = SamsungRemoteClient(this, tv.host).connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    samsungSession = session
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }

                        setStatus("Samsung TV connected. Remote controls are ready.")
                        Toast.makeText(this, "Samsung TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        setStatus("Samsung connection failed: " + (error.message ?: "Check the TV approval prompt and try again."))
                        Toast.makeText(this, status, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        if (tv.protocol == TvProtocol.LG_WEBOS) {
            setStatus("Waiting for LG webOS approval… Accept the connection prompt on the TV.")
            worker.execute {
                try {
                    val session = LgWebOsRemoteClient(this, tv.host).connect()
                    if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                    lgSession = session
                    mainHandler.post {
                        if (connectionGeneration.get() != attempt) { session.close(); return@post }

                        setStatus("LG webOS connected. Remote controls are ready.")
                        Toast.makeText(this, "LG TV connected", Toast.LENGTH_SHORT).show()
                    }
                } catch (error: Exception) {
                    mainHandler.post {
                        setStatus("LG webOS connection failed: " + (error.message ?: "Check the TV approval prompt and retry."))
                        Toast.makeText(this, status, Toast.LENGTH_LONG).show()
                    }
                }
            }
            return
        }
        setStatus("Checking Android TV Remote v2 compatibility (EVM / Chinese OEM models included when supported) at ${tv.host}…")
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
                            setStatus("Pairing cancelled.")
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
                                    setStatus("Verifying pairing code…")
                                    worker.execute {
                                        try {
                                            val session = pairing.finish(code)
                                            if (connectionGeneration.get() != attempt) { session.close(); return@execute }
                                            remoteSession = session
                                            mainHandler.post {
                                                if (connectionGeneration.get() != attempt) { session.close(); return@post }
                                                dialog.dismiss()

                                                setStatus("Connected to ${tv.name}. Remote is ready.")
                                                Toast.makeText(this, "TV paired successfully", Toast.LENGTH_SHORT).show()
                                            }
                                        } catch (error: Exception) {
                                            pairing.close()
                                            mainHandler.post {
                                                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                                                setStatus("Pairing failed: ${error.message ?: "Unknown error"}")
                                                Toast.makeText(this, status, Toast.LENGTH_LONG).show()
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
                    setStatus("Could not start pairing: $detail")
                    Toast.makeText(this, status, Toast.LENGTH_LONG).show()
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

    private fun sendKey(keyCode: Int) {
        val tv = selectedTv
        if (tv?.protocol == TvProtocol.ROKU_ECP) {
            worker.execute {
                try {
                    RokuRemoteClient(tv.host).sendAndroidKey(keyCode)
                } catch (error: Exception) {
                    mainHandler.post {
                        setStatus("Roku remote command failed: " + (error.message ?: "Check Roku network access."))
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
                        setStatus("Samsung remote command failed: " + (error.message ?: "Reconnect to the TV."))
                        samsungSession?.close()
                        samsungSession = null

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
                    setStatus("LG webOS remote command failed: " + (error.message ?: "Reconnect to the TV."))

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
                    setStatus("Remote disconnected: ${error.message ?: "Reconnect and pair again."}")

                    remoteSession?.close()
                    remoteSession = null
                }
            }
        }
    }

    override fun onDestroy() {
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


private val Bg = Color(0xFF0F1318)
private val Surface = Color(0xFF1B2432)
private val Cyan = Color(0xFF4ADCF5)
private val Mint = Color(0xFF5CE4C7)
private val Blue = Color(0xFF69B5FF)
private val Muted = Color(0xFFAAB7CC)
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun PrinceRemoteScreen(status:String,tvs:List<DiscoveredTv>,onPower:()->Unit,onScan:()->Unit,onManualIp:()->Unit,onSelectTv:(DiscoveredTv)->Unit,onKey:(Int)->Unit,onAbout:()->Unit,onLaunchApp:(String)->Unit) {
 var sheet by remember { mutableStateOf(false) }
 Scaffold(containerColor=Bg,bottomBar={
  Row(Modifier.fillMaxWidth().background(Bg).navigationBarsPadding().padding(horizontal=28.dp,vertical=10.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
   BottomKey(Icons.AutoMirrored.Filled.ArrowBack,"Back"){onKey(4)}
   BottomKey(Icons.Default.Home,"Home"){onKey(3)}
   BottomKey(Icons.Default.Settings,"Settings",onAbout)
  }
 }) { pad ->
  Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
   Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
    RoundKey(Icons.Default.PowerSettingsNew,Color(0xFFFF6474),onPower)
    Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
     Text("Prince",color=Color(0xFFF1F5FF),fontSize=27.sp,fontWeight=FontWeight.Bold)
     Text(status,color=Muted,fontSize=10.sp,maxLines=1)
    }
    RoundKey(Icons.Default.Wifi,Cyan){sheet=true}
   }
   Spacer(Modifier.height(14.dp))
   Box(Modifier.size(230.dp).shadow(14.dp,CircleShape).background(Color(0xFF202B3C),CircleShape).border(2.dp,Color(0xFF354963),CircleShape),contentAlignment=Alignment.Center) {
    Column(Modifier.fillMaxSize().padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceBetween) {
     IconButton({onKey(19)}){Icon(Icons.Default.KeyboardArrowUp,"Up",tint=Blue,modifier=Modifier.size(42.dp))}
     Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
      IconButton({onKey(21)}){Icon(Icons.Default.KeyboardArrowLeft,"Left",tint=Mint,modifier=Modifier.size(42.dp))}
      Box(Modifier.size(110.dp).shadow(8.dp,CircleShape).background(Color(0xFF29364B),CircleShape).border(2.dp,Color(0xFF45566F),CircleShape).clickable{onKey(23)},contentAlignment=Alignment.Center){Text("OK",color=Color.White,fontSize=25.sp)}
      IconButton({onKey(22)}){Icon(Icons.Default.KeyboardArrowRight,"Right",tint=Mint,modifier=Modifier.size(42.dp))}
     }
     IconButton({onKey(20)}){Icon(Icons.Default.KeyboardArrowDown,"Down",tint=Blue,modifier=Modifier.size(42.dp))}
    }
   }
   Spacer(Modifier.height(16.dp))
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
    Pill("VOL",Blue,{onKey(24)},{onKey(25)})
    Column(horizontalAlignment=Alignment.CenterHorizontally) {
     Box(Modifier.size(58.dp).shadow(8.dp,CircleShape).background(Surface,CircleShape).border(1.dp,Color(0xFF39465A),CircleShape).clickable{onKey(164)},contentAlignment=Alignment.Center){Icon(Icons.AutoMirrored.Filled.VolumeOff,"Mute",tint=Muted)}
     Text("Mute",color=Muted,fontSize=11.sp)
    }
    Pill("CH",Color(0xFFFFC44D),{onKey(166)},{onKey(167)})
   }
   Spacer(Modifier.height(18.dp))
   Text("QUICK LAUNCH",Modifier.fillMaxWidth(),color=Muted,fontSize=11.sp,fontWeight=FontWeight.SemiBold)
   Spacer(Modifier.height(9.dp))
   val apps=listOf(Triple("YouTube","▶",Color(0xFFFF5366)),Triple("Play Store","▶",Mint),Triple("Chrome","◉",Color(0xFFFFC44D)),Triple("Netflix","N",Color(0xFFFF3448)),Triple("Instagram","◎",Color(0xFFD77BFF)))
   apps.chunked(3).forEach { group ->
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
     group.forEach{(name,glyph,accent)->Box(Modifier.weight(1f).height(76.dp).shadow(8.dp,RoundedCornerShape(17.dp)).background(Surface,RoundedCornerShape(17.dp)).border(1.dp,accent,RoundedCornerShape(17.dp)).clickable{onLaunchApp(name)},contentAlignment=Alignment.Center){
      Column(horizontalAlignment=Alignment.CenterHorizontally){Text(glyph,color=accent,fontSize=if(name=="Netflix")34.sp else 27.sp,fontWeight=FontWeight.Bold);Text(name,color=Color(0xFFDCE5F3),fontSize=10.sp)}
     }}
     if(group.size<3) repeat(3-group.size){Spacer(Modifier.weight(1f))}
    }
    Spacer(Modifier.height(8.dp))
   }
  }
 }
 if(sheet) ModalBottomSheet(onDismissRequest={sheet=false},containerColor=Surface) {
  Column(Modifier.fillMaxWidth().padding(horizontal=22.dp).padding(bottom=28.dp)) {
   Text("Connect to TV",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold)
   Text("Discover TVs on the same Wi-Fi or phone hotspot, or connect by IP.",color=Muted,fontSize=13.sp,modifier=Modifier.padding(vertical=8.dp))
   Button(onClick=onScan,modifier=Modifier.fillMaxWidth()){Text("Scan same Wi-Fi / phone hotspot")}
   OutlinedButton(onClick=onManualIp,modifier=Modifier.fillMaxWidth()){Text("Connect using TV IP")}
   Text("AVAILABLE TVs",color=Muted,fontSize=11.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(top=12.dp))
   if(tvs.isEmpty()) Text("No TVs found yet. Start a scan to search this network.",color=Muted,modifier=Modifier.padding(vertical=12.dp))
   tvs.forEach{tv->Row(Modifier.fillMaxWidth().clickable{sheet=false;onSelectTv(tv)}.padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
    Icon(Icons.Default.Tv,null,tint=Cyan);Column(Modifier.weight(1f).padding(start=12.dp)){Text(tv.name,color=Color.White);Text("${tv.host}:${tv.port} · ${tv.protocol.name}",color=Muted,fontSize=11.sp)};Icon(Icons.Default.ChevronRight,null,tint=Muted)
   };HorizontalDivider(color=Color(0xFF354257))}
  }
 }
}
@Composable private fun RoundKey(icon:androidx.compose.ui.graphics.vector.ImageVector,tint:Color,onClick:()->Unit){
 Box(Modifier.size(54.dp).shadow(10.dp,CircleShape).background(Surface,CircleShape).border(1.dp,tint.copy(alpha=.6f),CircleShape).clickable(onClick=onClick),contentAlignment=Alignment.Center){Icon(icon,null,tint=tint,modifier=Modifier.size(27.dp))}
}
@Composable private fun Pill(label:String,tint:Color,plus:()->Unit,minus:()->Unit){
 Column(Modifier.width(72.dp).height(148.dp).shadow(9.dp,RoundedCornerShape(34.dp)).background(Surface,RoundedCornerShape(34.dp)).border(1.5.dp,tint,RoundedCornerShape(34.dp)),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceEvenly){
  Text("+",color=tint,fontSize=27.sp,modifier=Modifier.clickable{plus()});Text(label,color=Color(0xFFD8E2F1),fontSize=13.sp);Text("−",color=tint,fontSize=27.sp,modifier=Modifier.clickable{minus()})
 }
}
@Composable private fun BottomKey(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,onClick:()->Unit){
 Box(Modifier.size(62.dp).shadow(9.dp,CircleShape).background(Surface,CircleShape).border(1.dp,Color(0xFF34445A),CircleShape).clickable(onClick=onClick),contentAlignment=Alignment.Center){Icon(icon,label,tint=Color(0xFFB8C8E0),modifier=Modifier.size(27.dp))}
}
