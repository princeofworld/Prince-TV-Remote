package com.princeofworld.tvremote

import android.widget.Toast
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.LocalContext

private val Slate = Color(0xFF0F1318)
private val Panel = Color(0xFF202B3C)
private val Blue = Color(0xFF55BFFF)
private val Cyan = Color(0xFF57DCCB)
private val Gold = Color(0xFFFFC34D)
private val Red = Color(0xFFFF5964)
private val Purple = Color(0xFFE16BFF)
private val Muted = Color(0xFFB8C3D2)
private val White = Color(0xFFF1F5FC)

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
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = Slate,
            bottomBar = {
                Row(
                    Modifier.fillMaxWidth().background(Slate).padding(horizontal = 34.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BottomRemoteButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                    BottomRemoteButton(Icons.Filled.Home, "Home", onHome)
                    BottomRemoteButton(Icons.Filled.Settings, "Settings", onSettings)
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier.fillMaxSize()
                    .background(Slate)
                    .verticalScroll(rememberScrollState())
                    .padding(innerPadding)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    NeonIconButton(Icons.Filled.PowerSettingsNew, Red, onPower, 52)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Prince", color = White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (connected) "• CONNECTED" else "• NOT CONNECTED",
                            color = if (connected) Cyan else Muted,
                            fontSize = 10.sp,
                            letterSpacing = 1.1.sp
                        )
                    }
                    NeonIconButton(Icons.Filled.Wifi, Blue, {
                        showConnectionSheet = true
                        onWifi()
                    }, 52)
                }

                Spacer(Modifier.height(20.dp))

                Box(
                    Modifier.size(228.dp)
                        .border(2.dp, Blue.copy(alpha = .55f), CircleShape)
                        .background(Panel, CircleShape)
                        .padding(10.dp)
                ) {
                    DPadButton(Icons.Filled.KeyboardArrowUp, Blue,
                        { guarded(connected, context) { onRemoteKey(19) } },
                        Modifier.align(Alignment.TopCenter))
                    DPadButton(Icons.Filled.KeyboardArrowLeft, Cyan,
                        { guarded(connected, context) { onRemoteKey(21) } },
                        Modifier.align(Alignment.CenterStart))
                    DPadButton(Icons.Filled.KeyboardArrowRight, Cyan,
                        { guarded(connected, context) { onRemoteKey(22) } },
                        Modifier.align(Alignment.CenterEnd))
                    DPadButton(Icons.Filled.KeyboardArrowDown, Blue,
                        { guarded(connected, context) { onRemoteKey(20) } },
                        Modifier.align(Alignment.BottomCenter))
                    Surface(
                        modifier = Modifier.align(Alignment.Center).size(100.dp)
                            .clickable { guarded(connected, context) { onRemoteKey(23) } },
                        shape = CircleShape,
                        color = Color(0xFF303D52),
                        border = BorderStroke(2.dp, Blue.copy(alpha = .55f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("OK", color = White, fontSize = 25.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RemoteRocker("VOL", Blue,
                        { guarded(connected, context) { onRemoteKey(24) } },
                        { guarded(connected, context) { onRemoteKey(25) } })
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            modifier = Modifier.size(58.dp).clickable {
                                guarded(connected, context) { onRemoteKey(164) }
                            },
                            shape = CircleShape,
                            color = Panel,
                            border = BorderStroke(1.5.dp, Muted.copy(alpha = .55f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.VolumeOff, null, tint = Muted, modifier = Modifier.size(25.dp))
                            }
                        }
                        Text("Mute", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    RemoteRocker("CH", Gold,
                        { guarded(connected, context) { onRemoteKey(166) } },
                        { guarded(connected, context) { onRemoteKey(167) } })
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    "QUICK LAUNCH",
                    modifier = Modifier.fillMaxWidth(),
                    color = Muted,
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(9.dp))

                val apps = listOf(
                    AppTile("▶", "YouTube", "YouTube", Red),
                    AppTile("▶", "Play Store", "PlayStore", Cyan),
                    AppTile("◉", "Chrome", "Chrome", Gold),
                    AppTile("N", "Netflix", "Netflix", Red),
                    AppTile("◎", "Instagram", "Instagram", Purple)
                )
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    apps.chunked(3).forEach { appRow ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            appRow.forEach { app ->
                                Surface(
                                    modifier = Modifier.weight(1f).height(76.dp).clickable {
                                        guarded(connected, context) { onLaunchApp(app.command) }
                                    },
                                    shape = RoundedCornerShape(17.dp),
                                    color = Panel,
                                    border = BorderStroke(1.5.dp, app.tint)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            app.symbol,
                                            color = app.tint,
                                            fontSize = if (app.command == "Netflix") 29.sp else 25.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(app.label.uppercase(), color = White, fontSize = 9.sp, letterSpacing = .4.sp)
                                    }
                                }
                            }
                            repeat(3 - appRow.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (pairingTvName != null) {
        AlertDialog(
            onDismissRequest = onCancelPairing,
            containerColor = Slate,
            title = { Text("Pair with $pairingTvName", color = White) },
            text = {
                Column {
                    Text("Enter the six-character code displayed on your TV.", color = Muted)
                    OutlinedTextField(
                        value = pinCode,
                        onValueChange = { pinCode = it.take(6).uppercase() },
                        singleLine = true,
                        label = { Text("TV pairing code") }
                    )
                    if (pairingError != null) Text(pairingError, color = Red, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { onSubmitPin(pinCode) }) { Text("Pair", color = Cyan) }
            },
            dismissButton = {
                TextButton(onClick = onCancelPairing) { Text("Cancel", color = Muted) }
            }
        )
    }

    if (showConnectionSheet) {
        ModalBottomSheet(
            onDismissRequest = { showConnectionSheet = false },
            containerColor = Slate
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)
            ) {
                Text("Connect to TV", color = White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text(
                    connectionStatus,
                    color = Muted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Button(
                    onClick = onScan,
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Panel)
                ) { Text("Scan same Wi-Fi / phone hotspot", color = Blue) }
                TextButton(onClick = onManualIp, modifier = Modifier.fillMaxWidth()) {
                    Text("Connect using TV IP", color = Cyan)
                }
                Text(
                    "AVAILABLE TVs",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 14.dp, bottom = 8.dp)
                )
                LazyColumn(Modifier.height(210.dp)) {
                    items(discoveredTvs, key = { "${it.host}:${it.port}" }) { tv ->
                        Surface(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                                showConnectionSheet = false
                                onSelectTv(tv)
                            },
                            color = Panel,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(tv.name, color = White, fontWeight = FontWeight.SemiBold)
                                Text("${tv.host} · ${tv.protocol}", color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class AppTile(val symbol: String, val label: String, val command: String, val tint: Color)

private fun guarded(connected: Boolean, context: android.content.Context, action: () -> Unit) {
    if (connected) action()
    else Toast.makeText(context, "Please connect to TV first via Wi-Fi", Toast.LENGTH_SHORT).show()
}

@Composable
private fun NeonIconButton(
    image: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    diameter: Int
) {
    Surface(
        modifier = Modifier.size(diameter.dp).clickable(onClick = onClick),
        shape = CircleShape,
        color = Panel,
        border = BorderStroke(1.5.dp, tint.copy(alpha = .9f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(image, null, tint = tint, modifier = Modifier.size(25.dp))
        }
    }
}

@Composable
private fun DPadButton(
    image: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.size(66.dp).clickable(onClick = onClick),
        shape = CircleShape,
        color = Color(0xFF273449),
        border = BorderStroke(1.dp, tint.copy(alpha = .35f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(image, null, tint = tint, modifier = Modifier.size(37.dp))
        }
    }
}

@Composable
private fun RemoteRocker(label: String, tint: Color, plus: () -> Unit, minus: () -> Unit) {
    Surface(
        modifier = Modifier.width(76.dp).height(132.dp),
        shape = RoundedCornerShape(38.dp),
        color = Panel,
        border = BorderStroke(2.dp, tint)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly
        ) {
            Text("+", color = tint, fontSize = 27.sp, modifier = Modifier.clickable { plus() })
            Text(label, color = White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("−", color = tint, fontSize = 25.sp, modifier = Modifier.clickable { minus() })
        }
    }
}

@Composable
private fun BottomRemoteButton(
    image: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            modifier = Modifier.size(54.dp).clickable(onClick = onClick),
            shape = CircleShape,
            color = Panel,
            border = BorderStroke(1.5.dp, Blue.copy(alpha = .42f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(image, null, tint = Muted, modifier = Modifier.size(25.dp))
            }
        }
        Text(label, color = Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 2.dp))
    }
}
