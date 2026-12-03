package com.princeofworld.tvremote

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast

private val Slate = Color(0xFF111722)
private val Panel = Color(0xFF202D40)
private val Blue = Color(0xFF69B8FF)
private val Mint = Color(0xFF55D9C0)
private val Gold = Color(0xFFFFC45C)
private val Red = Color(0xFFFF647D)
private val Purple = Color(0xFFD47BFF)
private val Muted = Color(0xFFB8C4D5)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinceRemoteScreen(
    connected: Boolean,
    connectionStatus: String,
    discoveredTvs: List<DiscoveredTv>,
    onPower: () -> Unit,
    onWifi: () -> Unit,
    onScan: () -> Unit,
    onManualIp: () -> Unit,
    onSelectTv: (DiscoveredTv) -> Unit,
    pairingTvName: String?,
    pairingError: String?,
    onSubmitPin: (String) -> Unit,
    onCancelPairing: () -> Unit,
    onRemoteKey: (Int) -> Unit,
    onLaunchApp: (String) -> Unit,
    onBack: () -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showConnectionSheet by remember { mutableStateOf(false) }
    var pinCode by remember(pairingTvName) { mutableStateOf("") }
    val context = LocalContext.current

    MaterialTheme {
        Column(
            modifier = modifier.fillMaxSize().background(Slate).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                NeonButton("⏻", Red, onPower, Modifier.size(54.dp))
                Text("Prince", color = Color(0xFFF3F6FF), fontSize = 29.sp, fontWeight = FontWeight.Bold)
                NeonButton(if (connected) "⌁" else "⌁", if (connected) Mint else Blue, {
                    showConnectionSheet = true
                    onWifi()
                }, Modifier.size(54.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(if (connected) "●  CONNECTED" else "●  NOT CONNECTED",
                color = if (connected) Mint else Muted, fontSize = 13.sp, letterSpacing = 1.5.sp)
            Spacer(Modifier.height(28.dp))

            Box(Modifier.fillMaxWidth().aspectRatio(1f).border(2.dp, Blue.copy(alpha = .55f), CircleShape)
                .background(Panel.copy(alpha = .85f), CircleShape).padding(12.dp)) {
                NeonButton("⌃", Blue, { guarded(connected, context) { onRemoteKey(19) } },
                    Modifier.align(Alignment.TopCenter).size(66.dp))
                NeonButton("‹", Mint, { guarded(connected, context) { onRemoteKey(21) } },
                    Modifier.align(Alignment.CenterStart).size(66.dp))
                NeonButton("›", Mint, { guarded(connected, context) { onRemoteKey(22) } },
                    Modifier.align(Alignment.CenterEnd).size(66.dp))
                NeonButton("⌄", Blue, { guarded(connected, context) { onRemoteKey(20) } },
                    Modifier.align(Alignment.BottomCenter).size(66.dp))
                NeonButton("OK", Color(0xFFEAF1FF), { guarded(connected, context) { onRemoteKey(23) } },
                    Modifier.align(Alignment.Center).size(112.dp), fontSize = 24)
            }
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                Rocker("VOL", Blue, { guarded(connected, context) { onRemoteKey(24) } },
                    { guarded(connected, context) { onRemoteKey(25) } })
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    NeonButton("◁", Muted, { guarded(connected, context) { onRemoteKey(164) } }, Modifier.size(64.dp))
                    Text("Mute", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                }
                Rocker("CH", Mint, { guarded(connected, context) { onRemoteKey(166) } },
                    { guarded(connected, context) { onRemoteKey(167) } })
            }
            Spacer(Modifier.height(22.dp))
            Text("QUICK LAUNCH", Modifier.fillMaxWidth(), color = Muted, fontSize = 12.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(10.dp))
            val apps = listOf(
                Triple("▶  YOUTUBE", "com.google.android.youtube.tv", Red),
                Triple("▶  PLAY STORE", "com.android.vending", Mint),
                Triple("◉  CHROME", "com.android.chrome", Gold),
                Triple("N  NETFLIX", "com.netflix.ninja", Red),
                Triple("◎  INSTAGRAM", "com.instagram.android", Purple)
            )
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                apps.chunked(3).forEach { rowApps ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        rowApps.forEach { app ->
                            Surface(
                                modifier = Modifier.weight(1f).height(78.dp).clickable { guarded(connected, context) { onLaunchApp(app.second) } },
                                shape = RoundedCornerShape(18.dp), color = Panel,
                                border = BorderStroke(1.5.dp, app.third)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(app.first, color = app.third, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                        textAlign = TextAlign.Center)
                                }
                            }
                        }
                        repeat(3 - rowApps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                NeonButton("←", Muted, onBack, Modifier.size(54.dp))
                NeonButton("⌂", Muted, onHome, Modifier.size(54.dp))
                NeonButton("⚙", Muted, onSettings, Modifier.size(54.dp))
            }
        }
    }

    if (pairingTvName != null) {
        AlertDialog(
            onDismissRequest = onCancelPairing,
            containerColor = Slate,
            title = { Text("Pair with $pairingTvName", color = Color.White) },
            text = {
                Column {
                    Text("Enter the six-character code displayed on your TV.", color = Muted)
                    OutlinedTextField(
                        value = pinCode,
                        onValueChange = { pinCode = it.take(6).uppercase() },
                        singleLine = true,
                        label = { Text("TV pairing code") }
                    )
                    if (pairingError != null) {
                        Text(pairingError, color = Red, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onSubmitPin(pinCode) }) { Text("Pair", color = Mint) }
            },
            dismissButton = {
                TextButton(onClick = onCancelPairing) { Text("Cancel", color = Muted) }
            }
        )
    }

    if (showConnectionSheet) {
        ModalBottomSheet(onDismissRequest = { showConnectionSheet = false }, containerColor = Slate) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                Text("Connect to TV", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(connectionStatus, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                Button(onClick = onScan, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Panel)) {
                    Text("Scan same Wi-Fi / phone hotspot", color = Blue)
                }
                TextButton(onClick = onManualIp, modifier = Modifier.fillMaxWidth()) {
                    Text("Connect using TV IP", color = Mint)
                }
                Text("AVAILABLE TVs", color = Muted, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                LazyColumn(Modifier.height(210.dp)) {
                    items(discoveredTvs, key = { "${it.host}:${it.port}" }) { tv ->
                        Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { showConnectionSheet = false; onSelectTv(tv) },
                            color = Panel, shape = RoundedCornerShape(12.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(tv.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("${tv.host} · ${tv.protocol}", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun guarded(connected: Boolean, context: android.content.Context, action: () -> Unit) {
    if (connected) action() else Toast.makeText(context, "Connect TV first.", Toast.LENGTH_SHORT).show()
}

@Composable
private fun NeonButton(
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontSize: Int = 22
) {
    Surface(modifier = modifier.clickable(onClick = onClick), shape = CircleShape,
        color = Panel, border = BorderStroke(1.5.dp, tint.copy(alpha = .8f))) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, color = tint, fontSize = fontSize.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun Rocker(label: String, tint: Color, plus: () -> Unit, minus: () -> Unit) {
    Surface(modifier = Modifier.width(88.dp).height(142.dp), shape = RoundedCornerShape(42.dp),
        color = Panel, border = BorderStroke(2.dp, tint)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
            Text("+", color = tint, fontSize = 27.sp, modifier = Modifier.clickable { plus() })
            Text(label, color = Color(0xFFE0E8F4), fontSize = 14.sp)
            Text("−", color = tint, fontSize = 25.sp, modifier = Modifier.clickable { minus() })
        }
    }
}
