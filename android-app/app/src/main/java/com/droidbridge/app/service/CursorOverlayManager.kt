package com.droidbridge.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.droidbridge.app.core.BridgeState

/**
 * Draws a sleek non-touchable animated mouse pointer + tap pulse directly over
 * all apps using TYPE_ACCESSIBILITY_OVERLAY (no extra SYSTEM_ALERT_WINDOW needed).
 * Automatically captured in MediaProjection live stream and auto-hides when idle.
 */
class CursorOverlayManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var overlayView: CursorOverlayView? = null
    private var attached = false
    private var lastX = 540f
    private var lastY = 960f

    private val hideRunnable = Runnable {
        overlayView?.let { v ->
            v.animate().alpha(0f).setDuration(260).withEndAction {
                v.visibility = View.INVISIBLE
            }.start()
        }
    }

    fun attach() {
        mainHandler.post {
            if (attached) return@post
            try {
                val view = CursorOverlayView(context).apply {
                    alpha = 0f
                    visibility = View.INVISIBLE
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                windowManager.addView(view, params)
                overlayView = view
                attached = true
            } catch (_: Exception) {
            }
        }
    }

    fun detach() {
        mainHandler.post {
            mainHandler.removeCallbacks(hideRunnable)
            if (attached && overlayView != null) {
                try {
                    windowManager.removeViewImmediate(overlayView)
                } catch (_: Exception) {
                }
            }
            overlayView = null
            attached = false
        }
    }

    fun animateTap(targetX: Float, targetY: Float, onReadyToInject: (() -> Unit)? = null) {
        if (!BridgeState.state.value.cursorEnabled) {
            onReadyToInject?.invoke()
            return
        }
        mainHandler.post {
            if (!attached) attach()
            val view = overlayView ?: run {
                onReadyToInject?.invoke()
                return@post
            }
            mainHandler.removeCallbacks(hideRunnable)
            view.animate().cancel()
            view.visibility = View.VISIBLE
            view.alpha = 1f

            val startX = lastX
            val startY = lastY
            val dist = kotlin.math.hypot((targetX - startX).toDouble(), (targetY - startY).toDouble())
            val moveDuration = if (dist < 40.0) 80L else 210L

            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = moveDuration
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    view.cursorX = startX + (targetX - startX) * f
                    view.cursorY = startY + (targetY - startY) * f
                    view.invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        lastX = targetX
                        lastY = targetY
                        view.triggerRipple(targetX, targetY)
                        onReadyToInject?.invoke()
                        mainHandler.postDelayed(hideRunnable, 1600L)
                    }
                })
                start()
            }
        }
    }

    fun animateSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        if (!BridgeState.state.value.cursorEnabled) return
        mainHandler.post {
            if (!attached) attach()
            val view = overlayView ?: return@post
            mainHandler.removeCallbacks(hideRunnable)
            view.animate().cancel()
            view.visibility = View.VISIBLE
            view.alpha = 1f
            view.setSwipeTrail(x1, y1, x2, y2)

            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs.coerceIn(140L, 1200L)
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    view.cursorX = x1 + (x2 - x1) * f
                    view.cursorY = y1 + (y2 - y1) * f
                    view.invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        lastX = x2
                        lastY = y2
                        view.clearSwipeTrail()
                        mainHandler.postDelayed(hideRunnable, 1400L)
                    }
                })
                start()
            }
        }
    }

    private class CursorOverlayView(context: Context) : View(context) {
        var cursorX: Float = 540f
        var cursorY: Float = 960f

        private var rippleX: Float = 0f
        private var rippleY: Float = 0f
        private var rippleProgress: Float = 1f

        private var swipeStartX: Float = -1f
        private var swipeStartY: Float = -1f
        private var swipeEndX: Float = -1f
        private var swipeEndY: Float = -1f

        private val density = context.resources.displayMetrics.density

        private val pointerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.FILL
            setShadowLayer(4f * density, 0f, 2f * density, Color.argb(140, 0, 0, 0))
        }

        private val pointerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * density
            strokeJoin = Paint.Join.ROUND
        }

        private val rippleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }

        private val rippleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#10B981")
            style = Paint.Style.FILL
        }

        private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(160, 16, 185, 129)
            style = Paint.Style.STROKE
            strokeWidth = 3.5f * density
            strokeCap = Paint.Cap.ROUND
        }

        // Laser dot paints: soft glow, mid ring, bright core
        private val pointerGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 16, 185, 129)
            style = Paint.Style.FILL
        }

        private val pointerMidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 16, 185, 129)
            style = Paint.Style.FILL
        }

        private val pointerCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        private val pointerPath = Path()

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        fun triggerRipple(x: Float, y: Float) {
            rippleX = x
            rippleY = y
            rippleProgress = 0f
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    rippleProgress = anim.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun setSwipeTrail(x1: Float, y1: Float, x2: Float, y2: Float) {
            swipeStartX = x1
            swipeStartY = y1
            swipeEndX = x2
            swipeEndY = y2
            invalidate()
        }

        fun clearSwipeTrail() {
            swipeStartX = -1f
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)

            // Draw swipe line trail if swiping
            if (swipeStartX >= 0f) {
                canvas.drawLine(swipeStartX, swipeStartY, cursorX, cursorY, trailPaint)
            }

            // Draw expanding tap pulse (light, laser-like)
            if (rippleProgress < 1f) {
                val radius = (3f + 14f * rippleProgress) * density
                val alpha = ((1f - rippleProgress) * 150).toInt().coerceIn(0, 255)
                rippleRingPaint.alpha = alpha
                rippleFillPaint.alpha = (alpha * 0.28f).toInt()
                canvas.drawCircle(rippleX, rippleY, radius, rippleFillPaint)
                canvas.drawCircle(rippleX, rippleY, radius, rippleRingPaint)
            }

            // Draw a light laser dot anchored at the exact touch point (cursorX, cursorY)
            canvas.drawCircle(cursorX, cursorY, 7f * density, pointerGlowPaint)
            canvas.drawCircle(cursorX, cursorY, 4f * density, pointerMidPaint)
            canvas.drawCircle(cursorX, cursorY, 2f * density, pointerCorePaint)
        }
    }
}
