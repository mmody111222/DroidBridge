package com.droidbridge.app.ai

import android.content.Context
import com.droidbridge.app.core.BridgeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AiProviderConfig(
    val geminiKey: String = "",
    val groqKey: String = "",
    val openRouterKey: String = "",
    val customBaseUrl: String = "",
    val customApiKey: String = "",
    val customModel: String = ""
)

data class ModelCallResult(
    val ok: Boolean,
    val text: String,
    val provider: String,
    val model: String,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val latencyMs: Long = 0L,
    val error: String? = null
)

/**
 * Zero-cost multi-provider AI router with automatic failover on 429/quota/5xx.
 * Stores optional free API keys strictly on-device in private SharedPreferences.
 * Includes a zero-key free Pollinations fallback so voice & agent work out of the box.
 */
class FreeModelRouter(private val context: Context) {

    companion object {
        private const val PREFS = "androdive_ai_keys"
        private const val K_GEMINI = "gemini_key"
        private const val K_GROQ = "groq_key"
        private const val K_OPENROUTER = "openrouter_key"
        private const val K_CUSTOM_URL = "custom_url"
        private const val K_CUSTOM_KEY = "custom_key"
        private const val K_CUSTOM_MODEL = "custom_model"
    }

    private fun prefs() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadConfig(): AiProviderConfig {
        val p = prefs()
        return AiProviderConfig(
            geminiKey = p.getString(K_GEMINI, "") ?: "",
            groqKey = p.getString(K_GROQ, "") ?: "",
            openRouterKey = p.getString(K_OPENROUTER, "") ?: "",
            customBaseUrl = p.getString(K_CUSTOM_URL, "") ?: "",
            customApiKey = p.getString(K_CUSTOM_KEY, "") ?: "",
            customModel = p.getString(K_CUSTOM_MODEL, "") ?: ""
        )
    }

    fun saveConfig(cfg: AiProviderConfig) {
        prefs().edit()
            .putString(K_GEMINI, cfg.geminiKey.trim())
            .putString(K_GROQ, cfg.groqKey.trim())
            .putString(K_OPENROUTER, cfg.openRouterKey.trim())
            .putString(K_CUSTOM_URL, cfg.customBaseUrl.trim().trimEnd('/'))
            .putString(K_CUSTOM_KEY, cfg.customApiKey.trim())
            .putString(K_CUSTOM_MODEL, cfg.customModel.trim())
            .apply()
    }

    fun getMaskedConfigJson(): JSONObject {
        val c = loadConfig()
        fun mask(s: String) = if (s.length <= 6) (if (s.isBlank()) "" else "****") else "${s.take(4)}...${s.takeLast(3)}"
        return JSONObject().apply {
            put("hasGeminiKey", c.geminiKey.isNotBlank())
            put("geminiKeyMasked", mask(c.geminiKey))
            put("hasGroqKey", c.groqKey.isNotBlank())
            put("groqKeyMasked", mask(c.groqKey))
            put("hasOpenRouterKey", c.openRouterKey.isNotBlank())
            put("openRouterKeyMasked", mask(c.openRouterKey))
            put("customBaseUrl", c.customBaseUrl)
            put("customModel", c.customModel)
            put("hasCustomKey", c.customApiKey.isNotBlank())
            put("zeroKeyFallback", "Pollinations Free (Active)")
        }
    }

    suspend fun chatJson(
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        imageBase64Jpeg: String? = null,
        preferStrong: Boolean = false
    ): ModelCallResult = withContext(Dispatchers.IO) {
        val cfg = loadConfig()
        val errors = mutableListOf<String>()

        // 1. Google Gemini Free Tier (best Arabic + Vision + generous free quota)
        if (cfg.geminiKey.isNotBlank()) {
            val model = if (preferStrong || imageBase64Jpeg != null) "gemini-2.5-flash" else "gemini-2.5-flash-lite"
            val r = callGemini(cfg.geminiKey, model, systemPrompt, messages, imageBase64Jpeg)
            if (r.ok) return@withContext r
            errors.add("Gemini($model): ${r.error}")
            BridgeState.log("AI", "FAILOVER", "Gemini failed -> trying next free provider")
        }

        // 2. Groq Free Tier (ultra-fast Llama 3.3 / Llama 4 Scout Vision)
        if (cfg.groqKey.isNotBlank()) {
            val model = if (imageBase64Jpeg != null) "meta-llama/llama-4-scout-17b-16e-instruct" else "llama-3.3-70b-versatile"
            val r = callOpenAiCompatible(
                provider = "Groq",
                endpoint = "https://api.groq.com/openai/v1/chat/completions",
                apiKey = cfg.groqKey,
                model = model,
                systemPrompt = systemPrompt,
                messages = messages,
                imageBase64Jpeg = imageBase64Jpeg
            )
            if (r.ok) return@withContext r
            errors.add("Groq($model): ${r.error}")
            BridgeState.log("AI", "FAILOVER", "Groq failed -> trying next free provider")
        }

        // 3. OpenRouter Free Models
        if (cfg.openRouterKey.isNotBlank()) {
            val model = if (imageBase64Jpeg != null) "google/gemma-3-27b-it:free" else "meta-llama/llama-3.3-70b-instruct:free"
            val r = callOpenAiCompatible(
                provider = "OpenRouter",
                endpoint = "https://openrouter.ai/api/v1/chat/completions",
                apiKey = cfg.openRouterKey,
                model = model,
                systemPrompt = systemPrompt,
                messages = messages,
                imageBase64Jpeg = imageBase64Jpeg
            )
            if (r.ok) return@withContext r
            errors.add("OpenRouter($model): ${r.error}")
        }

        // 4. Custom OpenAI-compatible (Ollama / local / user choice)
        if (cfg.customBaseUrl.isNotBlank() && cfg.customModel.isNotBlank()) {
            val url = if (cfg.customBaseUrl.endsWith("/chat/completions")) cfg.customBaseUrl else "${cfg.customBaseUrl}/chat/completions"
            val r = callOpenAiCompatible(
                provider = "Custom",
                endpoint = url,
                apiKey = cfg.customApiKey,
                model = cfg.customModel,
                systemPrompt = systemPrompt,
                messages = messages,
                imageBase64Jpeg = imageBase64Jpeg
            )
            if (r.ok) return@withContext r
            errors.add("Custom: ${r.error}")
        }

        // 5. Built-in Zero-Key Free Fallback (Pollinations OpenAI endpoint — no key required!)
        val freeModel = if (preferStrong) "openai-large" else "openai"
        val poly = callOpenAiCompatible(
            provider = "Pollinations-Free",
            endpoint = "https://text.pollinations.ai/openai",
            apiKey = "",
            model = freeModel,
            systemPrompt = systemPrompt,
            messages = messages,
            imageBase64Jpeg = imageBase64Jpeg
        )
        if (poly.ok) return@withContext poly
        errors.add("Pollinations: ${poly.error}")

        ModelCallResult(
            ok = false,
            text = "",
            provider = "None",
            model = "None",
            error = errors.joinToString(" | ")
        )
    }

    private fun callGemini(
        apiKey: String,
        model: String,
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        imageBase64Jpeg: String?
    ): ModelCallResult {
        val started = System.currentTimeMillis()
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            val contents = JSONArray()
            messages.forEachIndexed { idx, (role, content) ->
                val geminiRole = if (role == "assistant") "model" else "user"
                val parts = JSONArray().put(JSONObject().put("text", content))
                if (idx == messages.lastIndex && !imageBase64Jpeg.isNullOrBlank()) {
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", "image/jpeg")
                                .put("data", imageBase64Jpeg)
                        )
                    )
                }
                contents.put(JSONObject().put("role", geminiRole).put("parts", parts))
            }

            val payload = JSONObject().apply {
                put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                put("contents", contents)
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.3)
                    put("responseMimeType", "application/json")
                })
            }

            val (code, body) = httpPostJson(url, payload.toString(), emptyMap())
            if (code !in 200..299) {
                return ModelCallResult(false, "", "Gemini", model, latencyMs = System.currentTimeMillis() - started, error = "HTTP $code: ${body.take(180)}")
            }
            val json = JSONObject(body)
            val text = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text", "") ?: ""
            val usage = json.optJSONObject("usageMetadata")
            ModelCallResult(
                ok = text.isNotBlank(),
                text = text,
                provider = "Gemini",
                model = model,
                promptTokens = usage?.optInt("promptTokenCount", 0) ?: 0,
                completionTokens = usage?.optInt("candidatesTokenCount", 0) ?: 0,
                latencyMs = System.currentTimeMillis() - started,
                error = if (text.isBlank()) "Empty response" else null
            )
        } catch (e: Exception) {
            ModelCallResult(false, "", "Gemini", model, latencyMs = System.currentTimeMillis() - started, error = e.message)
        }
    }

    private fun callOpenAiCompatible(
        provider: String,
        endpoint: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        imageBase64Jpeg: String?
    ): ModelCallResult {
        val started = System.currentTimeMillis()
        return try {
            val url = URL(endpoint)
            val msgArr = JSONArray()
            msgArr.put(JSONObject().put("role", "system").put("content", systemPrompt))

            messages.forEachIndexed { idx, (role, content) ->
                if (idx == messages.lastIndex && !imageBase64Jpeg.isNullOrBlank()) {
                    val parts = JSONArray()
                        .put(JSONObject().put("type", "text").put("text", content))
                        .put(
                            JSONObject()
                                .put("type", "image_url")
                                .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"))
                        )
                    msgArr.put(JSONObject().put("role", role).put("content", parts))
                } else {
                    msgArr.put(JSONObject().put("role", role).put("content", content))
                }
            }

            val payload = JSONObject().apply {
                put("model", model)
                put("messages", msgArr)
                put("temperature", 0.3)
            }

            val headers = mutableMapOf<String, String>()
            if (apiKey.isNotBlank()) headers["Authorization"] = "Bearer $apiKey"
            if (provider == "OpenRouter") {
                headers["HTTP-Referer"] = "https://droidbridge-df8.pages.dev"
                headers["X-Title"] = "AndroDive"
            }

            val (code, body) = httpPostJson(url, payload.toString(), headers)
            if (code !in 200..299) {
                return ModelCallResult(false, "", provider, model, latencyMs = System.currentTimeMillis() - started, error = "HTTP $code: ${body.take(180)}")
            }
            val json = JSONObject(body)
            val text = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "") ?: ""
            val usage = json.optJSONObject("usage")
            ModelCallResult(
                ok = text.isNotBlank(),
                text = text,
                provider = provider,
                model = model,
                promptTokens = usage?.optInt("prompt_tokens", 0) ?: 0,
                completionTokens = usage?.optInt("completion_tokens", 0) ?: 0,
                latencyMs = System.currentTimeMillis() - started,
                error = if (text.isBlank()) "Empty response" else null
            )
        } catch (e: Exception) {
            ModelCallResult(false, "", provider, model, latencyMs = System.currentTimeMillis() - started, error = e.message)
        }
    }

    private fun httpPostJson(url: URL, body: String, extraHeaders: Map<String, String>): Pair<Int, String> {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AndroDive/2.1")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()
        return Pair(code, text)
    }
}
