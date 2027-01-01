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
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.droidbridge.app.core.BridgeUiState
import com.droidbridge.app.core.NetworkUtils
import com.droidbridge.app.service.DroidAccessibilityService
import com.droidbridge.app.service.DroidBridgeService
import com.droidbridge.app.service.DroidNotificationListener

private val BgCanvas = Color(0xFF0B0E11)
private val SurfaceCard = Color(0xFF141920)
private val BorderSubtle = Color(0xFF232B35)
private val TextPrimary = Color(0xFFF0F4F8)
private val TextMuted = Color(0xFF94A3B8)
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
            // Start server even without MediaProjection (Accessibility screenshot + full control still work!)
            Toast.makeText(this, "Screen stream skipped — server started in Control-Only mode", Toast.LENGTH_SHORT).show()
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
                    DroidBridgeHomeScreen(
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
private fun DroidBridgeHomeScreen(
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
    var showQrDialog by remember { mutableStateOf(false) }
    var showConfigDialog by remember { mutableStateOf(false) }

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
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "DroidBridge",
                    color = TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.isRunning) "ONLINE • ${state.connectedClients} client(s) • ${state.currentFps} fps" else "READY • One-tap Android Control",
                    color = if (state.isRunning) AccentEmerald else TextMuted,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            OutlinedButton(
                onClick = { showConfigDialog = true },
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Port: ${state.port}", color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        }

        // One-Tap Power Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, if (state.isRunning) AccentEmerald else BorderSubtle),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(112.dp)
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
                            contentDescription = if (state.isRunning) "Stop Server" else "Start Server",
                            tint = Color(0xFF0B0E11),
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = if (state.isRunning) "STOP" else "START",
                            color = Color(0xFF0B0E11),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp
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

                // Connection Details
                ConnectionRow(label = "LAN IP : PORT", value = lanUrl, onCopy = { copyText(context, lanUrl) })
                if (tailscaleUrl != null) {
                    ConnectionRow(label = "TAILSCALE IP", value = tailscaleUrl, onCopy = { copyText(context, tailscaleUrl) })
                }
                if (state.tunnelUrl != null) {
                    ConnectionRow(label = "PUBLIC TUNNEL", value = state.tunnelUrl!!, highlight = true, onCopy = { copyText(context, state.tunnelUrl!!) })
                }
                ConnectionRow(
                    label = "ACCESS TOKEN",
                    value = state.token,
                    onCopy = { copyText(context, state.token) },
                    trailingIcon = {
                        IconButton(onClick = { BridgeState.regenerateToken(context) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Rotate Token", tint = TextMuted)
                        }
                    }
                )
                ConnectionRow(
                    label = "AI MCP ENDPOINT",
                    value = "$primaryUrl/mcp",
                    onCopy = { copyText(context, "$primaryUrl/mcp") }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { copyText(context, webAutoUrl) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgCanvas),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Full URL", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { showQrDialog = true },
                        border = BorderStroke(1.dp, BorderSubtle),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.QrCode2, contentDescription = "Show QR", tint = TextPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("QR", color = TextPrimary)
                    }
                }
            }
        }

        // Remote Tunnel Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Remote Internet Tunnel", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        text = state.tunnelStatus,
                        color = if (state.tunnelUrl != null) AccentEmerald else TextMuted,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = state.tunnelEnabled,
                    onCheckedChange = onToggleTunnel,
                    colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentEmerald)
                )
            }
        }

        // Permissions Checklist
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Device Permissions", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                PermissionRow(
                    title = "Accessibility Service (Full Control)",
                    subtitle = "Tap, swipe, type, UI tree, open apps & settings",
                    granted = state.accessibilityEnabled,
                    required = true,
                    onClick = onOpenAccessibility
                )
                PermissionRow(
                    title = "Screen Capture & Recording",
                    subtitle = if (state.screenCaptureActive) "Active (Live Stream + MP4 Record)" else "Granted when pressing START",
                    granted = state.screenCaptureActive,
                    required = false,
                    onClick = { if (!state.isRunning) onStartClicked() }
                )
                PermissionRow(
                    title = "Background Battery Exemption",
                    subtitle = "Keeps server alive when screen locks",
                    granted = state.batteryOptimizationIgnored,
                    required = false,
                    onClick = onOpenBatteryOpt
                )
                PermissionRow(
                    title = "All Files Storage Access",
                    subtitle = "Optional: Browse & transfer /sdcard files",
                    granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager(),
                    required = false,
                    onClick = onOpenAllFiles
                )
                PermissionRow(
                    title = "Notifications Reader",
                    subtitle = "Optional: Let browser/AI read notifications",
                    granted = state.notificationAccessEnabled,
                    required = false,
                    onClick = onOpenNotifications
                )
            }
        }

        // Live Audit Log
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = SurfaceCard),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Activity Log", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                if (state.logs.isEmpty()) {
                    Text("No commands yet. Press START and open the URL in your browser or connect your AI agent.", color = TextMuted, fontSize = 12.sp)
                } else {
                    state.logs.take(12).forEach { entry ->
                        Text(
                            text = "[${entry.timestamp}] ${entry.source}/${entry.action}: ${entry.detail}",
                            color = TextMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        val qrBmp = remember(webAutoUrl) { NetworkUtils.generateQrBitmap(webAutoUrl, 600) }
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Scan to Control", color = TextPrimary) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (qrBmp != null) {
                        Image(
                            bitmap = qrBmp.asImageBitmap(),
                            contentDescription = "Connection QR Code",
                            modifier = Modifier
                                .size(220.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text(webAutoUrl, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text("Close", color = AccentEmerald) }
            }
        )
    }

    if (showConfigDialog) {
        var portText by remember { mutableStateOf(state.port.toString()) }
        var tunnelTok by remember { mutableStateOf(state.customTunnelToken) }
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Server Settings", color = TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                        label = { Text("Cloudflare Tunnel Token (Optional)") },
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
                    showConfigDialog = false
                }) { Text("Save", color = AccentEmerald) }
            },
            dismissButton = {
                TextButton(onClick = { showConfigDialog = false }) { Text("Cancel", color = TextMuted) }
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
            .clip(RoundedCornerShape(10.dp))
            .background(BgCanvas)
            .border(1.dp, if (highlight) AccentEmerald else BorderSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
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
            .background(BgCanvas)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (granted) AccentEmerald else if (required) DangerRed else WarnAmber,
            modifier = Modifier.size(22.dp)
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
    cm.setPrimaryClip(ClipData.newPlainText("DroidBridge", text))
    Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
}
