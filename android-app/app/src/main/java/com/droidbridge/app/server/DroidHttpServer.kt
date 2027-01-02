package com.droidbridge.app.server

import android.content.Context
import com.droidbridge.app.ai.AgentOrchestrator
import com.droidbridge.app.ai.AiProviderConfig
import com.droidbridge.app.core.BridgeState
import com.droidbridge.app.core.ScreenCaptureManager
import com.droidbridge.app.core.SystemController
import com.droidbridge.app.service.DroidAccessibilityService
import com.droidbridge.app.service.DroidNotificationListener
import com.droidbridge.app.voice.VoiceManager
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.jvm.javaio.copyTo
import io.ktor.utils.io.writeFully
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

class DroidHttpServer(
    private val context: Context,
    private val systemController: SystemController,
    private val screenCapture: ScreenCaptureManager,
    private val agentOrchestrator: AgentOrchestrator,
    private val voiceManager: VoiceManager,
    private val agentScope: CoroutineScope
) {
    private var engine: ApplicationEngine? = null
    // Each WebSocket client owns a conflated Channel so Ktor send() is strictly serialized (fixes 0 fps!)
    private val wsChannels = ConcurrentHashMap<DefaultWebSocketServerSession, Channel<ByteArray>>()
    private val mcpHandler = McpHandler(systemController, screenCapture)
    private var broadcastScope: CoroutineScope? = null

    fun start(port: Int) {
        stop()
        broadcastScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        screenCapture.onFrameAvailable = { jpegBytes ->
            for (ch in wsChannels.values) {
                ch.trySend(jpegBytes)
            }
        }

        engine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            install(WebSockets) {
                pingPeriod = Duration.ofSeconds(15)
                timeout = Duration.ofSeconds(30)
                maxFrameSize = Long.MAX_VALUE
                masking = false
            }

            install(CORS) {
                anyHost()
                allowSameOrigin = true
                allowNonSimpleContentTypes = true
                allowCredentials = true
                allowMethod(HttpMethod.Options)
                allowMethod(HttpMethod.Get)
                allowMethod(HttpMethod.Post)
                allowMethod(HttpMethod.Put)
                allowMethod(HttpMethod.Patch)
                allowMethod(HttpMethod.Delete)
                allowHeaders { true }
                exposeHeader("Content-Disposition")
            }

            routing {
                // Health check (public)
                get("/api/health") {
                    call.addPnaHeader()
                    val json = JSONObject()
                        .put("ok", true)
                        .put("app", "AndroDive")
                        .put("version", "2.0.0")
                        .put("accessibility", DroidAccessibilityService.isConnected())
                        .put("screenCapture", BridgeState.state.value.screenCaptureActive)
                        .put("cursorEnabled", BridgeState.state.value.cursorEnabled)
                        .put("isPausedByUser", BridgeState.state.value.isPausedByUser)
                    call.respondJson(json)
                }

                post("/api/control/pause") {
                    if (!call.requireAuth()) return@post
                    BridgeState.setPausedByUser(true, "Paused via API")
                    call.respondJson(JSONObject().put("ok", true).put("paused", true))
                }

                post("/api/control/resume") {
                    if (!call.requireAuth()) return@post
                    BridgeState.setPausedByUser(false, "Resumed via API")
                    call.respondJson(JSONObject().put("ok", true).put("paused", false))
                }

                post("/api/cursor/config") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val enabled = body.optBoolean("enabled", true)
                    BridgeState.setCursorEnabled(this@DroidHttpServer.context, enabled)
                    call.respondJson(JSONObject().put("ok", true).put("cursorEnabled", enabled))
                }

                // Stage 2: Voice & Smart Agent Endpoints
                get("/api/agent/status") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(agentOrchestrator.getStatusJson())
                }

                post("/api/agent/chat") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val msg = body.optString("message", "").trim()
                    val speak = body.optBoolean("speakReply", BridgeState.state.value.voiceAutoSpeak)
                    val autoApprove = body.optBoolean("autoApprove", false)
                    if (msg.isBlank()) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Empty message"), HttpStatusCode.BadRequest)
                        return@post
                    }
                    agentOrchestrator.submitUserMessage(agentScope, msg, speakReply = speak, autoApprove = autoApprove)
                    call.respondJson(JSONObject().put("ok", true).put("accepted", msg))
                }

                post("/api/agent/approve") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val approved = body.optBoolean("approved", true)
                    agentOrchestrator.approvePlan(agentScope, approved)
                    call.respondJson(JSONObject().put("ok", true).put("approved", approved))
                }

                post("/api/agent/stop") {
                    if (!call.requireAuth()) return@post
                    voiceManager.stopListening()
                    agentOrchestrator.stopAll(announce = false)
                    call.respondJson(JSONObject().put("ok", true))
                }

                post("/api/agent/clear") {
                    if (!call.requireAuth()) return@post
                    agentOrchestrator.clearHistory()
                    call.respondJson(JSONObject().put("ok", true))
                }

                get("/api/agent/config") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(agentOrchestrator.modelRouter.getMaskedConfigJson())
                }

                post("/api/agent/config") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val cur = agentOrchestrator.modelRouter.loadConfig()
                    val next = AiProviderConfig(
                        geminiKey = if (body.has("geminiKey")) body.optString("geminiKey") else cur.geminiKey,
                        groqKey = if (body.has("groqKey")) body.optString("groqKey") else cur.groqKey,
                        openRouterKey = if (body.has("openRouterKey")) body.optString("openRouterKey") else cur.openRouterKey,
                        customBaseUrl = if (body.has("customBaseUrl")) body.optString("customBaseUrl") else cur.customBaseUrl,
                        customApiKey = if (body.has("customApiKey")) body.optString("customApiKey") else cur.customApiKey,
                        customModel = if (body.has("customModel")) body.optString("customModel") else cur.customModel
                    )
                    agentOrchestrator.modelRouter.saveConfig(next)
                    call.respondJson(JSONObject().put("ok", true).put("config", agentOrchestrator.modelRouter.getMaskedConfigJson()))
                }

                post("/api/voice/listen") {
                    if (!call.requireAuth()) return@post
                    voiceManager.startSingleTurnListen()
                    call.respondJson(JSONObject().put("ok", true))
                }

                post("/api/voice/speak") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    voiceManager.speak(body.optString("text", ""))
                    call.respondJson(JSONObject().put("ok", true))
                }

                // Embedded static Web Controller (works offline on LAN!)
                get("/") { serveWebAsset(call, "index.html") }
                get("/{file}") {
                    val file = call.parameters["file"] ?: "index.html"
                    if (file.startsWith("api") || file.startsWith("ws") || file == "mcp") {
                        call.respondText("Not Found", status = HttpStatusCode.NotFound)
                    } else {
                        serveWebAsset(call, file)
                    }
                }

                // Authenticated REST API
                get("/api/info") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(systemController.getDeviceInfo())
                }

                get("/api/screenshot") {
                    if (!call.requireAuth()) return@get
                    val quality = call.request.queryParameters["quality"]?.toIntOrNull() ?: 80
                    val scale = call.request.queryParameters["scale"]?.toFloatOrNull() ?: 0.8f
                    var bytes = screenCapture.getLatestJpegFrame()
                    if (bytes == null) {
                        bytes = DroidAccessibilityService.instance?.takeAccessibilityScreenshot(quality, scale)
                    }
                    if (bytes == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "No screen frame available"), HttpStatusCode.ServiceUnavailable)
                    } else {
                        call.addPnaHeader()
                        call.respondBytes(bytes, ContentType.Image.JPEG)
                    }
                }

                get("/api/stream.mjpeg") {
                    if (!call.requireAuth()) return@get
                    call.addPnaHeader()
                    val boundary = "droidbridgeframe"
                    call.respondBytesWriter(contentType = ContentType.parse("multipart/x-mixed-replace; boundary=$boundary")) {
                        var lastRef: ByteArray? = null
                        while (isActive) {
                            val frame = screenCapture.getLatestJpegFrame()
                            if (frame != null && frame !== lastRef) {
                                lastRef = frame
                                val header = "--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.size}\r\n\r\n"
                                writeFully(header.toByteArray())
                                writeFully(frame)
                                writeFully("\r\n".toByteArray())
                                flush()
                            }
                            delay(80)
                        }
                    }
                }

                post("/api/stream/config") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val scale = if (body.has("scale")) body.optDouble("scale").toFloat() else null
                    val quality = if (body.has("quality")) body.optInt("quality") else null
                    val fps = if (body.has("fps")) body.optInt("fps") else null
                    screenCapture.reconfigureStream(scale, quality, fps)
                    call.respondJson(
                        JSONObject()
                            .put("ok", true)
                            .put("scale", screenCapture.scaleFactor)
                            .put("quality", screenCapture.jpegQuality)
                            .put("fps", screenCapture.targetFps)
                    )
                }

                post("/api/touch/tap") {
                    if (!call.requireAuth()) return@post
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val body = call.readJsonBody()
                    val (w, h) = systemController.getScreenMetrics()
                    val x = if (body.has("nx")) (body.getDouble("nx") * w).toFloat() else body.optDouble("x", 0.0).toFloat()
                    val y = if (body.has("ny")) (body.getDouble("ny") * h).toFloat() else body.optDouble("y", 0.0).toFloat()
                    val dur = body.optLong("durationMs", 55L)
                    val ok = acc.tap(x, y, dur)
                    BridgeState.log("API", "TAP", "(${x.toInt()}, ${y.toInt()})")
                    call.respondJson(JSONObject().put("ok", ok))
                }

                post("/api/touch/swipe") {
                    if (!call.requireAuth()) return@post
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val body = call.readJsonBody()
                    val (w, h) = systemController.getScreenMetrics()
                    val x1 = if (body.has("nx1")) (body.getDouble("nx1") * w).toFloat() else body.optDouble("x1", 0.0).toFloat()
                    val y1 = if (body.has("ny1")) (body.getDouble("ny1") * h).toFloat() else body.optDouble("y1", 0.0).toFloat()
                    val x2 = if (body.has("nx2")) (body.getDouble("nx2") * w).toFloat() else body.optDouble("x2", 0.0).toFloat()
                    val y2 = if (body.has("ny2")) (body.getDouble("ny2") * h).toFloat() else body.optDouble("y2", 0.0).toFloat()
                    val dur = body.optLong("durationMs", 300L)
                    val ok = acc.swipe(x1, y1, x2, y2, dur)
                    BridgeState.log("API", "SWIPE", "(${x1.toInt()},${y1.toInt()})->(${x2.toInt()},${y2.toInt()})")
                    call.respondJson(JSONObject().put("ok", ok))
                }

                post("/api/touch/pinch") {
                    if (!call.requireAuth()) return@post
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val body = call.readJsonBody()
                    val (w, h) = systemController.getScreenMetrics()
                    val cx = body.optDouble("cx", w / 2.0).toFloat()
                    val cy = body.optDouble("cy", h / 2.0).toFloat()
                    val sr = body.optDouble("startRadius", 120.0).toFloat()
                    val er = body.optDouble("endRadius", 320.0).toFloat()
                    val dur = body.optLong("durationMs", 350L)
                    val ok = acc.pinch(cx, cy, sr, er, dur)
                    call.respondJson(JSONObject().put("ok", ok))
                }

                post("/api/key") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val action = body.optString("action", "home")
                    val ok = when (action.lowercase()) {
                        "volume_up", "volume_down", "mute" -> systemController.adjustVolume(action)
                        else -> DroidAccessibilityService.instance?.performKeyAction(action) ?: false
                    }
                    BridgeState.log("API", "KEY", action)
                    call.respondJson(JSONObject().put("ok", ok).put("action", action))
                }

                post("/api/text") {
                    if (!call.requireAuth()) return@post
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val body = call.readJsonBody()
                    val text = body.optString("text", "")
                    val clear = body.optBoolean("clear", false)
                    val submit = body.optBoolean("submit", false)
                    val ok = acc.inputText(text, clear, submit)
                    BridgeState.log("API", "TYPE", text.take(40))
                    call.respondJson(JSONObject().put("ok", ok))
                }

                get("/api/ui-tree") {
                    if (!call.requireAuth()) return@get
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@get
                    }
                    val flat = call.request.queryParameters["flat"] != "false"
                    call.respondJson(acc.dumpUiTree(flat))
                }

                post("/api/ui/tap-element") {
                    if (!call.requireAuth()) return@post
                    val acc = DroidAccessibilityService.instance
                    if (acc == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Accessibility Service disabled"), HttpStatusCode.ServiceUnavailable)
                        return@post
                    }
                    val body = call.readJsonBody()
                    val (ok, msg) = acc.tapElement(
                        body.optString("text").ifBlank { null },
                        body.optString("id").ifBlank { null },
                        body.optString("desc").ifBlank { null },
                        body.optInt("index", 0)
                    )
                    BridgeState.log("API", "TAP_ELEMENT", msg)
                    call.respondJson(JSONObject().put("ok", ok).put("message", msg))
                }

                get("/api/apps") {
                    if (!call.requireAuth()) return@get
                    val includeSys = call.request.queryParameters["system"] != "false"
                    val apps = systemController.listLaunchableApps(includeSys)
                    call.respondJson(JSONObject().put("ok", true).put("count", apps.length()).put("apps", apps))
                }

                post("/api/apps/launch") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val (ok, msg) = systemController.launchApp(
                        body.optString("packageName").ifBlank { null },
                        body.optString("name").ifBlank { null }
                    )
                    BridgeState.log("API", "LAUNCH_APP", msg)
                    call.respondJson(JSONObject().put("ok", ok).put("message", msg))
                }

                post("/api/settings/open") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val screen = body.optString("screen", "main")
                    val pkg = body.optString("packageName").ifBlank { null }
                    val (ok, msg) = systemController.openSettingsScreen(screen, pkg)
                    BridgeState.log("API", "SETTINGS", screen)
                    call.respondJson(JSONObject().put("ok", ok).put("message", msg))
                }

                post("/api/intent") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val (ok, msg) = systemController.openIntent(
                        body.optString("action").ifBlank { null },
                        body.optString("uri").ifBlank { body.optString("url").ifBlank { null } },
                        body.optString("packageName").ifBlank { null }
                    )
                    BridgeState.log("API", "INTENT", body.optString("uri", body.optString("url", "")))
                    call.respondJson(JSONObject().put("ok", ok).put("message", msg))
                }

                post("/api/record/start") {
                    if (!call.requireAuth()) return@post
                    val (ok, msg) = screenCapture.startRecording()
                    call.respondJson(JSONObject().put("ok", ok).put("file", msg))
                }

                post("/api/record/stop") {
                    if (!call.requireAuth()) return@post
                    val (ok, msg) = screenCapture.stopRecording()
                    call.respondJson(JSONObject().put("ok", ok).put("file", msg))
                }

                get("/api/recordings") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(JSONObject().put("ok", true).put("recordings", screenCapture.listRecordings()))
                }

                get("/api/recordings/{name}") {
                    if (!call.requireAuth()) return@get
                    val name = call.parameters["name"] ?: ""
                    val file = screenCapture.getRecordingFile(name)
                    if (file == null) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Recording not found"), HttpStatusCode.NotFound)
                    } else {
                        call.addPnaHeader()
                        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"${file.name}\"")
                        call.respondFile(file)
                    }
                }

                delete("/api/recordings/{name}") {
                    if (!call.requireAuth()) return@delete
                    val name = call.parameters["name"] ?: ""
                    val ok = screenCapture.deleteRecording(name)
                    call.respondJson(JSONObject().put("ok", ok))
                }

                post("/api/shell") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val cmd = body.optString("command", "")
                    val timeout = body.optLong("timeoutMs", 15000L)
                    BridgeState.log("Shell", "EXEC", cmd.take(80))
                    val result = systemController.runShell(cmd, timeout)
                    call.respondJson(result)
                }

                get("/api/files") {
                    if (!call.requireAuth()) return@get
                    val path = call.request.queryParameters["path"]
                    call.respondJson(systemController.listFiles(path))
                }

                get("/api/files/download") {
                    if (!call.requireAuth()) return@get
                    val path = call.request.queryParameters["path"] ?: ""
                    val file = File(path)
                    if (!file.exists() || !file.isFile || !file.canRead()) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "File not accessible"), HttpStatusCode.NotFound)
                    } else {
                        call.addPnaHeader()
                        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=\"${file.name}\"")
                        call.respondFile(file)
                    }
                }

                post("/api/files/upload") {
                    if (!call.requireAuth()) return@post
                    val destPath = call.request.queryParameters["path"] ?: ""
                    if (destPath.isBlank()) {
                        call.respondJson(JSONObject().put("ok", false).put("error", "Missing path parameter"), HttpStatusCode.BadRequest)
                        return@post
                    }
                    try {
                        val target = File(destPath)
                        target.parentFile?.mkdirs()
                        val channel = call.receiveChannel()
                        FileOutputStream(target).use { out ->
                            channel.copyTo(out)
                        }
                        BridgeState.log("Files", "UPLOAD", target.absolutePath)
                        call.respondJson(JSONObject().put("ok", true).put("path", target.absolutePath).put("size", target.length()))
                    } catch (e: Exception) {
                        call.respondJson(JSONObject().put("ok", false).put("error", e.message), HttpStatusCode.InternalServerError)
                    }
                }

                delete("/api/files") {
                    if (!call.requireAuth()) return@delete
                    val path = call.request.queryParameters["path"] ?: ""
                    val target = File(path)
                    val ok = target.exists() && target.deleteRecursively()
                    BridgeState.log("Files", "DELETE", path)
                    call.respondJson(JSONObject().put("ok", ok))
                }

                get("/api/clipboard") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(JSONObject().put("ok", true).put("text", systemController.getClipboard()))
                }

                post("/api/clipboard") {
                    if (!call.requireAuth()) return@post
                    val body = call.readJsonBody()
                    val ok = systemController.setClipboard(body.optString("text", ""))
                    call.respondJson(JSONObject().put("ok", ok))
                }

                get("/api/notifications") {
                    if (!call.requireAuth()) return@get
                    call.respondJson(JSONObject().put("ok", true).put("notifications", DroidNotificationListener.getActiveNotificationsJson()))
                }

                get("/api/logs") {
                    if (!call.requireAuth()) return@get
                    val arr = JSONArray()
                    for (entry in BridgeState.state.value.logs) {
                        arr.put(
                            JSONObject()
                                .put("timestamp", entry.timestamp)
                                .put("source", entry.source)
                                .put("action", entry.action)
                                .put("detail", entry.detail)
                        )
                    }
                    call.respondJson(JSONObject().put("ok", true).put("logs", arr))
                }

                // Built-in MCP Streamable HTTP Endpoint (Muse / Instinct / Antigravity)
                post("/mcp") {
                    if (!call.requireAuth()) return@post
                    val raw = call.receiveText()
                    val resp = mcpHandler.handleJsonRpc(raw)
                    call.respondJson(resp)
                }

                // MCP over one persistent WebSocket: many JSON-RPC calls per connection,
                // no new HTTP round-trip per action.
                webSocket("/ws/mcp") {
                    val tokenParam = call.request.queryParameters["token"]
                        ?: call.request.header("X-DroidBridge-Token")
                        ?: call.request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()
                    if (tokenParam != BridgeState.state.value.token) {
                        send(Frame.Text(JSONObject().put("type", "error").put("message", "Unauthorized").toString()))
                        return@webSocket
                    }
                    BridgeState.log("MCP", "WS_CONNECTED", "Streamable MCP over WebSocket")
                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                val resp = try {
                                    mcpHandler.handleJsonRpc(frame.readText())
                                } catch (e: Exception) {
                                    JSONObject()
                                        .put("jsonrpc", "2.0")
                                        .put("id", JSONObject.NULL)
                                        .put("error", JSONObject().put("code", -32603).put("message", "Internal error: ${e.message}"))
                                }
                                send(Frame.Text(resp.toString()))
                            }
                        }
                    } finally {
                        BridgeState.log("MCP", "WS_CLOSED", "MCP WebSocket closed")
                    }
                }

                // Real-time WebSocket: Binary JPEG screen frames + Instant Touch/Key Control
                webSocket("/ws/screen") {
                    val tokenParam = call.request.queryParameters["token"]
                        ?: call.request.header("X-DroidBridge-Token")
                        ?: call.request.header(HttpHeaders.Authorization)?.removePrefix("Bearer ")?.trim()
                    if (tokenParam != BridgeState.state.value.token) {
                        send(Frame.Text(JSONObject().put("type", "error").put("message", "Unauthorized").toString()))
                        return@webSocket
                    }

                    val frameChannel = Channel<ByteArray>(Channel.CONFLATED)
                    wsChannels[this] = frameChannel
                    BridgeState.update { it.copy(connectedClients = wsChannels.size) }
                    BridgeState.log("WS", "CLIENT_CONNECTED", "Active clients: ${wsChannels.size}")

                    val senderJob = launch(Dispatchers.IO) {
                        try {
                            val (w, h) = systemController.getScreenMetrics()
                            send(
                                Frame.Text(
                                    JSONObject()
                                        .put("type", "hello")
                                        .put("app", "AndroDive")
                                        .put("screenWidth", w)
                                        .put("screenHeight", h)
                                        .put("accessibility", DroidAccessibilityService.isConnected())
                                        .put("screenCapture", BridgeState.state.value.screenCaptureActive)
                                        .put("isRecording", BridgeState.state.value.isRecording)
                                        .put("cursorEnabled", BridgeState.state.value.cursorEnabled)
                                        .put("isPausedByUser", BridgeState.state.value.isPausedByUser)
                                        .toString()
                                )
                            )
                            val initialFrame = screenCapture.getLatestJpegFrame()
                                ?: DroidAccessibilityService.instance?.takeAccessibilityScreenshot(65, 0.55f)
                            if (initialFrame != null) {
                                frameChannel.trySend(initialFrame)
                            }
                            for (jpeg in frameChannel) {
                                send(Frame.Binary(true, jpeg))
                            }
                        } catch (_: Exception) {
                        }
                    }

                    try {
                        for (frame in incoming) {
                            if (frame is Frame.Text) {
                                handleWsCommand(frame.readText())
                            }
                        }
                    } finally {
                        wsChannels.remove(this)
                        frameChannel.close()
                        senderJob.cancel()
                        BridgeState.update { it.copy(connectedClients = wsChannels.size) }
                    }
                }
            }
        }.start(wait = false)
    }

    private suspend fun handleWsCommand(raw: String) {
        val msg = try { JSONObject(raw) } catch (_: Exception) { return }
        val acc = DroidAccessibilityService.instance
        val (w, h) = systemController.getScreenMetrics()

        when (msg.optString("type")) {
            "tap" -> {
                val x = if (msg.has("nx")) (msg.getDouble("nx") * w).toFloat() else msg.optDouble("x", 0.0).toFloat()
                val y = if (msg.has("ny")) (msg.getDouble("ny") * h).toFloat() else msg.optDouble("y", 0.0).toFloat()
                val dur = msg.optLong("durationMs", 55L)
                acc?.tap(x, y, dur)
            }
            "swipe" -> {
                val x1 = if (msg.has("nx1")) (msg.getDouble("nx1") * w).toFloat() else msg.optDouble("x1", 0.0).toFloat()
                val y1 = if (msg.has("ny1")) (msg.getDouble("ny1") * h).toFloat() else msg.optDouble("y1", 0.0).toFloat()
                val x2 = if (msg.has("nx2")) (msg.getDouble("nx2") * w).toFloat() else msg.optDouble("x2", 0.0).toFloat()
                val y2 = if (msg.has("ny2")) (msg.getDouble("ny2") * h).toFloat() else msg.optDouble("y2", 0.0).toFloat()
                val dur = msg.optLong("durationMs", 280L)
                acc?.swipe(x1, y1, x2, y2, dur)
            }
            "key" -> {
                val action = msg.optString("action", "")
                when (action.lowercase()) {
                    "volume_up", "volume_down", "mute" -> systemController.adjustVolume(action)
                    else -> acc?.performKeyAction(action)
                }
            }
            "text" -> {
                acc?.inputText(
                    msg.optString("text", ""),
                    msg.optBoolean("clear", false),
                    msg.optBoolean("submit", false)
                )
            }
            "config" -> {
                screenCapture.reconfigureStream(
                    scale = if (msg.has("scale")) msg.optDouble("scale").toFloat() else null,
                    quality = if (msg.has("quality")) msg.optInt("quality") else null,
                    fps = if (msg.has("fps")) msg.optInt("fps") else null
                )
            }
        }
    }

    private suspend fun serveWebAsset(call: ApplicationCall, assetName: String) {
        val safe = assetName.replace("..", "").trimStart('/')
        val path = "web/$safe"
        try {
            val bytes = context.assets.open(path).use { it.readBytes() }
            val ct = when {
                safe.endsWith(".html") -> ContentType.Text.Html
                safe.endsWith(".css") -> ContentType.Text.CSS
                safe.endsWith(".js") -> ContentType.Application.JavaScript
                safe.endsWith(".svg") -> ContentType.Image.SVG
                safe.endsWith(".json") -> ContentType.Application.Json
                safe.endsWith(".png") -> ContentType.Image.PNG
                else -> ContentType.Application.OctetStream
            }
            call.addPnaHeader()
            call.respondBytes(bytes, ct)
        } catch (_: Exception) {
            call.respondText("Asset not found: $safe", status = HttpStatusCode.NotFound)
        }
    }

    private fun ApplicationCall.addPnaHeader() {
        response.header("Access-Control-Allow-Private-Network", "true")
    }

    private suspend fun ApplicationCall.requireAuth(): Boolean {
        addPnaHeader()
        val expected = BridgeState.state.value.token
        val authHeader = request.header(HttpHeaders.Authorization)
        val bearer = if (authHeader?.startsWith("Bearer ", ignoreCase = true) == true) {
            authHeader.substring(7).trim()
        } else null
        val custom = request.header("X-AndroDive-Token")?.trim()
            ?: request.header("X-DroidBridge-Token")?.trim()
        val query = request.queryParameters["token"]?.trim()

        val provided = bearer ?: custom ?: query
        if (provided != null && provided == expected) return true

        respondJson(JSONObject().put("ok", false).put("error", "Unauthorized: invalid or missing token"), HttpStatusCode.Unauthorized)
        return false
    }

    private suspend fun ApplicationCall.readJsonBody(): JSONObject {
        val raw = receiveText()
        return if (raw.isBlank()) JSONObject() else try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
    }

    private suspend fun ApplicationCall.respondJson(json: JSONObject, status: HttpStatusCode = HttpStatusCode.OK) {
        addPnaHeader()
        respondText(json.toString(), ContentType.Application.Json, status)
    }

    fun stop() {
        screenCapture.onFrameAvailable = null
        wsChannels.values.forEach { it.close() }
        wsChannels.clear()
        BridgeState.update { it.copy(connectedClients = 0) }
        try {
            engine?.stop(300, 1000)
        } catch (_: Exception) {
        }
        engine = null
        broadcastScope?.cancel()
        broadcastScope = null
    }
}
