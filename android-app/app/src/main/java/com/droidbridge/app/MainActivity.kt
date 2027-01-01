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
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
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
import com.droidbridge.app.ai.AiProviderConfig
import com.droidbridge.app.ai.FreeModelRouter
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

    private val micPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            triggerVoiceListen()
        } else {
            Toast.makeText(this, "Microphone permission is needed for voice control", Toast.LENGTH_SHORT).show()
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
                        onMicClicked = { requestMicAndListen() },
                        onStopAgent = { stopAgent() },
                        onApprovePlan = { ok -> DroidBridgeService.instance?.approvePendingPlan(ok) },
                        onToggleTunnel = { enabled -> toggleTunnel(enabled) },
                        onRefreshVoiceSettings = { refreshVoiceSettings() },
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

    private fun requestMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (!BridgeState.state.value.isRunning) {
            startBridgeService(0, null)
        }
        triggerVoiceListen()
    }

    private fun triggerVoiceListen() {
        val intent = Intent(this, DroidBridgeService::class.java).apply {
            action = DroidBridgeService.ACTION_VOICE_LISTEN
        }
        startService(intent)
    }

    private fun stopAgent() {
        val intent = Intent(this, DroidBridgeService::class.java).apply {
            action = DroidBridgeService.ACTION_AGENT_STOP
        }
        startService(intent)
    }

    private fun refreshVoiceSettings() {
        if (BridgeState.state.value.isRunning) {
            val intent = Intent(this, DroidBridgeService::class.java).apply {
                action = DroidBridgeService.ACTION_REFRESH_OVERLAYS
            }
            startService(intent)
        } else {
            DroidAccessibilityService.instance?.floatingMic?.setVisible(BridgeState.state.value.floatingMicEnabled)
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
    onMicClicked: () -> Unit,
    onStopAgent: () -> Unit,
    onApprovePlan: (Boolean) -> Unit,
    onToggleTunnel: (Boolean) -> Unit,
    onRefreshVoiceSettings: () -> Unit,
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
    var showAiKeysDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showPermissionsDialog by remember { mutableStateOf(false) }

    val lanUrl = "http://${state.lanIp}:${state.port}"
    val tailscaleUrl = state.tailscaleIp?.let { "http://$it:${state.port}" }
    val fixedOrQuickTunnel = state.tunnelUrl ?: state.customTunnelUrl.takeIf { state.tunnelEnabled && it.startsWith("http") }
    val primaryUrl = fixedOrQuickTunnel ?: lanUrl
    val webAutoUrl = "$primaryUrl/?token=${state.token}"

    val isAgentBusy = state.agentPhase == "EXECUTING" || state.agentPhase == "THINKING" || state.agentPhase == "SPEAKING"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            text = { Text("Settings (Cursor, Voice, Tunnel)", color = TextPrimary) },
                            onClick = { menuExpanded = false; showSettingsDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Free AI Providers (Optional Keys)", color = TextPrimary) },
                            onClick = { menuExpanded = false; showAiKeysDialog = true }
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

        // User-Touch Pause Banner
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
                        Text("Touched screen — say 'كمل' or tap Resume.", color = TextPrimary, fontSize = 12.sp)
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

        // Plan Approval Card (for long multi-step voice tasks)
        if (state.agentPhase == "AWAITING_PLAN_APPROVAL" && state.pendingPlan.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                border = BorderStroke(1.dp, AccentEmerald),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Proposed Plan", color = AccentEmerald, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    state.pendingPlan.forEachIndexed { i, step ->
                        Text("${i + 1}. $step", color = TextPrimary, fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onApprovePlan(true) },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald, contentColor = BgCanvas),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Approve / ابدأ", fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = { onApprovePlan(false) },
                            border = BorderStroke(1.dp, DangerRed),
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("Cancel", color = DangerRed) }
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
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Start/Stop + Voice Mic Action Row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(116.dp)
                            .clip(CircleShape)
                            .border(
                                width = 2.dp,
                                color = (if (state.isRunning) DangerRed else AccentEmerald).copy(alpha = 0.35f),
                                shape = CircleShape
                            )
                            .padding(7.dp)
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
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = if (state.isRunning) "STOP" else "START",
                                color = BgCanvas,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                letterSpacing = 1.sp
                            )
                        }
                    }

                    // Voice Mic / Stop Assistant Button
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isAgentBusy -> DangerRed
                                    state.agentPhase == "LISTENING" -> WarnAmber
                                    else -> SurfaceInset
                                }
                            )
                            .border(
                                width = 1.5.dp,
                                color = if (isAgentBusy) DangerRed else AccentEmerald,
                                shape = CircleShape
                            )
                            .clickable {
                                if (isAgentBusy) onStopAgent() else onMicClicked()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (isAgentBusy) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isAgentBusy) "Stop Assistant" else "Voice Control",
                                tint = if (isAgentBusy || state.agentPhase == "LISTENING") BgCanvas else AccentEmerald,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = when {
                                    isAgentBusy -> "STOP"
                                    state.agentPhase == "LISTENING" -> "HEAR"
                                    else -> "VOICE"
                                },
                                color = if (isAgentBusy || state.agentPhase == "LISTENING") BgCanvas else TextPrimary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (state.agentStatusText.isNotBlank()) {
                    Text(
                        text = state.agentStatusText,
                        color = if (state.agentPhase == "LISTENING") WarnAmber else TextMuted,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (state.lastUsageSummary.isNotBlank()) {
                    Text(
                        text = state.lastUsageSummary,
                        color = TextMuted.copy(alpha = 0.8f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                if (state.lastError != null) {
                    Text(text = state.lastError ?: "", color = DangerRed, fontSize = 12.sp)
                }

                // Connection Rows
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (fixedOrQuickTunnel != null) {
                        ConnectionRow(
                            label = "PUBLIC TUNNEL",
                            value = fixedOrQuickTunnel,
                            highlight = true,
                            onCopy = { copyText(context, fixedOrQuickTunnel) }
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
                        color = if (fixedOrQuickTunnel != null) AccentEmerald else TextMuted,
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

        // Compact Permissions Strip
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
                            "Cursor: ${if (state.cursorEnabled) "ON" else "OFF"} • Wake: ${if (state.wakeWordEnabled) state.wakeWordPhrase else "OFF"}"
                        } else {
                            "Required for touch, cursor, UI tree & voice actions"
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

    // Settings Modal (Cursor, Optional Voice Wake Word, Floating Mic, Fixed Tunnel Domain)
    if (showSettingsDialog) {
        var portText by remember { mutableStateOf(state.port.toString()) }
        var tunnelTok by remember { mutableStateOf(state.customTunnelToken) }
        var tunnelPublicUrl by remember { mutableStateOf(state.customTunnelUrl) }
        var cursorOn by remember { mutableStateOf(state.cursorEnabled) }
        var floatingMicOn by remember { mutableStateOf(state.floatingMicEnabled) }
        var voiceSpeak by remember { mutableStateOf(state.voiceAutoSpeak) }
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
                    SettingsSwitchRow("Visual Mouse Cursor", "Animated pointer & pulse on touch", cursorOn) { cursorOn = it }
                    SettingsSwitchRow("Floating Mic / STOP Pill", "Tap from any screen to talk or stop", floatingMicOn) { floatingMicOn = it }
                    SettingsSwitchRow("Speak Arabic Replies (TTS)", "Read assistant answers aloud", voiceSpeak) { voiceSpeak = it }

                    HorizontalDivider(color = BorderSubtle)

                    SettingsSwitchRow("Wake Phrase (Optional)", "Hands-free trigger from any screen", wakeOn) { wakeOn = it }
                    if (wakeOn) {
                        OutlinedTextField(
                            value = wakePhrase,
                            onValueChange = { wakePhrase = it },
                            label = { Text("Custom Wake Phrase (يا ....)") },
                            singleLine = true,
                            colors = fieldColors()
                        )
                    }

                    HorizontalDivider(color = BorderSubtle)

                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Server Port (default 8765)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        colors = fieldColors()
                    )
                    OutlinedTextField(
                        value = tunnelTok,
                        onValueChange = { tunnelTok = it },
                        label = { Text("Cloudflare Named Tunnel Token (Fixed URL)") },
                        placeholder = { Text("Optional — leave blank for quick tunnel") },
                        singleLine = true,
                        colors = fieldColors()
                    )
                    OutlinedTextField(
                        value = tunnelPublicUrl,
                        onValueChange = { tunnelPublicUrl = it },
                        label = { Text("Fixed Tunnel URL (e.g. https://phone.domain.com)") },
                        placeholder = { Text("Optional hostname for Named Tunnel") },
                        singleLine = true,
                        colors = fieldColors()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    BridgeState.setPort(context, portText.toIntOrNull() ?: 8765)
                    BridgeState.setCustomTunnelConfig(context, tunnelTok, tunnelPublicUrl)
                    BridgeState.setCursorEnabled(context, cursorOn)
                    BridgeState.setFloatingMicEnabled(context, floatingMicOn)
                    BridgeState.setVoiceAutoSpeak(context, voiceSpeak)
                    BridgeState.setWakeWordSettings(context, wakeOn, wakePhrase)
                    onRefreshVoiceSettings()
                    showSettingsDialog = false
                }) { Text("Save", color = AccentEmerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) { Text("Cancel", color = TextMuted) }
            }
        )
    }

    // Free AI Providers Dialog (Local Keys Only — Zero Payment!)
    if (showAiKeysDialog) {
        val router = remember { FreeModelRouter(context) }
        val existing = remember { router.loadConfig() }
        var geminiKey by remember { mutableStateOf(existing.geminiKey) }
        var groqKey by remember { mutableStateOf(existing.groqKey) }
        var openRouterKey by remember { mutableStateOf(existing.openRouterKey) }
        var customUrl by remember { mutableStateOf(existing.customBaseUrl) }
        var customModel by remember { mutableStateOf(existing.customModel) }

        AlertDialog(
            onDismissRequest = { showAiKeysDialog = false },
            containerColor = SurfaceCard,
            title = { Text("Free AI Brain Providers", color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Works free out of the box (Pollinations zero-key fallback). Add optional free keys below — stored ONLY on your phone with auto-failover on quota limits.",
                        color = TextMuted,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(value = geminiKey, onValueChange = { geminiKey = it }, label = { Text("Google Gemini Free Key (Recommended)") }, singleLine = true, colors = fieldColors())
                    OutlinedTextField(value = groqKey, onValueChange = { groqKey = it }, label = { Text("Groq Free Key (Ultra-fast)") }, singleLine = true, colors = fieldColors())
                    OutlinedTextField(value = openRouterKey, onValueChange = { openRouterKey = it }, label = { Text("OpenRouter Free Key (:free models)") }, singleLine = true, colors = fieldColors())
                    OutlinedTextField(value = customUrl, onValueChange = { customUrl = it }, label = { Text("Custom OpenAI/Ollama Base URL") }, singleLine = true, colors = fieldColors())
                    OutlinedTextField(value = customModel, onValueChange = { customModel = it }, label = { Text("Custom Model Name") }, singleLine = true, colors = fieldColors())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    router.saveConfig(
                        AiProviderConfig(
                            geminiKey = geminiKey,
                            groqKey = groqKey,
                            openRouterKey = openRouterKey,
                            customBaseUrl = customUrl,
                            customApiKey = existing.customApiKey,
                            customModel = customModel
                        )
                    )
                    Toast.makeText(context, "Saved locally on device", Toast.LENGTH_SHORT).show()
                    showAiKeysDialog = false
                }) { Text("Save", color = AccentEmerald, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAiKeysDialog = false }) { Text("Cancel", color = TextMuted) }
            }
        )
    }

    // Activity Log Modal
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
                    PermissionRow("Accessibility Service", "Touch, cursor, UI tree, apps & settings", state.accessibilityEnabled, true, onOpenAccessibility)
                    PermissionRow("Screen Mirror & Record", if (state.screenCaptureActive) "Active" else "Granted on START", state.screenCaptureActive, false) {
                        showPermissionsDialog = false; if (!state.isRunning) onStartClicked()
                    }
                    PermissionRow("Battery Exemption", "Keep alive when screen locks", state.batteryOptimizationIgnored, false, onOpenBatteryOpt)
                    PermissionRow("All Files Access", "Optional: /sdcard file manager", Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager(), false, onOpenAllFiles)
                    PermissionRow("Notifications Reader", "Optional: Read active notifications", state.notificationAccessEnabled, false, onOpenNotifications)
                }
            },
            confirmButton = {
                TextButton(onClick = { showPermissionsDialog = false }) { Text("Done", color = AccentEmerald) }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = BgCanvas, checkedTrackColor = AccentEmerald)
        )
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = AccentEmerald,
    unfocusedBorderColor = BorderSubtle,
    focusedTextColor = TextPrimary,
    unfocusedTextColor = TextPrimary
)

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
