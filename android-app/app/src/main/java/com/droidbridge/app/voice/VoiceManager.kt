package com.droidbridge.app.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.droidbridge.app.core.BridgeState
import java.util.Locale

/**
 * Free on-device Egyptian Arabic (ar-EG) Speech-to-Text + Arabic Text-to-Speech engine,
 * with optional user-customizable wake phrase ("يا ....") and instant barge-in stop.
 */
class VoiceManager(
    private val context: Context,
    private val onTranscriptReady: (String) -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var recognizer: SpeechRecognizer? = null
    @Volatile private var listeningMode: Mode = Mode.IDLE
    @Volatile private var wakeLoopActive = false

    private enum class Mode { IDLE, SINGLE_TURN, WAKE_LISTEN }

    fun init() {
        mainHandler.post {
            if (tts == null) {
                tts = TextToSpeech(context) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        val egypt = Locale("ar", "EG")
                        val res = tts?.setLanguage(egypt)
                        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                            tts?.setLanguage(Locale("ar"))
                        }
                        tts?.setSpeechRate(1.04f)
                        ttsReady = true
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        if (text.isBlank()) return
        mainHandler.post {
            if (!ttsReady) init()
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "androdive_${System.currentTimeMillis()}")
        }
    }

    fun stopSpeaking() {
        mainHandler.post {
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
        }
    }

    fun startSingleTurnListen() {
        mainHandler.post {
            stopSpeaking()
            stopRecognizerInternal()
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                BridgeState.log("Voice", "UNAVAILABLE", "Android SpeechRecognizer not available on device")
                return@post
            }
            listeningMode = Mode.SINGLE_TURN
            BridgeState.update { it.copy(agentPhase = "LISTENING", agentStatusText = "Listening (ar-EG)...") }
            launchRecognizer(partialWake = false)
        }
    }

    fun setWakeLoopEnabled(enabled: Boolean) {
        wakeLoopActive = enabled
        mainHandler.post {
            if (enabled) {
                if (listeningMode == Mode.IDLE) {
                    listeningMode = Mode.WAKE_LISTEN
                    launchRecognizer(partialWake = true)
                }
            } else if (listeningMode == Mode.WAKE_LISTEN) {
                stopRecognizerInternal()
                listeningMode = Mode.IDLE
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            stopRecognizerInternal()
            listeningMode = Mode.IDLE
            if (BridgeState.state.value.agentPhase == "LISTENING") {
                BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "") }
            }
        }
    }

    private fun launchRecognizer(partialWake: Boolean) {
        try {
            stopRecognizerInternal()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizer = sr

            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (text.isNotBlank() && listeningMode == Mode.SINGLE_TURN) {
                        BridgeState.update { it.copy(agentStatusText = text) }
                    }
                }

                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    val currentMode = listeningMode
                    listeningMode = Mode.IDLE

                    if (spoken.isNotBlank()) {
                        if (currentMode == Mode.SINGLE_TURN) {
                            BridgeState.log("Voice", "HEARD", spoken)
                            onTranscriptReady(spoken)
                        } else if (currentMode == Mode.WAKE_LISTEN) {
                            handleWakePhraseCheck(spoken)
                        }
                    } else if (currentMode == Mode.SINGLE_TURN) {
                        BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "") }
                    }

                    scheduleWakeRestartIfNeeded()
                }

                override fun onError(error: Int) {
                    val prev = listeningMode
                    listeningMode = Mode.IDLE
                    if (prev == Mode.SINGLE_TURN) {
                        BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "") }
                    }
                    scheduleWakeRestartIfNeeded(delayMs = 1200L)
                }
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (partialWake) {
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                }
            }
            sr.startListening(intent)
        } catch (e: Exception) {
            BridgeState.log("Voice", "ERROR", e.message ?: "SpeechRecognizer failed")
            listeningMode = Mode.IDLE
        }
    }

    private fun handleWakePhraseCheck(spoken: String) {
        val wakePhrase = BridgeState.state.value.wakeWordPhrase.trim()
        if (wakePhrase.isBlank()) return
        val normalizedSpoken = normalizeArabic(spoken)
        val normalizedWake = normalizeArabic(wakePhrase)
        val idx = normalizedSpoken.indexOf(normalizedWake)
        if (idx >= 0) {
            val remainder = spoken.substring((idx + wakePhrase.length).coerceAtMost(spoken.length)).trim()
            if (remainder.length >= 2) {
                BridgeState.log("Voice", "WAKE_CMD", remainder)
                onTranscriptReady(remainder)
            } else {
                speak("أيوة، سامعك.")
                mainHandler.postDelayed({ startSingleTurnListen() }, 900L)
            }
        }
    }

    private fun scheduleWakeRestartIfNeeded(delayMs: Long = 700L) {
        if (wakeLoopActive && BridgeState.state.value.wakeWordEnabled && listeningMode == Mode.IDLE) {
            mainHandler.postDelayed({
                if (wakeLoopActive && BridgeState.state.value.wakeWordEnabled && listeningMode == Mode.IDLE) {
                    listeningMode = Mode.WAKE_LISTEN
                    launchRecognizer(partialWake = true)
                }
            }, delayMs)
        }
    }

    private fun stopRecognizerInternal() {
        try {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun normalizeArabic(s: String): String = s.lowercase()
        .replace('أ', 'ا')
        .replace('إ', 'ا')
        .replace('آ', 'ا')
        .replace('ة', 'ه')
        .replace('ى', 'ي')
        .replace(Regex("\\s+"), " ")
        .trim()

    fun release() {
        wakeLoopActive = false
        mainHandler.post {
            stopRecognizerInternal()
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {
            }
            tts = null
            ttsReady = false
        }
    }
}
