package com.droidbridge.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.droidbridge.app.core.BridgeState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

class DroidAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: DroidAccessibilityService? = null
            private set

        @Volatile
        var currentPackageName: String = ""
            private set

        fun isConnected(): Boolean = instance != null
    }

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var cursorOverlay: CursorOverlayManager? = null
    var floatingMic: FloatingMicOverlay? = null
        private set

    @Volatile
    private var lastInjectedGestureMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        cursorOverlay = CursorOverlayManager(this).also { it.attach() }
        floatingMic = FloatingMicOverlay(
            context = this,
            onMicTap = { DroidBridgeService.instance?.triggerMicListen() },
            onStopTap = { DroidBridgeService.instance?.stopAgentAndVoice() }
        ).also {
            it.setVisible(BridgeState.state.value.floatingMicEnabled)
        }
        BridgeState.update { it.copy(accessibilityEnabled = true) }
        BridgeState.log("System", "ACCESSIBILITY_CONNECTED", "Full control + visual cursor active")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (!pkg.isNullOrBlank() && pkg != "com.android.systemui") {
            currentPackageName = pkg
        }
        // Detect user touch takeover while remote automation is active
        if (event.eventType == AccessibilityEvent.TYPE_TOUCH_INTERACTION_START) {
            val now = System.currentTimeMillis()
            val sinceInjected = now - lastInjectedGestureMs
            if (sinceInjected > 450L && BridgeState.state.value.connectedClients > 0 && !BridgeState.state.value.isPausedByUser) {
                BridgeState.setPausedByUser(true, "User touched screen — paused remote automation")
            }
        }
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        super.onDestroy()
        cursorOverlay?.detach()
        cursorOverlay = null
        floatingMic?.detach()
        floatingMic = null
        if (instance === this) {
            instance = null
        }
        BridgeState.update { it.copy(accessibilityEnabled = false) }
        screenshotExecutor.shutdownNow()
    }

    suspend fun tap(x: Float, y: Float, durationMs: Long = 50L): Boolean {
        val tx = x.coerceAtLeast(0f)
        val ty = y.coerceAtLeast(0f)
        val ready = CompletableDeferred<Unit>()
        val overlay = cursorOverlay
        if (overlay != null && BridgeState.state.value.cursorEnabled) {
            overlay.animateTap(tx, ty) { ready.complete(Unit) }
            withTimeoutOrNull(400L) { ready.await() }
        }
        lastInjectedGestureMs = System.currentTimeMillis()
        val path = Path().apply { moveTo(tx, ty) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(10L, 5000L))
        return dispatchGestureSuspending(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 300L): Boolean {
        val sx1 = x1.coerceAtLeast(0f)
        val sy1 = y1.coerceAtLeast(0f)
        val sx2 = x2.coerceAtLeast(0f)
        val sy2 = y2.coerceAtLeast(0f)
        val dur = durationMs.coerceIn(30L, 5000L)
        cursorOverlay?.animateSwipe(sx1, sy1, sx2, sy2, dur)
        lastInjectedGestureMs = System.currentTimeMillis()
        val path = Path().apply {
            moveTo(sx1, sy1)
            lineTo(sx2, sy2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, dur)
        return dispatchGestureSuspending(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun pinch(cx: Float, cy: Float, startRadius: Float, endRadius: Float, durationMs: Long = 350L): Boolean {
        val path1 = Path().apply {
            moveTo((cx - startRadius).coerceAtLeast(1f), cy)
            lineTo((cx - endRadius).coerceAtLeast(1f), cy)
        }
        val path2 = Path().apply {
            moveTo((cx + startRadius).coerceAtLeast(1f), cy)
            lineTo((cx + endRadius).coerceAtLeast(1f), cy)
        }
        val dur = durationMs.coerceIn(50L, 3000L)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path1, 0L, dur))
            .addStroke(GestureDescription.StrokeDescription(path2, 0L, dur))
            .build()
        return dispatchGestureSuspending(gesture)
    }

    private suspend fun dispatchGestureSuspending(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null
        )
        if (!dispatched) return false
        return withTimeoutOrNull(6000L) { deferred.await() } ?: false
    }

    fun performKeyAction(action: String): Boolean {
        return when (action.lowercase()) {
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents", "overview" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "power", "power_dialog" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            "lock", "lock_screen" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                } else false
            }
            "screenshot" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else false
            }
            "enter" -> {
                val focused = findFocusedEditableNode()
                if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val ok = focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    focused.recycle()
                    ok
                } else {
                    focused?.recycle()
                    false
                }
            }
            "delete", "backspace" -> {
                val focused = findFocusedEditableNode() ?: return false
                val currentText = focused.text?.toString() ?: ""
                val next = if (currentText.isNotEmpty()) currentText.dropLast(1) else ""
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next)
                }
                val ok = focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                focused.recycle()
                ok
            }
            else -> false
        }
    }

    fun inputText(text: String, clear: Boolean = false, submit: Boolean = false): Boolean {
        val target = findFocusedEditableNode() ?: findFirstEditableNode()
        if (target != null) {
            try {
                val existing = if (clear) "" else (target.text?.toString() ?: "")
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) target.hintText?.toString() else null
                val base = if (!clear && hint != null && existing == hint) "" else existing
                val newValue = base + text

                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newValue)
                }
                var ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (!ok) {
                    // Fallback: clipboard + paste
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("DroidBridge", text))
                    ok = target.performAction(AccessibilityNodeInfo.ACTION_PASTE)
                }
                if (ok && submit && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    target.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                }
                return ok
            } finally {
                target.recycle()
            }
        }
        return false
    }

    private fun findFocusedEditableNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) {
            root.recycle()
            return focused
        }
        focused?.recycle()
        root.recycle()
        return null
    }

    private fun findFirstEditableNode(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isEditable && node.isVisibleToUser) {
                queue.forEach { it.recycle() }
                return node
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
            node.recycle()
        }
        return null
    }

    fun dumpUiTree(flat: Boolean = false): JSONObject {
        val root = rootInActiveWindow
        val result = JSONObject()
        result.put("packageName", root?.packageName?.toString() ?: currentPackageName)
        if (root == null) {
            result.put("error", "No active window root available")
            result.put("elements", JSONArray())
            return result
        }
        try {
            if (flat) {
                val list = JSONArray()
                collectFlatElements(root, list, 0)
                result.put("count", list.length())
                result.put("elements", list)
            } else {
                result.put("tree", serializeNode(root, 0))
            }
        } finally {
            root.recycle()
        }
        return result
    }

    private fun serializeNode(node: AccessibilityNodeInfo, depth: Int): JSONObject {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val obj = JSONObject()
        obj.put("class", node.className?.toString()?.substringAfterLast('.') ?: "")
        node.text?.toString()?.takeIf { it.isNotBlank() }?.let { obj.put("text", it) }
        node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { obj.put("desc", it) }
        node.viewIdResourceName?.takeIf { it.isNotBlank() }?.let { obj.put("id", it) }
        obj.put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
        obj.put("center", JSONArray(listOf(rect.centerX(), rect.centerY())))
        if (node.isClickable) obj.put("clickable", true)
        if (node.isEditable) obj.put("editable", true)
        if (node.isScrollable) obj.put("scrollable", true)
        if (node.isChecked) obj.put("checked", true)
        if (node.isFocused) obj.put("focused", true)
        if (!node.isEnabled) obj.put("enabled", false)

        if (depth < 20 && node.childCount > 0) {
            val children = JSONArray()
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                try {
                    if (child.isVisibleToUser) {
                        children.put(serializeNode(child, depth + 1))
                    }
                } finally {
                    child.recycle()
                }
            }
            if (children.length() > 0) obj.put("children", children)
        }
        return obj
    }

    private fun collectFlatElements(node: AccessibilityNodeInfo, out: JSONArray, depth: Int) {
        if (depth > 25) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val id = node.viewIdResourceName?.trim().orEmpty()
        val meaningful = (text.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable || node.isScrollable)
        if (meaningful && node.isVisibleToUser && rect.width() > 2 && rect.height() > 2) {
            val obj = JSONObject()
            obj.put("index", out.length())
            if (text.isNotEmpty()) obj.put("text", text)
            if (desc.isNotEmpty()) obj.put("desc", desc)
            if (id.isNotEmpty()) obj.put("id", id)
            obj.put("class", node.className?.toString()?.substringAfterLast('.') ?: "")
            obj.put("bounds", JSONArray(listOf(rect.left, rect.top, rect.right, rect.bottom)))
            obj.put("center", JSONArray(listOf(rect.centerX(), rect.centerY())))
            if (node.isClickable) obj.put("clickable", true)
            if (node.isEditable) obj.put("editable", true)
            if (node.isScrollable) obj.put("scrollable", true)
            out.put(obj)
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                collectFlatElements(child, out, depth + 1)
            } finally {
                child.recycle()
            }
        }
    }

    suspend fun tapElement(text: String?, id: String?, desc: String?, index: Int = 0): Pair<Boolean, String> {
        val root = rootInActiveWindow ?: return Pair(false, "No active window")
        val matches = mutableListOf<Pair<Rect, AccessibilityNodeInfo>>()
        try {
            findMatchingNodes(root, text, id, desc, matches)
            if (matches.isEmpty()) {
                return Pair(false, "Element not found")
            }
            val chosen = matches.getOrNull(index.coerceIn(0, matches.lastIndex)) ?: matches.first()
            val rect = chosen.first
            val node = chosen.second
            var clicked = false
            if (node.isClickable) {
                clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            if (!clicked) {
                clicked = tap(rect.centerX().toFloat(), rect.centerY().toFloat(), 60L)
            }
            return Pair(clicked, "Tapped at (${rect.centerX()}, ${rect.centerY()})")
        } finally {
            matches.forEach { it.second.recycle() }
            root.recycle()
        }
    }

    private fun findMatchingNodes(
        node: AccessibilityNodeInfo,
        text: String?,
        id: String?,
        desc: String?,
        out: MutableList<Pair<Rect, AccessibilityNodeInfo>>
    ) {
        if (!node.isVisibleToUser) return
        val nText = node.text?.toString().orEmpty()
        val nDesc = node.contentDescription?.toString().orEmpty()
        val nId = node.viewIdResourceName.orEmpty()

        val textOk = text.isNullOrBlank() || nText.contains(text, ignoreCase = true) || nDesc.contains(text, ignoreCase = true)
        val idOk = id.isNullOrBlank() || nId.contains(id, ignoreCase = true)
        val descOk = desc.isNullOrBlank() || nDesc.contains(desc, ignoreCase = true)

        if (textOk && idOk && descOk && (!text.isNullOrBlank() || !id.isNullOrBlank() || !desc.isNullOrBlank())) {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 0 && r.height() > 0) {
                out.add(Pair(r, AccessibilityNodeInfo.obtain(node)))
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                findMatchingNodes(child, text, id, desc, out)
            } finally {
                child.recycle()
            }
        }
    }

    suspend fun takeAccessibilityScreenshot(quality: Int = 80, scale: Float = 1.0f): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val deferred = CompletableDeferred<ByteArray?>()
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            screenshotExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hwBitmap = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        screenshot.hardwareBuffer.close()
                        if (hwBitmap == null) {
                            deferred.complete(null)
                            return
                        }
                        val swBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                        hwBitmap.recycle()
                        val finalBmp = if (scale < 0.99f && scale > 0.1f) {
                            val w = (swBitmap.width * scale).toInt().coerceAtLeast(100)
                            val h = (swBitmap.height * scale).toInt().coerceAtLeast(100)
                            val scaled = Bitmap.createScaledBitmap(swBitmap, w, h, true)
                            swBitmap.recycle()
                            scaled
                        } else swBitmap

                        val baos = ByteArrayOutputStream()
                        finalBmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(20, 100), baos)
                        finalBmp.recycle()
                        deferred.complete(baos.toByteArray())
                    } catch (_: Exception) {
                        deferred.complete(null)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    deferred.complete(null)
                }
            }
        )
        return withTimeoutOrNull(4000L) { deferred.await() }
    }
}
