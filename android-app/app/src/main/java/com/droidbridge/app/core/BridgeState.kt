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
    val customTunnelUrl: String = "",
    val cursorEnabled: Boolean = true,
    val floatingMicEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = false,
    val wakeWordPhrase: String = "يا أندرو",
    val voiceAutoSpeak: Boolean = true,
    val agentPhase: String = "IDLE",
    val agentStatusText: String = "",
    val pendingPlan: List<String> = emptyList(),
    val lastUsageSummary: String = "",
    val isPausedByUser: Boolean = false,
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
    private const val PREFS_NAME = "androdive_prefs"
    private const val LEGACY_PREFS_NAME = "droidbridge_prefs"
    private const val KEY_TOKEN = "auth_token"
    private const val KEY_PORT = "server_port"
    private const val KEY_TUNNEL_ENABLED = "tunnel_enabled"
    private const val KEY_CUSTOM_TUNNEL_TOKEN = "custom_tunnel_token"
    private const val KEY_CUSTOM_TUNNEL_URL = "custom_tunnel_url"
    private const val KEY_CURSOR_ENABLED = "cursor_enabled"
    private const val KEY_FLOATING_MIC = "floating_mic_enabled"
    private const val KEY_WAKE_ENABLED = "wake_word_enabled"
    private const val KEY_WAKE_PHRASE = "wake_word_phrase"
    private const val KEY_VOICE_SPEAK = "voice_auto_speak"

    private val _state = MutableStateFlow(BridgeUiState())
    val state: StateFlow<BridgeUiState> = _state.asStateFlow()

    @Volatile
    var serverStartedAtMs: Long = 0L

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        val p = prefs(context)
        val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        var savedToken = p.getString(KEY_TOKEN, null) ?: legacy.getString(KEY_TOKEN, null)
        if (savedToken.isNullOrBlank()) {
            savedToken = generateToken()
        }
        p.edit().putString(KEY_TOKEN, savedToken).apply()

        val savedPort = p.getInt(KEY_PORT, legacy.getInt(KEY_PORT, 8765))
        val tunnelOn = p.getBoolean(KEY_TUNNEL_ENABLED, legacy.getBoolean(KEY_TUNNEL_ENABLED, false))
        val customTunnel = p.getString(KEY_CUSTOM_TUNNEL_TOKEN, null)
            ?: legacy.getString(KEY_CUSTOM_TUNNEL_TOKEN, "") ?: ""
        val customUrl = p.getString(KEY_CUSTOM_TUNNEL_URL, "") ?: ""
        val cursorOn = p.getBoolean(KEY_CURSOR_ENABLED, true)
        val floatingMicOn = p.getBoolean(KEY_FLOATING_MIC, false)
        val wakeOn = p.getBoolean(KEY_WAKE_ENABLED, false)
        val wakePhrase = p.getString(KEY_WAKE_PHRASE, "يا أندرو") ?: "يا أندرو"
        val voiceSpeak = p.getBoolean(KEY_VOICE_SPEAK, true)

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
                customTunnelUrl = customUrl,
                cursorEnabled = cursorOn,
                floatingMicEnabled = floatingMicOn,
                wakeWordEnabled = wakeOn,
                wakeWordPhrase = wakePhrase,
                voiceAutoSpeak = voiceSpeak,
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

    fun setCustomTunnelConfig(context: Context, token: String, publicUrl: String) {
        val cleanTok = token.trim()
        val cleanUrl = publicUrl.trim().trimEnd('/')
        prefs(context).edit()
            .putString(KEY_CUSTOM_TUNNEL_TOKEN, cleanTok)
            .putString(KEY_CUSTOM_TUNNEL_URL, cleanUrl)
            .apply()
        _state.update { it.copy(customTunnelToken = cleanTok, customTunnelUrl = cleanUrl) }
    }

    fun setFloatingMicEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FLOATING_MIC, enabled).apply()
        _state.update { it.copy(floatingMicEnabled = enabled) }
    }

    fun setVoiceAutoSpeak(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_VOICE_SPEAK, enabled).apply()
        _state.update { it.copy(voiceAutoSpeak = enabled) }
    }

    fun setCustomTunnelToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_CUSTOM_TUNNEL_TOKEN, token.trim()).apply()
        _state.update { it.copy(customTunnelToken = token.trim()) }
    }

    fun setCursorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_CURSOR_ENABLED, enabled).apply()
        _state.update { it.copy(cursorEnabled = enabled) }
    }

    fun setWakeWordSettings(context: Context, enabled: Boolean, phrase: String) {
        val clean = phrase.trim().ifBlank { "يا أندرو" }
        prefs(context).edit()
            .putBoolean(KEY_WAKE_ENABLED, enabled)
            .putString(KEY_WAKE_PHRASE, clean)
            .apply()
        _state.update { it.copy(wakeWordEnabled = enabled, wakeWordPhrase = clean) }
    }

    fun setPausedByUser(paused: Boolean, reason: String = "") {
        _state.update { it.copy(isPausedByUser = paused) }
        if (reason.isNotBlank()) {
            log("Control", if (paused) "PAUSED" else "RESUMED", reason)
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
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
            detail = detail.take(180)
        )
        _state.update { current ->
            val updated = (listOf(entry) + current.logs).take(150)
            current.copy(logs = updated)
        }
    }

    private fun generateToken(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString {
            append("AD-")
            repeat(10) {
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }
}
