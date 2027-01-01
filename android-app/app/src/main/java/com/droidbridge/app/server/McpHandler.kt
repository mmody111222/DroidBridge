package com.droidbridge.app.server

import android.util.Base64
import com.droidbridge.app.core.BridgeState
import com.droidbridge.app.core.ScreenCaptureManager
import com.droidbridge.app.core.SystemController
import com.droidbridge.app.service.DroidAccessibilityService
import com.droidbridge.app.service.DroidNotificationListener
import org.json.JSONArray
import org.json.JSONObject

class McpHandler(
    private val systemController: SystemController,
    private val screenCapture: ScreenCaptureManager
) {

    suspend fun handleJsonRpc(rawBody: String): JSONObject {
        val req = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.message}")
        }

        val id = req.opt("id") ?: JSONObject.NULL
        val method = req.optString("method", "")
        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> okResponse(
                id,
                JSONObject().apply {
                    put("protocolVersion", "2024-11-05")
                    put("capabilities", JSONObject().apply {
                        put("tools", JSONObject().apply { put("listChanged", false) })
                    })
                    put("serverInfo", JSONObject().apply {
                        put("name", "droidbridge-android")
                        put("version", "1.0.0")
                    })
                }
            )
            "notifications/initialized", "ping" -> okResponse(id, JSONObject())
            "tools/list" -> okResponse(id, JSONObject().apply { put("tools", buildToolList()) })
            "tools/call" -> handleToolCall(id, params)
            else -> errorResponse(id, -32601, "Method not found: $method")
        }
    }

    private suspend fun handleToolCall(id: Any, params: JSONObject): JSONObject {
        val name = params.optString("name", "")
        val args = params.optJSONObject("arguments") ?: JSONObject()
        BridgeState.log("MCP", name, args.toString().take(120))

        val acc = DroidAccessibilityService.instance
        return try {
            when (name) {
                "android_device_info" -> textToolResult(id, systemController.getDeviceInfo().toString(2))

                "android_screenshot" -> {
                    val quality = args.optInt("quality", 75)
                    val scale = args.optDouble("scale", 0.75).toFloat()
                    var bytes = screenCapture.getLatestJpegFrame()
                    if (bytes == null && acc != null) {
                        bytes = acc.takeAccessibilityScreenshot(quality, scale)
                    }
                    if (bytes == null) {
                        toolErrorResult(id, "No screenshot available. Enable Accessibility (Android 11+) or Screen Capture.")
                    } else {
                        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                        val content = JSONArray().apply {
                            put(JSONObject().apply {
                                put("type", "image")
                                put("data", b64)
                                put("mimeType", "image/jpeg")
                            })
                        }
                        okResponse(id, JSONObject().apply { put("content", content) })
                    }
                }

                "android_ui_tree" -> {
                    if (acc == null) return toolErrorResult(id, "Accessibility Service is not enabled.")
                    val flat = args.optBoolean("flat", true)
                    textToolResult(id, acc.dumpUiTree(flat).toString())
                }

                "android_tap" -> {
                    if (acc == null) return toolErrorResult(id, "Accessibility Service is not enabled.")
                    val (w, h) = systemController.getScreenMetrics()
                    val x = if (args.has("nx")) (args.getDouble("nx") * w).toFloat() else args.optDouble("x", 0.0).toFloat()
                    val y = if (args.has("ny")) (args.getDouble("ny") * h).toFloat() else args.optDouble("y", 0.0).toFloat()
                    val dur = args.optLong("durationMs", 60L)
                    val ok = acc.tap(x, y, dur)
                    textToolResult(id, JSONObject().put("ok", ok).put("x", x).put("y", y).toString())
                }

                "android_tap_element" -> {
                    if (acc == null) return toolErrorResult(id, "Accessibility Service is not enabled.")
                    val (ok, msg) = acc.tapElement(
                        args.optString("text").ifBlank { null },
                        args.optString("id").ifBlank { null },
                        args.optString("desc").ifBlank { null },
                        args.optInt("index", 0)
                    )
                    textToolResult(id, JSONObject().put("ok", ok).put("message", msg).toString())
                }

                "android_swipe" -> {
                    if (acc == null) return toolErrorResult(id, "Accessibility Service is not enabled.")
                    val x1 = args.optDouble("x1", 500.0).toFloat()
                    val y1 = args.optDouble("y1", 1500.0).toFloat()
                    val x2 = args.optDouble("x2", 500.0).toFloat()
                    val y2 = args.optDouble("y2", 500.0).toFloat()
                    val dur = args.optLong("durationMs", 300L)
                    val ok = acc.swipe(x1, y1, x2, y2, dur)
                    textToolResult(id, JSONObject().put("ok", ok).toString())
                }

                "android_type" -> {
                    if (acc == null) return toolErrorResult(id, "Accessibility Service is not enabled.")
                    val text = args.optString("text", "")
                    val clear = args.optBoolean("clear", false)
                    val submit = args.optBoolean("submit", false)
                    val ok = acc.inputText(text, clear, submit)
                    textToolResult(id, JSONObject().put("ok", ok).toString())
                }

                "android_key" -> {
                    val action = args.optString("action", "home")
                    val ok = when (action.lowercase()) {
                        "volume_up", "volume_down", "mute" -> systemController.adjustVolume(action)
                        else -> acc?.performKeyAction(action) ?: false
                    }
                    textToolResult(id, JSONObject().put("ok", ok).put("action", action).toString())
                }

                "android_list_apps" -> {
                    val includeSystem = args.optBoolean("includeSystem", false)
                    textToolResult(id, systemController.listLaunchableApps(includeSystem).toString())
                }

                "android_launch_app" -> {
                    val (ok, msg) = systemController.launchApp(
                        args.optString("packageName").ifBlank { null },
                        args.optString("name").ifBlank { null }
                    )
                    textToolResult(id, JSONObject().put("ok", ok).put("message", msg).toString())
                }

                "android_open_settings" -> {
                    val screen = args.optString("screen", "main")
                    val pkg = args.optString("packageName").ifBlank { null }
                    val (ok, msg) = systemController.openSettingsScreen(screen, pkg)
                    textToolResult(id, JSONObject().put("ok", ok).put("message", msg).toString())
                }

                "android_open_url" -> {
                    val url = args.optString("url", "")
                    val (ok, msg) = systemController.openIntent(null, url, null)
                    textToolResult(id, JSONObject().put("ok", ok).put("message", msg).toString())
                }

                "android_record_start" -> {
                    val (ok, msg) = screenCapture.startRecording()
                    textToolResult(id, JSONObject().put("ok", ok).put("file", msg).toString())
                }

                "android_record_stop" -> {
                    val (ok, msg) = screenCapture.stopRecording()
                    textToolResult(id, JSONObject().put("ok", ok).put("file", msg).toString())
                }

                "android_shell" -> {
                    val cmd = args.optString("command", "")
                    val timeout = args.optLong("timeoutMs", 15000L)
                    textToolResult(id, systemController.runShell(cmd, timeout).toString())
                }

                "android_files_list" -> {
                    val path = args.optString("path").ifBlank { null }
                    textToolResult(id, systemController.listFiles(path).toString())
                }

                "android_clipboard" -> {
                    val text = args.optString("setText", "")
                    if (args.has("setText")) {
                        val ok = systemController.setClipboard(text)
                        textToolResult(id, JSONObject().put("ok", ok).toString())
                    } else {
                        textToolResult(id, JSONObject().put("text", systemController.getClipboard()).toString())
                    }
                }

                "android_notifications" -> {
                    textToolResult(id, DroidNotificationListener.getActiveNotificationsJson().toString())
                }

                else -> toolErrorResult(id, "Unknown tool: $name")
            }
        } catch (e: Exception) {
            toolErrorResult(id, "Tool error: ${e.message}")
        }
    }

    private fun buildToolList(): JSONArray {
        val tools = JSONArray()
        fun add(name: String, desc: String, props: Map<String, Pair<String, String>> = emptyMap(), required: List<String> = emptyList()) {
            val schema = JSONObject().apply {
                put("type", "object")
                val p = JSONObject()
                for ((k, v) in props) {
                    p.put(k, JSONObject().put("type", v.first).put("description", v.second))
                }
                put("properties", p)
                if (required.isNotEmpty()) put("required", JSONArray(required))
            }
            tools.put(JSONObject().apply {
                put("name", name)
                put("description", desc)
                put("inputSchema", schema)
            })
        }

        add("android_device_info", "Get Android device info, screen size, battery, active app, IPs, and bridge status.")
        add("android_screenshot", "Capture current Android screen as a JPEG image.", mapOf(
            "quality" to ("integer" to "JPEG quality 25-95"),
            "scale" to ("number" to "Scale factor 0.25-1.0")
        ))
        add("android_ui_tree", "Inspect visible Android Accessibility UI elements with text, IDs, and bounds.", mapOf(
            "flat" to ("boolean" to "Return compact flat list (default true) or nested tree")
        ))
        add("android_tap", "Tap screen at pixel (x,y) or normalized (nx,ny in 0..1).", mapOf(
            "x" to ("number" to "X pixel coordinate"),
            "y" to ("number" to "Y pixel coordinate"),
            "nx" to ("number" to "Normalized X 0.0-1.0"),
            "ny" to ("number" to "Normalized Y 0.0-1.0"),
            "durationMs" to ("integer" to "Press duration ms (50=tap, 600=long press)")
        ))
        add("android_tap_element", "Find and tap a UI element by visible text, resource id, or content description.", mapOf(
            "text" to ("string" to "Visible text substring"),
            "id" to ("string" to "View resource id substring"),
            "desc" to ("string" to "Content description substring"),
            "index" to ("integer" to "Match index if multiple")
        ))
        add("android_swipe", "Swipe or scroll between two screen coordinates.", mapOf(
            "x1" to ("number" to "Start X"), "y1" to ("number" to "Start Y"),
            "x2" to ("number" to "End X"), "y2" to ("number" to "End Y"),
            "durationMs" to ("integer" to "Swipe duration in ms")
        ), listOf("x1", "y1", "x2", "y2"))
        add("android_type", "Type text (supports Arabic & Unicode) into the focused input field.", mapOf(
            "text" to ("string" to "Text to type"),
            "clear" to ("boolean" to "Clear existing text first"),
            "submit" to ("boolean" to "Press IME enter after typing")
        ), listOf("text"))
        add("android_key", "Trigger Android system action: back, home, recents, notifications, quick_settings, power, lock, screenshot, volume_up, volume_down, mute, enter, delete.", mapOf(
            "action" to ("string" to "Action name")
        ), listOf("action"))
        add("android_list_apps", "List installed launchable apps on the Android device.", mapOf(
            "includeSystem" to ("boolean" to "Include system apps")
        ))
        add("android_launch_app", "Launch an Android app by packageName or fuzzy app name.", mapOf(
            "packageName" to ("string" to "Package ID e.g. com.whatsapp"),
            "name" to ("string" to "App display name")
        ))
        add("android_open_settings", "Open an Android Settings screen (main, wifi, bluetooth, display, sound, battery, apps, accessibility, developer, location, security, storage, language, notifications, vpn, app_details).", mapOf(
            "screen" to ("string" to "Settings screen key"),
            "packageName" to ("string" to "Optional package name for app_details")
        ))
        add("android_open_url", "Open a URL or URI intent on the Android device.", mapOf(
            "url" to ("string" to "URL or URI to open")
        ), listOf("url"))
        add("android_record_start", "Start MP4 screen recording on the Android device.")
        add("android_record_stop", "Stop active MP4 screen recording and return filename.")
        add("android_shell", "Execute a shell command on the Android device.", mapOf(
            "command" to ("string" to "Shell command to run"),
            "timeoutMs" to ("integer" to "Timeout in ms (max 60000)")
        ), listOf("command"))
        add("android_files_list", "List files and directories on the Android device.", mapOf(
            "path" to ("string" to "Directory path (default /sdcard)")
        ))
        add("android_clipboard", "Read Android clipboard or set clipboard text if setText is provided.", mapOf(
            "setText" to ("string" to "Optional text to copy into clipboard")
        ))
        add("android_notifications", "Read active Android notifications.")
        return tools
    }

    private fun okResponse(id: Any, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun errorResponse(id: Any, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("error", JSONObject().put("code", code).put("message", message))
    }

    private fun textToolResult(id: Any, text: String): JSONObject {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        return okResponse(id, JSONObject().put("content", content))
    }

    private fun toolErrorResult(id: Any, message: String): JSONObject {
        val content = JSONArray().put(JSONObject().put("type", "text").put("text", message))
        return okResponse(id, JSONObject().put("isError", true).put("content", content))
    }
}
