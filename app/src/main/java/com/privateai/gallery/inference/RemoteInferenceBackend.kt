package com.privateai.gallery.inference

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remote inference over a laptop-hosted Ollama server on the LAN.
 *
 * The reliability runtime hands us a prompt already templated for the model's
 * [RemoteBackendConfig.Settings.family], so we call Ollama's native
 * `/api/generate` with `raw:true` — it sends the prompt verbatim (no second
 * template) and streams JSONL `{"response":"…","done":…}` lines, preserving the
 * full multi-turn history that's baked into the prompt string.
 *
 * NOT on-device: enabling this sends prompts to the configured server. Gated by
 * [RemoteBackendConfig.enabled] and only reachable when the user selects the
 * synthetic "remote" model.
 */
@Singleton
class RemoteInferenceBackend @Inject constructor(
    private val config: RemoteBackendConfig,
) : InferenceBackend {

    @Volatile private var loaded = false

    override suspend fun load(modelPath: String, contextLength: Int) {
        // Nothing to load locally — the model lives on the remote server. We
        // just mark ourselves active; connection errors surface at generate().
        loaded = config.current.configured
        if (!loaded) throw IllegalStateException("Remote model isn't configured (Settings → Remote model).")
    }

    override fun isLoaded(): Boolean = loaded

    override fun activeAccelerator(): String = if (loaded) "Remote (Ollama)" else ""

    override fun generate(
        prompt: String,
        params: GenerationParams,
        stopMarkers: List<String>,
    ): Flow<String> = flow {
        val cfg = config.current
        val body = buildJsonObject {
            put("model", cfg.model)
            put("prompt", prompt)
            put("raw", true)
            put("stream", true)
            if (stopMarkers.isNotEmpty()) {
                put("stop", buildJsonArray { stopMarkers.forEach { add(JsonPrimitive(it)) } })
            }
            putJsonObject("options") {
                put("temperature", params.temperature)
                put("top_k", params.topK)
                put("top_p", params.topP)
                put("num_predict", params.maxTokens)
                put("repeat_penalty", params.repeatPenalty)
                // Match the budgeter's window so a long prompt isn't silently
                // truncated to Ollama's small default num_ctx.
                put("num_ctx", REMOTE_CONTEXT_TOKENS)
            }
        }

        val conn = (URL("${cfg.baseUrl}/api/generate").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            if (cfg.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        }
        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException(
                    "Remote server HTTP $code${if (err.isNotBlank()) ": ${err.take(200)}" else ""}. " +
                        "Is Ollama running and reachable at ${cfg.baseUrl}?",
                )
            }
            // Ollama streams one JSON object per line.
            conn.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val chunk = parseOllamaLine(line)
                    if (chunk.text.isNotEmpty()) emit(chunk.text)
                    if (chunk.done) break
                }
            }
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun unload() {
        loaded = false
    }

    /** One parsed Ollama stream line: the incremental [text] (may be empty) and
     *  whether the stream is [done]. */
    data class OllamaChunk(val text: String, val done: Boolean)

    companion object {
        /** Context window advertised to the budgeter and Ollama for the remote
         *  model. A laptop can afford a generous window. */
        const val REMOTE_CONTEXT_TOKENS = 8192

        private val lineJson = Json { ignoreUnknownKeys = true }

        /**
         * Parses one line of Ollama's `/api/generate` JSONL stream. Pure +
         * lenient: blank or non-JSON lines yield an empty, not-done chunk (the
         * stream loop simply continues), so a stray keep-alive can't crash or
         * end generation early.
         */
        fun parseOllamaLine(line: String): OllamaChunk {
            if (line.isBlank()) return OllamaChunk("", false)
            val obj = runCatching { lineJson.decodeFromString(JsonObject.serializer(), line) }.getOrNull()
                ?: return OllamaChunk("", false)
            val text = (obj["response"] as? JsonPrimitive)?.content ?: ""
            val done = (obj["done"] as? JsonPrimitive)?.let { runCatching { it.boolean }.getOrDefault(false) } ?: false
            return OllamaChunk(text, done)
        }
    }

    /** Reachability probe used by Settings "Test": returns null on success or a
     *  short error. Hits Ollama's `/api/tags` (cheap, lists local models). */
    suspend fun testConnection(): String? = withContext(Dispatchers.IO) {
        // MUST run off the main thread — a blocking HttpURLConnection call on
        // the UI thread throws NetworkOnMainThreadException and crashes the app.
        val cfg = config.current
        val validation = RemoteBackendConfig.validateUrl(cfg.baseUrl)
        if (validation != null) return@withContext validation
        try {
            val conn = (URL("${cfg.baseUrl}/api/tags").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                if (cfg.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
            }
            try {
                val code = conn.responseCode
                if (code in 200..299) null else "Server responded HTTP $code"
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            "Can't reach ${cfg.baseUrl} — ${e.message ?: "no response"}. Same Wi-Fi as the laptop? Ollama running?"
        }
    }
}
