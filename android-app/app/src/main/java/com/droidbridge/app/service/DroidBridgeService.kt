package com.droidbridge.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.droidbridge.app.MainActivity
import com.droidbridge.app.ai.AgentOrchestrator
import com.droidbridge.app.ai.FreeModelRouter
import com.droidbridge.app.core.BridgeState
import com.droidbridge.app.core.ScreenCaptureManager
import com.droidbridge.app.core.SystemController
import com.droidbridge.app.core.TunnelManager
import com.droidbridge.app.server.DroidHttpServer
import com.droidbridge.app.voice.VoiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class DroidBridgeService : Service() {

    companion object {
        const val ACTION_START = "com.droidbridge.app.START"
        const val ACTION_STOP = "com.droidbridge.app.STOP"
        const val ACTION_TOGGLE_TUNNEL = "com.droidbridge.app.TOGGLE_TUNNEL"
        const val ACTION_VOICE_LISTEN = "com.droidbridge.app.VOICE_LISTEN"
        const val ACTION_AGENT_STOP = "com.droidbridge.app.AGENT_STOP"
        const val ACTION_REFRESH_OVERLAYS = "com.droidbridge.app.REFRESH_OVERLAYS"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_ENABLE_TUNNEL = "enable_tunnel"

        private const val CHANNEL_ID = "androdive_server_channel"
        private const val NOTIFICATION_ID = 4401

        @Volatile
        var instance: DroidBridgeService? = null
            private set
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var systemController: SystemController
    private lateinit var screenCapture: ScreenCaptureManager
    private lateinit var modelRouter: FreeModelRouter
    lateinit var voiceManager: VoiceManager
        private set
    lateinit var agentOrchestrator: AgentOrchestrator
        private set
    private lateinit var httpServer: DroidHttpServer
    private lateinit var tunnelManager: TunnelManager
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        BridgeState.init(this)
        systemController = SystemController(this)
        screenCapture = ScreenCaptureManager(this)
        modelRouter = FreeModelRouter(this)
        voiceManager = VoiceManager(this) { spoken ->
            agentOrchestrator.submitUserMessage(serviceScope, spoken, speakReply = BridgeState.state.value.voiceAutoSpeak)
        }.also { it.init() }
        agentOrchestrator = AgentOrchestrator(
            context = this,
            systemController = systemController,
            screenCapture = screenCapture,
            modelRouter = modelRouter,
            onSpeak = { text -> voiceManager.speak(text) },
            onStopSpeaking = { voiceManager.stopSpeaking() }
        )
        httpServer = DroidHttpServer(
            context = this,
            systemController = systemController,
            screenCapture = screenCapture,
            agentOrchestrator = agentOrchestrator,
            voiceManager = voiceManager,
            agentScope = serviceScope
        )
        tunnelManager = TunnelManager(this)
        createNotificationChannel()

        serviceScope.launch {
            BridgeState.state.collectLatest { st ->
                DroidAccessibilityService.instance?.floatingMic?.updatePhase(st.agentPhase)
            }
        }
    }

    fun triggerMicListen() {
        voiceManager.startSingleTurnListen()
    }

    fun stopAgentAndVoice() {
        voiceManager.stopListening()
        agentOrchestrator.stopAll(announce = false)
    }

    fun submitTextToAgent(text: String, speakReply: Boolean = BridgeState.state.value.voiceAutoSpeak) {
        agentOrchestrator.submitUserMessage(serviceScope, text, speakReply = speakReply)
    }

    fun approvePendingPlan(approved: Boolean) {
        agentOrchestrator.approvePlan(serviceScope, approved, speakReply = BridgeState.state.value.voiceAutoSpeak)
    }

    fun refreshVoiceAndOverlays() {
        val st = BridgeState.state.value
        DroidAccessibilityService.instance?.floatingMic?.setVisible(st.floatingMicEnabled)
        voiceManager.setWakeLoopEnabled(st.wakeWordEnabled && st.isRunning)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopBridge()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_VOICE_LISTEN -> {
                triggerMicListen()
                return START_STICKY
            }
            ACTION_AGENT_STOP -> {
                stopAgentAndVoice()
                return START_STICKY
            }
            ACTION_REFRESH_OVERLAYS -> {
                refreshVoiceAndOverlays()
                return START_STICKY
            }
            ACTION_TOGGLE_TUNNEL -> {
                val enable = intent.getBooleanExtra(EXTRA_ENABLE_TUNNEL, false)
                BridgeState.setTunnelEnabled(this, enable)
                if (BridgeState.state.value.isRunning) {
                    if (enable) {
                        tunnelManager.start(serviceScope, BridgeState.state.value.port, BridgeState.state.value.customTunnelToken)
                    } else {
                        tunnelManager.stop()
                    }
                }
                return START_STICKY
            }
            ACTION_START, null -> {
                val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                startForegroundCompat(hasMediaProjection = (resultCode != 0 && resultData != null))
                startBridge(resultCode, resultData)
            }
        }
        return START_STICKY
    }

    private fun startForegroundCompat(hasMediaProjection: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = 0
            if (hasMediaProjection) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            if (types != 0) {
                startForeground(NOTIFICATION_ID, notification, types)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startBridge(resultCode: Int, resultData: Intent?) {
        try {
            acquireWakeLock()
            BridgeState.refreshIps()
            val st = BridgeState.state.value

            httpServer.start(st.port)
            BridgeState.serverStartedAtMs = System.currentTimeMillis()

            if (resultCode != 0 && resultData != null) {
                screenCapture.startProjection(resultCode, resultData)
            }

            BridgeState.update {
                it.copy(
                    isRunning = true,
                    lastError = null,
                    accessibilityEnabled = DroidAccessibilityService.isConnected()
                )
            }
            BridgeState.log("Server", "STARTED", "http://${st.lanIp}:${st.port}")

            if (st.tunnelEnabled) {
                tunnelManager.start(serviceScope, st.port, st.customTunnelToken)
            }
            refreshVoiceAndOverlays()
            updateNotification()
        } catch (e: Exception) {
            BridgeState.update { it.copy(isRunning = false, lastError = e.message ?: "Failed to start server") }
            BridgeState.log("Server", "ERROR", e.message ?: "Start failed")
        }
    }

    private fun stopBridge() {
        voiceManager.setWakeLoopEnabled(false)
        agentOrchestrator.stopAll(announce = false)
        tunnelManager.stop()
        httpServer.stop()
        screenCapture.stopAll()
        releaseWakeLock()
        BridgeState.serverStartedAtMs = 0L
        BridgeState.update {
            it.copy(
                isRunning = false,
                screenCaptureActive = false,
                isRecording = false,
                activeRecordingName = null,
                currentFps = 0,
                connectedClients = 0,
                tunnelUrl = null,
                tunnelStatus = "Stopped"
            )
        }
        BridgeState.log("Server", "STOPPED", "Bridge shut down")
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AndroDive::ServerLock").apply {
                setReferenceCounted(false)
                acquire(12 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AndroDive Control Server",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active remote & voice control server status"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val st = BridgeState.state.value
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DroidBridgeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentText = (st.tunnelUrl ?: "http://${st.lanIp}:${st.port}") + "  •  Token: ${st.token}"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("AndroDive Active")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "STOP", stopIntent)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    override fun onDestroy() {
        stopBridge()
        voiceManager.release()
        serviceScope.cancel()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
