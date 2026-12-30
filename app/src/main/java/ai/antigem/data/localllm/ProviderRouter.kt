package ai.antigem.data.localllm

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Multi-provider router with:
 * 1. Unlimited Local / Cloud-GPU / HuggingFace Spaces endpoints (Ollama, llama.cpp).
 * 2. Free/BYOK Cloud API failover pool (Groq, Gemini OpenAI-compat, OpenRouter :free, DeepSeek).
 * 3. Automatic 429/5xx cooldown & failover to the next healthy endpoint.
 * 4. Context compaction: shortens older messages in long conversations.
 */
object ProviderRouter {
    private const val PREFS_NAME = "antigem_pro_provider_router"
    private const val KEY_ENDPOINTS = "endpoints_json"
    private const val KEY_COMPACT_ENABLED = "context_compaction_enabled"

    enum class Kind(val label: String, val isUnlimited: Boolean) {
        LOCAL_OLLAMA("Local Ollama (Termux/LAN)", true),
        HF_SPACE_LLAMACPP("HuggingFace Space (llama.cpp)", true),
        CLOUD_GPU_REMOTE("Cloud GPU (Kaggle/Colab/VPS)", true),
        FREE_CLOUD_BYOK("Cloud API (BYOK / Free Tier)", false)
    }

    data class Endpoint(
        val id: String,
        val name: String,
        val kind: Kind,
        val baseUrl: String,
        val model: String,
        val apiKey: String = "",
        val enabled: Boolean = true,
        val cooldownUntilMs: Long = 0L
    )

    data class ChatMessage(val role: String, val content: String)

    data class RouterResult(
        val content: String,
        val usedEndpoint: Endpoint,
        val compactedMessages: Int
    )

    private val _endpoints = MutableStateFlow<List<Endpoint>>(emptyList())
    val endpoints: StateFlow<List<Endpoint>> = _endpoints.asStateFlow()

    private val _compactionEnabled = MutableStateFlow(true)
    val compactionEnabled: StateFlow<Boolean> = _compactionEnabled.asStateFlow()

    @Volatile
    private var initialized = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val p = prefs(context)
            _compactionEnabled.value = p.getBoolean(KEY_COMPACT_ENABLED, true)
            val raw = p.getString(KEY_ENDPOINTS, null)
            _endpoints.value = if (raw.isNullOrBlank()) defaultEndpoints() else parseEndpoints(raw)
            initialized = true
        }
    }

    fun setCompactionEnabled(context: Context, enabled: Boolean) {
        init(context)
        prefs(context).edit().putBoolean(KEY_COMPACT_ENABLED, enabled).apply()
        _compactionEnabled.value = enabled
    }

    fun saveEndpoints(context: Context, list: List<Endpoint>) {
        init(context)
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("name", e.name)
                put("kind", e.kind.name)
                put("baseUrl", e.baseUrl)
                put("model", e.model)
                put("apiKey", e.apiKey)
                put("enabled", e.enabled)
            })
        }
        prefs(context).edit().putString(KEY_ENDPOINTS, arr.toString()).apply()
        _endpoints.value = list
    }

    /**
     * Compacts older turns while keeping system prompts and the latest [keepRecent] messages intact.
     * Trims oversized tool/log outputs in older turns to drastically cut cloud token usage.
     */
    fun compactMessages(messages: List<ChatMessage>, keepRecent: Int = 6, maxOldChars: Int = 320): Pair<List<ChatMessage>, Int> {
        if (messages.size <= keepRecent + 1) return messages to 0
        val system = messages.filter { it.role == "system" }
        val nonSystem = messages.filter { it.role != "system" }
        if (nonSystem.size <= keepRecent) return messages to 0

        val splitAt = nonSystem.size - keepRecent
        val older = nonSystem.take(splitAt)
        val recent = nonSystem.takeLast(keepRecent)

        val summaryLines = older.map { msg ->
            val clean = msg.content.replace(Regex("\\s+"), " ").trim()
            val snippet = if (clean.length > maxOldChars) clean.take(maxOldChars) + "…" else clean
            "- [${msg.role}]: $snippet"
        }
        val compactedSummary = ChatMessage(
            role = "system",
            content = "Compacted earlier conversation (${older.size} turns):\n" + summaryLines.joinToString("\n")
        )
        return (system + compactedSummary + recent) to older.size
    }

    /**
     * Executes an OpenAI-compatible chat completion with automatic failover across all enabled,
     * non-cooled-down endpoints.
     */
    suspend fun chatWithFailover(
        context: Context,
        messages: List<ChatMessage>,
        temperature: Double = 0.2
    ): Result<RouterResult> = withContext(Dispatchers.IO) {
        init(context)
        val now = System.currentTimeMillis()
        val candidates = _endpoints.value.filter { it.enabled && it.cooldownUntilMs <= now }
            .ifEmpty { _endpoints.value.filter { it.enabled } }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No enabled endpoints in ProviderRouter."))
        }

        val (finalMessages, compactedCount) = if (_compactionEnabled.value) {
            compactMessages(messages)
        } else {
            messages to 0
        }

        var lastError: Throwable? = null
        for (ep in candidates) {
            val res = callOpenAiCompatible(ep, finalMessages, temperature)
            if (res.isSuccess) {
                return@withContext Result.success(
                    RouterResult(
                        content = res.getOrThrow(),
                        usedEndpoint = ep,
                        compactedMessages = compactedCount
                    )
                )
            }
            lastError = res.exceptionOrNull()
            // Put failing endpoint into 60s cooldown and try next
            val updated = _endpoints.value.map {
                if (it.id == ep.id) it.copy(cooldownUntilMs = System.currentTimeMillis() + 60_000L) else it
            }
            _endpoints.value = updated
        }
        val cause = lastError
        Result.failure(
            if (cause is java.io.IOException) {
                IllegalStateException(
                    "Could not reach any AI server (${cause.message}). Start Ollama or llama.cpp on this phone, " +
                        "or tap '+ Add Endpoint' and enter a server URL and API key.",
                    cause
                )
            } else cause ?: IllegalStateException("All providers failed.")
        )
    }

    private fun callOpenAiCompatible(
        ep: Endpoint,
        messages: List<ChatMessage>,
        temperature: Double
    ): Result<String> = runCatching {
        val cleanBase = ep.baseUrl.trimEnd('/')
        val endpointUrl = if (cleanBase.endsWith("/chat/completions")) cleanBase else "$cleanBase/chat/completions"
        val conn = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (ep.apiKey.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${ep.apiKey.trim()}")
            }
        }
        val body = JSONObject().apply {
            put("model", ep.model)
            put("temperature", temperature)
            put("messages", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("role", m.role)
                        put("content", m.content)
                    })
                }
            })
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("${ep.name} HTTP $code: ${text.take(300)}")
        }
        val json = JSONObject(text)
        json.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
    }

    private fun defaultEndpoints(): List<Endpoint> = listOf(
        Endpoint(
            id = "local-ollama",
            name = "Local Ollama (Termux/LAN)",
            kind = Kind.LOCAL_OLLAMA,
            baseUrl = "http://127.0.0.1:11434/v1",
            model = "qwen2.5-coder:3b",
            enabled = true
        ),
        Endpoint(
            id = "local-llamacpp",
            name = "Local llama.cpp Server",
            kind = Kind.LOCAL_OLLAMA,
            baseUrl = "http://127.0.0.1:8080/v1",
            model = "qwen2.5-coder-1.5b-instruct",
            enabled = true
        ),
        Endpoint(
            id = "hf-space",
            name = "HuggingFace Space (Free Unlimited CPU)",
            kind = Kind.HF_SPACE_LLAMACPP,
            baseUrl = "https://your-username-antigem-llm.hf.space/v1",
            model = "qwen2.5-coder-1.5b-instruct",
            enabled = false
        ),
        Endpoint(
            id = "groq-free",
            name = "Groq Free Tier (BYOK)",
            kind = Kind.FREE_CLOUD_BYOK,
            baseUrl = "https://api.groq.com/openai/v1",
            model = "llama-3.3-70b-versatile",
            enabled = false
        ),
        Endpoint(
            id = "openrouter-free",
            name = "OpenRouter :free (BYOK)",
            kind = Kind.FREE_CLOUD_BYOK,
            baseUrl = "https://openrouter.ai/api/v1",
            model = "qwen/qwen-2.5-coder-32b-instruct:free",
            enabled = false
        )
    )

    private fun parseEndpoints(raw: String): List<Endpoint> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).map { idx ->
            val o = arr.getJSONObject(idx)
            Endpoint(
                id = o.getString("id"),
                name = o.getString("name"),
                kind = runCatching { Kind.valueOf(o.getString("kind")) }.getOrDefault(Kind.LOCAL_OLLAMA),
                baseUrl = o.getString("baseUrl"),
                model = o.getString("model"),
                apiKey = o.optString("apiKey"),
                enabled = o.optBoolean("enabled", true)
            )
        }
    }.getOrElse { defaultEndpoints() }
}
