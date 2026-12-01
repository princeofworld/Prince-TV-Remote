package com.princeofworld.tvremote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class DiscoveredTv(val name: String, val host: String, val port: Int, val serviceType: String)

class MainActivity : ComponentActivity() {
    private lateinit var discovery: TvDiscovery
    private val devices = mutableStateListOf<DiscoveredTv>()
    private var scanning by mutableStateOf(false)
    private var status by mutableStateOf("Same Wi-Fi network par TV search karein.")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        discovery = TvDiscovery(this) { tv ->
            runOnUiThread {
                if (devices.none { it.host == tv.host && it.port == tv.port }) devices.add(tv)
            }
        }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text("Prince TV Remote", style = MaterialTheme.typography.headlineMedium)
                        Text("Compatible Android TV / Google TV ko local Wi-Fi par dhoondhein.")
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = {
                                devices.clear()
                                status = "Searching for compatible TVs…"
                                scanning = true
                                discovery.start()
                            }, enabled = !scanning) { Text("Search TVs") }
                            Button(onClick = {
                                discovery.stop()
                                scanning = false
                                status = "Search stopped."
                            }, enabled = scanning) { Text("Stop") }
                        }
                        if (scanning) CircularProgressIndicator()
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                        if (devices.isEmpty()) {
                            Text("Abhi koi compatible TV nahi mila. TV aur phone ko ek hi Wi-Fi/hotspot network par rakhein.")
                        } else {
                            Text("Found TVs", style = MaterialTheme.typography.titleLarge)
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(devices) { tv ->
                                    Card(Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(tv.name, style = MaterialTheme.typography.titleMedium)
                                            Text("${tv.host}:${tv.port}")
                                            Text(if (tv.serviceType.contains("remote2")) "Android TV Remote v2 service" else "Legacy remote service")
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Note: Discovery milna pairing/control support ki guarantee nahi hai. Secure PIN pairing aur remote controls abhi implement nahi hue; is version mein app sirf compatible services discover karta hai.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (::discovery.isInitialized) discovery.stop()
        super.onDestroy()
    }
}

private class TvDiscovery(context: Context, private val onFound: (DiscoveredTv) -> Unit) {
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val listeners = mutableListOf<NsdManager.DiscoveryListener>()
    private val serviceTypes = listOf("_androidtvremote2._tcp.", "_androidtvremote._tcp.")

    @Suppress("DEPRECATION")
    fun start() {
        stop()
        serviceTypes.forEach { type ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    if (serviceInfo.serviceType.contains("androidtvremote")) {
                        manager.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(info: NsdServiceInfo) {
                                val host = info.host?.hostAddress ?: return
                                onFound(DiscoveredTv(info.serviceName, host, info.port, info.serviceType))
                            }
                        })
                    }
                }
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { manager.stopServiceDiscovery(this) }
                }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    runCatching { manager.stopServiceDiscovery(this) }
                }
            }
            listeners += listener
            manager.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun stop() {
        listeners.toList().forEach { listener ->
            runCatching { manager.stopServiceDiscovery(listener) }
        }
        listeners.clear()
    }
}
