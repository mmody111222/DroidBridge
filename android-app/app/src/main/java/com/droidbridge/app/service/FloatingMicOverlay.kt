package com.droidbridge.app.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.droidbridge.app.core.BridgeState
import kotlin.math.abs

/**
 * Optional compact draggable floating Mic / Emergency STOP pill via TYPE_ACCESSIBILITY_OVERLAY.
 * Requires zero extra SYSTEM_ALERT_WINDOW permission.
 * Tap once to speak in Egyptian Arabic; tap while executing/speaking to immediately STOP.
 */
class FloatingMicOverlay(
    private val context: Context,
    private val onMicTap: () -> Unit,
    private val onStopTap: () -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var pillView: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false

    fun setVisible(visible: Boolean) {
        mainHandler.post {
            if (visible && !attached) attach()
            else if (!visible && attached) detach()
        }
    }

    fun updatePhase(phase: String) {
        mainHandler.post {
            val v = pillView ?: return@post
            val isActive = phase == "EXECUTING" || phase == "SPEAKING" || phase == "THINKING"
            val isListening = phase == "LISTENING"
            v.text = when {
                isActive -> "STOP"
                isListening -> "..."
                else -> "MIC"
            }
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    when {
                        isActive -> Color.parseColor("#EF4444")
                        isListening -> Color.parseColor("#F59E0B")
                        else -> Color.parseColor("#10B981")
                    }
                )
                setStroke((2 * context.resources.displayMetrics.density).toInt(), Color.WHITE)
            }
            v.background = bg
        }
    }

    private fun attach() {
        try {
            val d = context.resources.displayMetrics.density
            val sizePx = (54 * d).toInt()
            val tv = TextView(context).apply {
                text = "MIC"
                setTextColor(Color.parseColor("#090C10"))
                textSize = 11f
                gravity = Gravity.CENTER
                paint.isFakeBoldText = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#10B981"))
                    setStroke((2 * d).toInt(), Color.WHITE)
                }
            }

            val lp = WindowManager.LayoutParams(
                sizePx,
                sizePx,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (16 * d).toInt()
                y = (420 * d).toInt()
            }

            var startX = 0
            var startY = 0
            var downRawX = 0f
            var downRawY = 0f
            var moved = false

            tv.setOnTouchListener { _, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x
                        startY = lp.y
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (ev.rawX - downRawX).toInt()
                        val dy = (ev.rawY - downRawY).toInt()
                        if (abs(dx) > 10 || abs(dy) > 10) moved = true
                        lp.x = startX + dx
                        lp.y = startY + dy
                        try { wm.updateViewLayout(tv, lp) } catch (_: Exception) {}
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            val phase = BridgeState.state.value.agentPhase
                            if (phase == "EXECUTING" || phase == "SPEAKING" || phase == "THINKING") {
                                onStopTap()
                            } else {
                                onMicTap()
                            }
                        }
                        true
                    }
                    else -> false
                }
            }

            wm.addView(tv, lp)
            pillView = tv
            params = lp
            attached = true
        } catch (_: Exception) {
        }
    }

    fun detach() {
        mainHandler.post {
            if (attached && pillView != null) {
                try {
                    wm.removeViewImmediate(pillView)
                } catch (_: Exception) {
                }
            }
            pillView = null
            params = null
            attached = false
        }
    }
}
