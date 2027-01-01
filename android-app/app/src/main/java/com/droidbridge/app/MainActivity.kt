package com.droidbridge.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.droidbridge.app.core.BridgeState
import com.droidbridge.app.core.NetworkUtils
import com.droidbridge.app.service.DroidAccessibilityService
import com.droidbridge.app.service.DroidBridgeService
import com.droidbridge.app.service.DroidNotificationListener

private val BgCanvas = Color(0xFF090C10)
private val SurfaceCard = Color(0xFF12171E)
private val SurfaceInset = Color(0xFF0D1117)
private val BorderSubtle = Color(0xFF212936)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8B99AD)
private val AccentEmerald = Color(0xFF10B981)
private val DangerRed = Color(0xFFEF4444)
private val WarnAmber = Color(0xFFF59E0B)

class MainActivity : ComponentActivity() {

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startBridgeService(result.resultCode, result.data)
        } else {
            Toast.makeText(this, "Screen mirror skipped — running in Control-Only mode", Toast.LENGTH_SHORT).show()
            startBridgeService(0, null)
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BridgeState.init(this)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgCanvas,
                    surface = SurfaceCard,
                    primary = AccentEmerald,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgCanvas) {
                    AndroDiveHomeScreen(
                        onStartClicked = { requestScreenCaptureAndStart() },
                        onStopClicked = { stopBridgeService() },
                        onToggleTunnel = { enabled -> toggleTunnel(enabled) },
                        onOpenAccessibility = { openAccessibilitySettings() },
                        onOpenBatteryOpt = { requestIgnoreBatteryOptimizations() },
                        onOpenAllFiles = { openAllFilesAccess() },
                        onOpenNotifications = { openNotificationAccess() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BridgeState.refreshIps()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        BridgeState.update {
            it.copy(
                accessibilityEnabled = DroidAccessibilityService.isConnected(),
                notificationAccessEnabled = DroidNotificationListener.instance != null,
                batteryOptimizationIgnored = pm.isIgnoringBatteryOptimizations(packageName)
            )
        }
    }

    private fun requestScreenCaptureAndStart() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    private fun startBridgeService(resultCode: Int, data: Intent?) {
        val intent = Intent(this, DroidBridgeService::class.java).apply {
            action = DroidBridgeService.ACTION_START
            putExtra(DroidBridgeService.EXTRA_RESULT_CODE, resultCode)
            if (data != null) putExtra(DroidBridgeService.EXTRA_RESULT_DATA, data)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopBridgeService() {
        val intent = Intent(this, DroidBridgeService::class.java).apply {
            action = DroidBridgeService.ACTION_STOP
        }
        startService(intent)
    }

    private fun toggleTunnel(enabled: Boolean) {
        val intent = Intent(this, DroidBridgeService::class.java).apply {
            action = DroidBridgeService.ACTION_TOGGLE_TUNNEL
            putExtra(DroidBridgeService.EXTRA_ENABLE_TUNNEL, enabled)
        }
        if (BridgeState.state.value.isRunning) {
            startService(intent)
        } else {
            BridgeState.setTunnelEnabled(this, enabled)
        }
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openNotificationAccess() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            Toast.makeText(this, "Storage access already granted", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun AndroDiveHomeScreen(
    onStartClicked: () -> Unit,
    onStopClicked: () -> Unit,
    onToggleTunnel: (Boolean) -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBatteryOpt: () -> Unit,
    onOpenAllFiles: () -> Unit,
    onOpenNotifications: () -> Unit
) {
    val context = LocalContext.current
    val state by BridgeState.state.collectAsState()

    var menuExpanded by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showPermissionsDialog by remember { mutableStateOf(false) }

    val lanUrl = "http://${state.lanIp}:${state.port}"
    val tailscaleUrl = state.tailscaleIp?.let { "http://$it:${state.port}" }
    val primaryUrl = state.tunnelUrl ?: lanUrl
    val webAutoUrl = "$primaryUrl/?token=${state.token}"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Minimal Premium Top Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "AndroDive",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.isRunning) AccentEmerald else TextMuted)
                    )
                    Text(
                        text = if (state.isRunning) {
                            "LIVE • ${state.connectedClients} client • ${state.currentFps} fps"
                        } else {
                            "READY • Port ${state.port}"
                        },
                        color = if (state.isRunning) AccentEmerald else TextMuted,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showQrDialog = true }) {
                    Icon(Icons.Default.QrCode2, contentDescription = "Pair QR", tint = TextPrimary)
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = TextPrimary)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = SurfaceCard
                    ) {
                        DropdownMenuItem(
                            text = { Text("Settings (Port, Cursor, Voice)", color = TextPrimary) },
                            onClick = { menuExpanded = false; showSettingsDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Activity Log (${state.logs.size})", color = TextPrimary) },
                            onClick = { menuExpanded = false; showLogsDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Permissions", color = TextPrimary) },
                            onClick = { menuExpanded = false; showPermissionsDialog = true }
                        )
                    }
                }
            }
        }

        // User-Touch Pause Banner (when user interrupts automation)
        if (state.isPausedByUser) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2B2111)),
                border = BorderStroke(1.dp, WarnAmber),
                shape = RoundedCornerShape(14.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Control Paused", color = WarnAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("You touched the screen. Resume when ready.", color = TextPrimary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { BridgeState.setPausedByUser(false, "Resumed from app") },
                        colors = ButtonDefaults.buttonColors(containerColor = WarnAmber, contentColor = BgCanvas),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Resume", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        // Primary Hero Control Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, if (state.isRunning) AccentEmerald.copy(alpha = 0.65f) else BorderSubtle),
            shape = RoundedCornerShape(20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Clean Power Button with subtle outer ring
                Box(
                    modifier = Modifier
                        .size(124.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.dp,
                            color = (if (state.isRunning) DangerRed else AccentEmerald).copy(alpha = 0.35f),
                            shape = CircleShape
                        )
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(if (state.isRunning) DangerRed else AccentEmerald)
                        .clickable {
                            if (state.isRunning) onStopClicked() else onStartClicked()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.PowerSettingsNew,
                            contentDescription = if (state.isRunning) "Stop AndroDive" else "Start AndroDive",
                            tint = BgCanvas,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (state.isRunning) "STOP" else "START",
                            color = BgCanvas,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            letterSpacing = 1.sp
                        )
                    }
                }

                if (state.lastError != null) {
                    Text(
                        text = state.lastError ?: "",
                        color = DangerRed,
                        fontSize = 12.sp
                    )
                }

                // Clean Connection Fields
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.tunnelUrl != null) {
                        ConnectionRow(
                            label = "PUBLIC TUNNEL",
                            value = state.tunnelUrl!!,
                            highlight = true,
                            onCopy = { copyText(context, state.tunnelUrl!!) }
                        )
                    }
                    ConnectionRow(
                        label = "LAN IP : PORT",
                        value = lanUrl,
                        onCopy = { copyText(context, lanUrl) }
                    )
                    if (tailscaleUrl != null) {
                        ConnectionRow(
                            label = "TAILSCALE",
                            value = tailscaleUrl,
                            onCopy = { copyText(context, tailscaleUrl) }
                        )
                    }
                    ConnectionRow(
                        label = "ACCESS TOKEN",
                        value = state.token,
                        onCopy = { copyText(context, state.token) },
                        trailingIcon = {
                            IconButton(onClick = { BridgeState.regenerateToken(context) }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Rotate Token", tint = TextMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { copyText(context, webAutoUrl) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgCanvas),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(7.dp))
                        Text("Copy Full URL", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    OutlinedButton(
                        onClick = { copyText(context, "$primaryUrl/mcp") },
                        modifier = Modifier.height(48.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("MCP", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Sleek Remote Tunnel Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Remote Internet Tunnel", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.tunnelStatus,
                        color = if (state.tunnelUrl != null) AccentEmerald else TextMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = state.tunnelEnabled,
                    onCheckedChange = onToggleTunnel,
                    colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentEmerald)
                )
            }
        }

        // Compact Smart Permissions Card (expands prompt only if Accessibility is OFF)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (!state.accessibilityEnabled) onOpenAccessibility()
                    else showPermissionsDialog = true
                },
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, if (state.accessibilityEnabled) BorderSubtle else DangerRed.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (state.accessibilityEnabled) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (state.accessibilityEnabled) AccentEmerald else DangerRed,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.accessibilityEnabled) "Full Control Ready" else "Enable Accessibility Service",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        text = if (state.accessibilityEnabled) {
                            "Cursor: ${if (state.cursorEnabled) "ON" else "OFF"} • Tap to manage permissions"
                        } else {
                            "Required for touch, cursor, UI tree & app control"
                        },
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                Text(
                    text = if (state.accessibilityEnabled) "MANAGE" else "OPEN",
                    color = if (state.accessibilityEnabled) AccentEmerald else DangerRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }

    // QR Pairing Modal
    if (showQrDialog) {
        val qrBmp = remember(webAutoUrl) { NetworkUtils.generateQrBitmap(webAutoUrl, 600) }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Pair Device or AI Agent", color = TextPrimary) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (qrBmp != null) {
                        Image(
                            bitmap = qrBmp.asImageBitmap(),
                            contentDescription = "AndroDive QR Code",
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                    Text(webAutoUrl, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = { copyText(context, webAutoUrl) }) { Text("Copy URL", color = AccentEmerald) }
            },
            dismissButton = {
                TextButton(onClick = { showQrDialog = false }) { Text("Close", color = TextMuted) }
            }
        )
    }

    // Settings Modal (moved cleanly under 3-dot menu)
    if (showSettingsDialog) {
        var portText by remember { mutableStateOf(state.port.toString()) }
        var tunnelTok by remember { mutableStateOf(state.customTunnelToken) }
        var cursorOn by remember { mutableStateOf(state.cursorEnabled) }
        var wakeOn by remember { mutableStateOf(state.wakeWordEnabled) }
        var wakePhrase by remember { mutableStateOf(state.wakeWordPhrase) }

        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = SurfaceCard,
            title = { Text("AndroDive Settings", color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Visual Mouse Cursor", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Animated pointer & tap pulse on screen", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = cursorOn,
                            onCheckedChange = { cursorOn = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentEmerald)
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Voice Wake Word (Optional)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Customize trigger phrase (Stage 2 Voice)", color = TextMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = wakeOn,
                            onCheckedChange = { wakeOn = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentEmerald)
                        )
                    }

                    if (wakeOn) {
                        OutlinedTextField(
                            value = wakePhrase,
                            onValueChange = { wakePhrase = it },
                            label = { Text("Wake Phrase (e.g. يا أندرو)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentEmerald,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            )
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Server Port (default 8765)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentEmerald,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )

                    OutlinedTextField(
                        value = tunnelTok,
                        onValueChange = { tunnelTok = it },
                        label = { Text("Cloudflare Named Tunnel Token (Optional)") },
                        placeholder = { Text("Leave blank for free quick tunnel") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentEmerald,
                            unfocusedBorderColor = BorderSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val p = portText.toIntOrNull() ?: 8765
                    BridgeState.setPort(context, p)
                    BridgeState.setCustomTunnelToken(context, tunnelTok)
                    BridgeState.setCursorEnabled(context, cursorOn)
                    BridgeState.setWakeWordSettings(context, wakeOn, wakePhrase)
                    showSettingsDialog = false
                }) { Text("Save", color = AccentEmerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Cancel", color = TextMuted) }
            }
        )
    }

    // Activity Log Modal (moved cleanly under 3-dot menu!)
    if (showLogsDialog) {
        AlertDialog(
            onDismissRequest = { showLogsDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Activity Log", color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.logs.isEmpty()) {
                        Text("No activity recorded yet.", color = TextMuted, fontSize = 12.sp)
                    } else {
                        state.logs.take(50).forEach { entry ->
                            Text(
                                text = "[${entry.timestamp}] ${entry.source}/${entry.action}: ${entry.detail}",
                                color = TextMuted,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val all = state.logs.joinToString("\n") { "[${it.timestamp}] ${it.source}/${it.action}: ${it.detail}" }
                    copyText(context, all.ifBlank { "No logs" })
                }) { Text("Copy", color = AccentEmerald) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { BridgeState.clearLogs() }) { Text("Clear", color = DangerRed) }
                    TextButton(onClick = { showLogsDialog = false }) { Text("Close", color = TextMuted) }
                }
            }
        )
    }

    // Permissions Manager Modal
    if (showPermissionsDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionsDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Device Permissions", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PermissionRow(
                        title = "Accessibility Service",
                        subtitle = "Touch, cursor, UI tree, apps & settings",
                        granted = state.accessibilityEnabled,
                        required = true,
                        onClick = onOpenAccessibility
                    )
                    PermissionRow(
                        title = "Screen Mirror & Record",
                        subtitle = if (state.screenCaptureActive) "Active" else "Granted on START",
                        granted = state.screenCaptureActive,
                        required = false,
                        onClick = { showPermissionsDialog = false; if (!state.isRunning) onStartClicked() }
                    )
                    PermissionRow(
                        title = "Battery Exemption",
                        subtitle = "Keep alive when screen locks",
                        granted = state.batteryOptimizationIgnored,
                        required = false,
                        onClick = onOpenBatteryOpt
                    )
                    PermissionRow(
                        title = "All Files Access",
                        subtitle = "Optional: /sdcard file manager",
                        granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager(),
                        required = false,
                        onClick = onOpenAllFiles
                    )
                    PermissionRow(
                        title = "Notifications Reader",
                        subtitle = "Optional: Read active notifications",
                        granted = state.notificationAccessEnabled,
                        required = false,
                        onClick = onOpenNotifications
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showPermissionsDialog = false }) { Text("Done", color = AccentEmerald) }
            }
        )
    }
}

@Composable
private fun ConnectionRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    onCopy: () -> Unit,
    trailingIcon: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SurfaceInset)
            .border(1.dp, if (highlight) AccentEmerald else BorderSubtle, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(
                text = value,
                color = if (highlight) AccentEmerald else TextPrimary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailingIcon?.invoke()
        IconButton(onClick = onCopy) {
            Icon(Icons.Default.ContentCopy, contentDescription = "Copy $label", tint = TextMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    required: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceInset)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (granted) AccentEmerald else if (required) DangerRed else WarnAmber,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
        Text(
            text = if (granted) "ON" else "OPEN",
            color = if (granted) AccentEmerald else TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("AndroDive", text))
    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
}
