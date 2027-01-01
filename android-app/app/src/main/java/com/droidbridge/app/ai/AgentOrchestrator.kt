package com.droidbridge.app.ai

import android.content.Context
import android.util.Base64
import com.droidbridge.app.core.BridgeState
import com.droidbridge.app.core.ScreenCaptureManager
import com.droidbridge.app.core.SystemController
import com.droidbridge.app.service.DroidAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

data class ChatTurn(
    val role: String,
    val text: String,
    val mode: String = "discuss",
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Conversational & Smart Execution Loop for AndroDive.
 * - Understands Egyptian Arabic naturally with multi-turn memory.
 * - Distinguishes Discuss/Opinion mode (sees screen, never touches) vs Act mode.
 * - Uses the exact same DroidAccessibilityService + SystemController + ScreenCaptureManager engine.
 * - Performs Screen Hash Diffing (skips redundant screenshots), semantic UI-tree targeting,
 *   plan approval for multi-step tasks, error recovery, and instant user-touch pause/resume.
 */
class AgentOrchestrator(
    private val context: Context,
    private val systemController: SystemController,
    private val screenCapture: ScreenCaptureManager,
    val modelRouter: FreeModelRouter,
    private val onSpeak: (String) -> Unit,
    private val onStopSpeaking: () -> Unit
) {

    private val history = CopyOnWriteArrayList<ChatTurn>()
    private var activeJob: Job? = null

    @Volatile private var pendingGoal: String? = null
    @Volatile private var pendingPlanSteps: List<String> = emptyList()
    @Volatile private var lastScreenHash: String = ""

    private var totalTokensThisTask = 0
    private var screenshotsSentThisTask = 0
    private var stepsTakenThisTask = 0
    private var lastProviderUsed = ""
    private var lastModelUsed = ""

    fun getStatusJson(): JSONObject {
        val st = BridgeState.state.value
        val histArr = JSONArray()
        for (h in history.takeLast(20)) {
            histArr.put(
                JSONObject()
                    .put("role", h.role)
                    .put("text", h.text)
                    .put("mode", h.mode)
                    .put("timestamp", h.timestamp)
            )
        }
        return JSONObject().apply {
            put("phase", st.agentPhase)
            put("statusText", st.agentStatusText)
            put("isPausedByUser", st.isPausedByUser)
            put("pendingPlan", JSONArray(pendingPlanSteps))
            put("usage", JSONObject().apply {
                put("provider", lastProviderUsed)
                put("model", lastModelUsed)
                put("steps", stepsTakenThisTask)
                put("screenshotsSent", screenshotsSentThisTask)
                put("tokens", totalTokensThisTask)
                put("summary", st.lastUsageSummary)
            })
            put("history", histArr)
        }
    }

    fun stopAll(announce: Boolean = false) {
        activeJob?.cancel()
        activeJob = null
        onStopSpeaking()
        pendingGoal = null
        pendingPlanSteps = emptyList()
        BridgeState.update {
            it.copy(
                agentPhase = "IDLE",
                agentStatusText = "Stopped",
                pendingPlan = emptyList(),
                isPausedByUser = false
            )
        }
        BridgeState.log("Agent", "STOPPED", "Execution halted by user")
        if (announce) onSpeak("تمام، وقفت.")
    }

    fun clearHistory() {
        history.clear()
        lastScreenHash = ""
    }

    fun submitUserMessage(
        scope: CoroutineScope,
        rawText: String,
        speakReply: Boolean = BridgeState.state.value.voiceAutoSpeak,
        autoApprove: Boolean = false
    ) {
        val text = rawText.trim()
        if (text.isBlank()) return

        // Instant zero-latency voice control commands
        val lower = text.lowercase()
        if (lower == "وقف" || lower == "توقف" || lower == "stop" || lower == "استنى" || lower == "بس") {
            stopAll(announce = speakReply)
            return
        }
        if (lower == "كمل" || lower == "استمر" || lower == "resume" || lower == "continue") {
            if (BridgeState.state.value.isPausedByUser) {
                BridgeState.setPausedByUser(false, "Resumed by voice/command")
                if (speakReply) onSpeak("تمام، بكمل.")
                return
            }
        }

        // Check if responding to a pending plan approval
        if (pendingGoal != null && BridgeState.state.value.agentPhase == "AWAITING_PLAN_APPROVAL") {
            if (isApprovalPhrase(lower)) {
                approvePlan(scope, true, speakReply)
                return
            } else if (isRejectionPhrase(lower)) {
                approvePlan(scope, false, speakReply)
                return
            }
            // Otherwise treat as plan modification!
            val combinedGoal = "${pendingGoal} (تعديل المستخدم: $text)"
            pendingGoal = null
            pendingPlanSteps = emptyList()
            startConversationOrExecution(scope, combinedGoal, speakReply, autoApprove = true)
            return
        }

        // Barge-in: interrupt previous speaking or running job if user gives a new direction
        onStopSpeaking()
        activeJob?.cancel()
        startConversationOrExecution(scope, text, speakReply, autoApprove)
    }

    fun approvePlan(scope: CoroutineScope, approved: Boolean, speakReply: Boolean = BridgeState.state.value.voiceAutoSpeak) {
        val goal = pendingGoal ?: return
        pendingGoal = null
        val plan = pendingPlanSteps
        pendingPlanSteps = emptyList()
        BridgeState.update { it.copy(pendingPlan = emptyList()) }

        if (!approved) {
            BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "Plan cancelled") }
            if (speakReply) onSpeak("تمام، لغيت الخطة.")
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            runExecutionLoop(goal, plan, speakReply)
        }
    }

    private fun startConversationOrExecution(
        scope: CoroutineScope,
        userText: String,
        speakReply: Boolean,
        autoApprove: Boolean
    ) {
        history.add(ChatTurn("user", userText))
        totalTokensThisTask = 0
        screenshotsSentThisTask = 0
        stepsTakenThisTask = 0
        BridgeState.setPausedByUser(false)
        BridgeState.update { it.copy(agentPhase = "THINKING", agentStatusText = "Thinking...") }
        BridgeState.log("Agent", "USER", userText)

        activeJob = scope.launch(Dispatchers.IO) {
            try {
                val (uiSummary, screenHash, imageB64) = observeScreen(forceVisual = looksVisualQuestion(userText))
                val prompt = buildInitialSystemPrompt()
                val msgs = buildContextMessages(
                    extraCurrentUser = "طلب المستخدم: $userText\n\nحالة الشاشة الحالية:\n$uiSummary"
                )
                val res = modelRouter.chatJson(
                    systemPrompt = prompt,
                    messages = msgs,
                    imageBase64Jpeg = imageB64,
                    preferStrong = (imageB64 != null || userText.length > 45)
                )
                recordUsage(res, imageB64 != null)

                if (!res.ok) {
                    val errReply = "معذرة، في مشكلة مؤقتة في الاتصال بنموذج الذكاء الاصطناعي. تقدر تضيف مفتاح Gemini أو Groq المجاني من الإعدادات."
                    history.add(ChatTurn("assistant", errReply, "error"))
                    BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "AI error: ${res.error?.take(80)}") }
                    if (speakReply) onSpeak(errReply)
                    return@launch
                }

                val parsed = extractJsonObject(res.text)
                val mode = parsed.optString("mode", "discuss").lowercase()
                val replyAr = parsed.optString("reply_ar", res.text.take(300)).ifBlank { "تمام." }
                val planArr = parsed.optJSONArray("plan_steps")
                val stepsList = mutableListOf<String>()
                if (planArr != null) {
                    for (i in 0 until planArr.length()) {
                        planArr.optString(i).takeIf { it.isNotBlank() }?.let { stepsList.add(it) }
                    }
                }

                if (mode == "discuss" || (mode != "act" && mode != "plan")) {
                    // Pure conversational/opinion mode — NEVER touches screen!
                    history.add(ChatTurn("assistant", replyAr, "discuss"))
                    BridgeState.update { it.copy(agentPhase = "SPEAKING", agentStatusText = replyAr.take(120)) }
                    if (speakReply) onSpeak(replyAr)
                    BridgeState.update { it.copy(agentPhase = "IDLE") }
                    return@launch
                }

                if (mode == "plan" && stepsList.size >= 3 && !autoApprove) {
                    pendingGoal = userText
                    pendingPlanSteps = stepsList
                    val planVoice = "$replyAr\nالخطة:\n" + stepsList.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") + "\nأبدأ أنفذ؟"
                    history.add(ChatTurn("assistant", planVoice, "plan"))
                    BridgeState.update {
                        it.copy(
                            agentPhase = "AWAITING_PLAN_APPROVAL",
                            agentStatusText = "Waiting for plan approval",
                            pendingPlan = stepsList
                        )
                    }
                    if (speakReply) onSpeak(planVoice)
                    return@launch
                }

                // Direct execution (or auto-approved)
                val firstAction = parsed.optJSONObject("action")
                if (firstAction != null && firstAction.optString("type").isNotBlank()) {
                    history.add(ChatTurn("assistant", replyAr, "act"))
                    if (speakReply && replyAr.isNotBlank()) onSpeak(replyAr)
                    runExecutionLoop(userText, stepsList, speakReply, initialAction = firstAction, initialHash = screenHash)
                } else {
                    runExecutionLoop(userText, stepsList, speakReply, initialHash = screenHash)
                }
            } catch (_: CancellationException) {
                BridgeState.update { it.copy(agentPhase = "IDLE") }
            } catch (e: Exception) {
                BridgeState.log("Agent", "ERROR", e.message ?: "Unknown")
                BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = "Error: ${e.message}") }
            }
        }
    }

    private suspend fun runExecutionLoop(
        goal: String,
        planSteps: List<String>,
        speakReply: Boolean,
        initialAction: JSONObject? = null,
        initialHash: String = ""
    ) {
        val maxSteps = 12
        var stuckCount = 0
        var prevHash = initialHash
        val stepLog = mutableListOf<String>()

        BridgeState.update { it.copy(agentPhase = "EXECUTING", agentStatusText = "Working on: ${goal.take(60)}") }

        var pendingAction = initialAction

        for (step in 1..maxSteps) {
            // Respect instant user-touch takeover pause
            while (BridgeState.state.value.isPausedByUser) {
                BridgeState.update { it.copy(agentPhase = "PAUSED", agentStatusText = "Paused — say 'كمل' or tap Resume") }
                delay(350L)
            }
            if (!kotlinx.coroutines.currentCoroutineContext().isActive) break

            val actionObj: JSONObject = if (pendingAction != null) {
                val a = pendingAction
                pendingAction = null
                a
            } else {
                val needVision = (stuckCount >= 1)
                val (uiSummary, curHash, imageB64) = observeScreen(
                    forceVisual = needVision,
                    skipImageIfSameHash = (curHashMatches(prevHash))
                )
                val screenChanged = (curHash != prevHash)
                if (!screenChanged && step > 1) {
                    stuckCount++
                } else {
                    stuckCount = 0
                }
                prevHash = curHash

                // Automatic Error Recovery if stuck twice in a row
                if (stuckCount == 2) {
                    BridgeState.log("Agent", "RECOVER", "Screen unchanged twice — pressing Back to retry")
                    DroidAccessibilityService.instance?.performKeyAction("back")
                    stepLog.add("Step $step: Auto-recovery pressed BACK because screen did not change.")
                    delay(850L)
                    continue
                }
                if (stuckCount >= 3) {
                    val askMsg = "وقفت عند الخطوة دي لأن الشاشة مش بتستجيب للضغط. تحب أعمل إيه؟"
                    history.add(ChatTurn("assistant", askMsg, "ask"))
                    BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = askMsg) }
                    if (speakReply) onSpeak(askMsg)
                    return
                }

                val planText = if (planSteps.isNotEmpty()) "الخطة الموافق عليها: ${planSteps.joinToString(" -> ")}\n" else ""
                val stepPrompt = """
الهدف: $goal
${planText}ما تم تنفيذه حتى الآن: ${if (stepLog.isEmpty()) "لا شيء بعد" else stepLog.joinToString(" | ")}
هل تغيرت الشاشة عن الخطوة السابقة؟ ${if (screenChanged) "نعم" else "لا (جرّب عنصر بديل أو اسحب الشاشة)"}

حالة الشاشة الحالية (UI Tree):
$uiSummary

اختر خطوة واحدة فقط تالية كـ JSON:
{"action":{"type":"tap_element|tap|swipe|type|key|launch_app|open_settings|wait|done|ask_user","text":"...","id":"...","desc":"...","x":0,"y":0,"x2":0,"y2":0,"appName":"...","packageName":"...","screen":"...","submit":true},"note_ar":"وصف مختصر"}
""".trimIndent()

                val res = modelRouter.chatJson(
                    systemPrompt = buildExecutionSystemPrompt(),
                    messages = listOf("user" to stepPrompt),
                    imageBase64Jpeg = imageB64,
                    preferStrong = (stuckCount > 0 || imageB64 != null)
                )
                recordUsage(res, imageB64 != null)
                if (!res.ok) {
                    val errMsg = "تعذر إكمال الخطوة بسبب خطأ من المزود المجاني."
                    BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = errMsg) }
                    if (speakReply) onSpeak(errMsg)
                    return
                }
                val parsed = extractJsonObject(res.text)
                parsed.optJSONObject("action") ?: parsed
            }

            val type = actionObj.optString("type", "").lowercase()
            stepsTakenThisTask++
            BridgeState.update { it.copy(agentStatusText = "Step $step/$maxSteps: $type") }

            when (type) {
                "done" -> {
                    val summary = actionObj.optString("text").ifBlank { "خلصت المهمة بنجاح." }
                    history.add(ChatTurn("assistant", summary, "done"))
                    BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = summary) }
                    if (speakReply) onSpeak(summary)
                    return
                }
                "ask_user" -> {
                    val q = actionObj.optString("text").ifBlank { "محتاج توضيح منك عشان أكمل." }
                    history.add(ChatTurn("assistant", q, "ask"))
                    BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = q) }
                    if (speakReply) onSpeak(q)
                    return
                }
                else -> {
                    val resultMsg = executeSingleAction(actionObj)
                    stepLog.add("Step $step ($type): $resultMsg")
                    BridgeState.log("Agent", "STEP_$step", "$type -> $resultMsg")
                    delay(950L)
                }
            }
        }

        val doneMsg = "نفذت الخطوات المتاحة، بص على الشاشة وقولي لو عاوزني أكمل حاجة تانية."
        history.add(ChatTurn("assistant", doneMsg, "done"))
        BridgeState.update { it.copy(agentPhase = "IDLE", agentStatusText = doneMsg) }
        if (speakReply) onSpeak(doneMsg)
    }

    private suspend fun executeSingleAction(action: JSONObject): String {
        val acc = DroidAccessibilityService.instance
        val type = action.optString("type", "").lowercase()
        return when (type) {
            "launch_app" -> {
                val (ok, msg) = systemController.launchApp(
                    action.optString("packageName").ifBlank { null },
                    action.optString("appName").ifBlank { action.optString("text").ifBlank { null } }
                )
                if (ok) msg else "Failed: $msg"
            }
            "open_settings" -> {
                val (_, msg) = systemController.openSettingsScreen(
                    action.optString("screen", "main"),
                    action.optString("packageName").ifBlank { null }
                )
                msg
            }
            "tap_element" -> {
                if (acc == null) return "Accessibility disabled"
                val (ok, msg) = acc.tapElement(
                    action.optString("text").ifBlank { null },
                    action.optString("id").ifBlank { null },
                    action.optString("desc").ifBlank { null },
                    action.optInt("index", 0)
                )
                if (ok) msg else "Not found ($msg)"
            }
            "tap" -> {
                if (acc == null) return "Accessibility disabled"
                val (w, h) = systemController.getScreenMetrics()
                val x = if (action.has("nx")) (action.getDouble("nx") * w).toFloat() else action.optDouble("x", w / 2.0).toFloat()
                val y = if (action.has("ny")) (action.getDouble("ny") * h).toFloat() else action.optDouble("y", h / 2.0).toFloat()
                val ok = acc.tap(x, y, action.optLong("durationMs", 60L))
                if (ok) "Tapped (${x.toInt()},${y.toInt()})" else "Tap failed"
            }
            "swipe" -> {
                if (acc == null) return "Accessibility disabled"
                val (w, h) = systemController.getScreenMetrics()
                val x1 = action.optDouble("x1", w * 0.5).toFloat()
                val y1 = action.optDouble("y1", h * 0.72).toFloat()
                val x2 = action.optDouble("x2", w * 0.5).toFloat()
                val y2 = action.optDouble("y2", h * 0.28).toFloat()
                val ok = acc.swipe(x1, y1, x2, y2, action.optLong("durationMs", 320L))
                if (ok) "Swiped" else "Swipe failed"
            }
            "type" -> {
                if (acc == null) return "Accessibility disabled"
                val ok = acc.inputText(
                    action.optString("text", ""),
                    action.optBoolean("clear", false),
                    action.optBoolean("submit", true)
                )
                if (ok) "Typed text" else "Type failed (no editable focus)"
            }
            "key" -> {
                val k = action.optString("action", action.optString("text", "back"))
                val ok = when (k.lowercase()) {
                    "volume_up", "volume_down", "mute" -> systemController.adjustVolume(k)
                    else -> acc?.performKeyAction(k) ?: false
                }
                if (ok) "Key $k" else "Key failed"
            }
            "wait" -> {
                delay(action.optLong("durationMs", 1200L).coerceIn(300L, 5000L))
                "Waited"
            }
            else -> "Unknown action $type"
        }
    }

    private suspend fun observeScreen(
        forceVisual: Boolean = false,
        skipImageIfSameHash: Boolean = false
    ): Triple<String, String, String?> {
        val acc = DroidAccessibilityService.instance
        val tree = acc?.dumpUiTree(flat = true) ?: JSONObject()
        val pkg = tree.optString("packageName", DroidAccessibilityService.currentPackageName)
        val elements = tree.optJSONArray("elements") ?: JSONArray()

        val sb = StringBuilder()
        sb.append("Active App: $pkg\n")
        val maxEl = minOf(elements.length(), 45)
        for (i in 0 until maxEl) {
            val e = elements.optJSONObject(i) ?: continue
            val t = e.optString("text")
            val d = e.optString("desc")
            val id = e.optString("id").substringAfterLast('/')
            val c = e.optJSONArray("center")
            val flags = buildList {
                if (e.optBoolean("clickable")) add("click")
                if (e.optBoolean("editable")) add("edit")
                if (e.optBoolean("scrollable")) add("scroll")
            }.joinToString(",")
            sb.append("[$i] ")
            if (t.isNotBlank()) sb.append("\"$t\" ")
            if (d.isNotBlank() && d != t) sb.append("($d) ")
            if (id.isNotBlank()) sb.append("#$id ")
            if (c != null) sb.append("@(${c.optInt(0)},${c.optInt(1)}) ")
            if (flags.isNotBlank()) sb.append("[$flags]")
            sb.append("\n")
        }
        val summary = sb.toString()
        val hash = sha256(summary)

        val needImage = (forceVisual || elements.length() < 4) && !(skipImageIfSameHash && hash == lastScreenHash)
        var b64: String? = null
        if (needImage) {
            var bytes = screenCapture.getLatestJpegFrame()
            if (bytes == null && acc != null) {
                bytes = acc.takeAccessibilityScreenshot(quality = 65, scale = 0.55f)
            }
            if (bytes != null) {
                b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
        }
        lastScreenHash = hash
        return Triple(summary, hash, b64)
    }

    private fun curHashMatches(prev: String): Boolean = prev.isNotBlank() && prev == lastScreenHash

    private fun recordUsage(res: ModelCallResult, sentImage: Boolean) {
        lastProviderUsed = res.provider
        lastModelUsed = res.model
        totalTokensThisTask += (res.promptTokens + res.completionTokens)
        if (sentImage) screenshotsSentThisTask++
        val summary = "${res.provider}/${res.model} • $stepsTakenThisTask steps • $screenshotsSentThisTask img • $totalTokensThisTask tok"
        BridgeState.update { it.copy(lastUsageSummary = summary) }
    }

    private fun buildContextMessages(extraCurrentUser: String): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        for (h in history.dropLast(1).takeLast(10)) {
            list.add(h.role to h.text)
        }
        list.add("user" to extraCurrentUser)
        return list
    }

    private fun buildInitialSystemPrompt(): String = """
أنت "أندرو دايف" (AndroDive)، مساعد صوتي ذكي ومتحكم بالهاتف تتكلم بالعربية المصرية الطبيعية الودودة والمختصرة.
تعمل بوضعين واضحين:
1) "discuss": لو المستخدم بيسأل سؤال أو يطلب رأيك أو يشرحلك شاشة (مثل: "شايف الخطوة دي نعمل فيها إيه؟"، "إيه اللي على الشاشة؟"، "اشرحلي") -> جاوبه برأيك بوضوح وبالمصري ولا تنفذ أي لمس أبداً!
2) "plan": لو المستخدم طلب مهمة طويلة متعددة الخطوات (3 خطوات أو أكثر مثل فتح تطبيق + بحث + إنشاء موعد في التقويم) -> اكتب له خطة مرقمة واضحة في plan_steps واسأله يوافق قبل التنفيذ.
3) "act": لو طلب فعل مباشر واضح وبسيط (مثل افتح إنستجرام، اضغط على كذا، ارجع) -> نفذ أول خطوة في action.

أرجع دائماً JSON صالح فقط بهذا الشكل بدون أي نص خارج الـ JSON:
{
  "mode": "discuss" | "plan" | "act",
  "reply_ar": "ردك بالعربي المصري",
  "plan_steps": ["خطوة 1", "خطوة 2"],
  "action": {
    "type": "launch_app" | "open_settings" | "tap_element" | "tap" | "swipe" | "type" | "key" | "wait" | "done" | "ask_user",
    "appName": "", "packageName": "", "text": "", "id": "", "desc": "", "x": 0, "y": 0, "submit": true
  }
}
""".trimIndent()

    private fun buildExecutionSystemPrompt(): String = """
أنت منفّذ ذكي على أندرويد (AndroDive).
القواعد:
- فضّل الضغط بالمعنى (tap_element بالنص أو الـ id أو desc من UI Tree) قبل الإحداثيات (tap).
- لفتح تطبيق مثل إنستجرام أو فيسبوك أو التقويم استخدم launch_app بـ appName مثل "Instagram" أو "Facebook" أو "Calendar".
- عند الكتابة في خانة بحث استخدم type مع submit:true.
- لما يكتمل الهدف تماماً ارجع action.type = "done" مع ملخص بالعربي المصري في text.
- ارجع JSON فقط بدون أي كلام خارج الـ JSON.
""".trimIndent()

    private fun looksVisualQuestion(text: String): Boolean {
        val keys = listOf("شايف", "شاشة", "صورة", "اللون", "مكتوب", "فوق", "تحت", "الخطوة دي", "screen", "look", "see")
        return keys.any { text.contains(it, ignoreCase = true) }
    }

    private fun isApprovalPhrase(lower: String): Boolean =
        listOf("آه", "اه", "أيوة", "ايوه", "نعم", "موافق", "ابدأ", "ابدا", "نفذ", "تمام", "يلا", "yes", "ok", "approve", "go")
            .any { lower == it || lower.startsWith("$it ") }

    private fun isRejectionPhrase(lower: String): Boolean =
        listOf("لا", "لأ", "إلغاء", "الغاء", "وقف", "بلاش", "no", "cancel", "stop")
            .any { lower == it || lower.startsWith("$it ") }

    private fun extractJsonObject(raw: String): JSONObject {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                return JSONObject(cleaned.substring(start, end + 1))
            } catch (_: Exception) {
            }
        }
        return JSONObject().put("mode", "discuss").put("reply_ar", cleaned)
    }

    private fun sha256(s: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }.take(16)
    }
}
