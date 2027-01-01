package com.droidbridge.app.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AuditLogEntry(
    val timestamp: String,
    val source: String,
    val action: String,
    val detail: String
)

data class BridgeUiState(
    val isRunning: Boolean = false,
    val port: Int = 8765,
    val token: String = "",
    val lanIp: String = "0.0.0.0",
    val tailscaleIp: String? = null,
    val tunnelUrl: String? = null,
    val tunnelStatus: String = "Stopped",
    val tunnelEnabled: Boolean = false,
    val tunnelBinaryAvailable: Boolean = false,
    val customTunnelToken: String = "",
    val accessibilityEnabled: Boolean = false,
    val screenCaptureActive: Boolean = false,
    val isRecording: Boolean = false,
    val activeRecordingName: String? = null,
    val notificationAccessEnabled: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val connectedClients: Int = 0,
    val currentFps: Int = 0,
    val lastError: String? = null,
    val logs: List<AuditLogEntry> = emptyList()
)

object BridgeState {
    private const val PREFS_NAME = "droidbridge_prefs"
    private const val KEY_TOKEN = "auth_token"
    private const val KEY_PORT = "server_port"
    private const val KEY_TUNNEL_ENABLED = "tunnel_enabled"
    private const val KEY_CUSTOM_TUNNEL_TOKEN = "custom_tunnel_token"

    private val _state = MutableStateFlow(BridgeUiState())
    val state: StateFlow<BridgeUiState> = _state.asStateFlow()

    @Volatile
    var serverStartedAtMs: Long = 0L

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        val p = prefs(context)
        var savedToken = p.getString(KEY_TOKEN, null)
        if (savedToken.isNullOrBlank()) {
            savedToken = generateToken()
            p.edit().putString(KEY_TOKEN, savedToken).apply()
        }
        val savedPort = p.getInt(KEY_PORT, 8765)
        val tunnelOn = p.getBoolean(KEY_TUNNEL_ENABLED, false)
        val customTunnel = p.getString(KEY_CUSTOM_TUNNEL_TOKEN, "") ?: ""
        val ips = NetworkUtils.detectIps()
        val hasTunnelBin = TunnelManager.hasCloudflaredBinary(context)

        _state.update {
            it.copy(
                token = savedToken,
                port = savedPort,
                lanIp = ips.lanIp,
                tailscaleIp = ips.tailscaleIp,
                tunnelEnabled = tunnelOn,
                customTunnelToken = customTunnel,
                tunnelBinaryAvailable = hasTunnelBin
            )
        }
    }

    fun regenerateToken(context: Context): String {
        val next = generateToken()
        prefs(context).edit().putString(KEY_TOKEN, next).apply()
        _state.update { it.copy(token = next) }
        log("Local", "TOKEN_ROTATED", "Generated new access token")
        return next
    }

    fun setPort(context: Context, port: Int) {
        val clamped = port.coerceIn(1024, 65535)
        prefs(context).edit().putInt(KEY_PORT, clamped).apply()
        _state.update { it.copy(port = clamped) }
    }

    fun setTunnelEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TUNNEL_ENABLED, enabled).apply()
        _state.update { it.copy(tunnelEnabled = enabled) }
    }

    fun setCustomTunnelToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_CUSTOM_TUNNEL_TOKEN, token.trim()).apply()
        _state.update { it.copy(customTunnelToken = token.trim()) }
    }

    fun update(transform: (BridgeUiState) -> BridgeUiState) {
        _state.update(transform)
    }

    fun refreshIps() {
        val ips = NetworkUtils.detectIps()
        _state.update { it.copy(lanIp = ips.lanIp, tailscaleIp = ips.tailscaleIp) }
    }

    fun log(source: String, action: String, detail: String = "") {
        val entry = AuditLogEntry(
            timestamp = timeFormat.format(Date()),
            source = source,
            action = action,
            detail = detail.take(160)
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.logs).take(120)
            current.copy(logs = updated)
        }
    }

    private fun generateToken(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString {
            append("DB-")
            repeat(10) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }
}
