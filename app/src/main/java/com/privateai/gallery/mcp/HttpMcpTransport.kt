package com.privateai.gallery.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger

/**
 * MCP Streamable-HTTP transport (Phase C): JSON-RPC 2.0 over HTTP POST.
 *
 * - Sends `Accept: application/json, text/event-stream` and handles BOTH reply
 *   styles: a plain JSON-RPC response body, or an SSE stream from which the
 *   event whose `id` matches the request is extracted.
 * - Optional `Authorization: Bearer <token>`.
 * - Captures the `Mcp-Session-Id` response header (servers may issue one on
 *   `initialize`) and echoes it on subsequent requests.
 * - HTTPS-only, except localhost targets (127.0.0.1 / localhost / 10.0.2.2)
 *   so a self-hosted dev server over `adb reverse` still works.
 *
 * The envelope/SSE parsing lives in pure companion functions so it's
 * unit-testable without a network.
 */
class HttpMcpTransport(
    private val baseUrl: String,
    private val bearerToken: String = "",
) : McpTransport {

    init {
        val lower = baseUrl.lowercase()
        require(
            lower.startsWith("https://") ||
                LOCALHOST_HOSTS.any { lower.startsWith("http://$it") }
        ) { "MCP server URL must be https:// (plain http is allowed only for localhost)" }
    }

    private val nextId = AtomicInteger(1)

    @Volatile
    private var sessionId: String? = null

    override suspend fun rpc(method: String, params: JsonObject?): JsonElement =
        withContext(Dispatchers.IO) {
            val id = nextId.getAndIncrement()
            val body = buildJsonObject {
                put("jsonrpc", JsonPrimitive("2.0"))
                put("id", JsonPrimitive(id))
                put("method", JsonPrimitive(method))
                if (params != null) put("params", params)
            }
            val raw = post(body.toString())
            val envelope = when {
                raw.isSse -> extractSseResponse(raw.body, id)
                    ?: throw IllegalStateException("MCP: no SSE event matched request id $id")
                else -> json.decodeFromString(JsonObject.serializer(), raw.body)
            }
            unwrapEnvelope(envelope)
        }

    override suspend fun notify(method: String, params: JsonObject?) {
        withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("jsonrpc", JsonPrimitive("2.0"))
                put("method", JsonPrimitive(method))
                if (params != null) put("params", params)
            }
            // Notifications expect no response; servers typically return 202.
            runCatching { post(body.toString()) }
        }
    }

    private data class RawResponse(val body: String, val isSse: Boolean)

    private fun post(payload: String): RawResponse {
        val conn = (URL(baseUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json, text/event-stream")
            if (bearerToken.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearerToken")
            sessionId?.let { setRequestProperty("Mcp-Session-Id", it) }
        }
        try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("MCP server returned HTTP $code${if (err.isNotBlank()) ": ${err.take(200)}" else ""}")
            }
            conn.getHeaderField("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
            val contentType = conn.contentType.orEmpty()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return RawResponse(body, contentType.startsWith("text/event-stream"))
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val LOCALHOST_HOSTS = listOf("127.0.0.1", "localhost", "10.0.2.2")
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * Unwraps a JSON-RPC envelope: returns `result` (JsonNull when absent
         * but no error), throws [McpRpcException] when `error` is present.
         */
        fun unwrapEnvelope(envelope: JsonObject): JsonElement {
            (envelope["error"] as? JsonObject)?.let { err ->
                val code = (err["code"] as? JsonPrimitive)?.intOrNull ?: -1
                val message = (err["message"] as? JsonPrimitive)?.content ?: "unknown error"
                throw McpRpcException(JsonRpcError(code, message))
            }
            return envelope["result"] ?: JsonNull
        }

        /**
         * Extracts the JSON-RPC response with [id] from an SSE stream body.
         * Events are blank-line separated; multi-line `data:` fields are joined
         * with newlines per the SSE spec. Non-JSON / non-matching events are
         * skipped. Returns null when no event carries the id.
         */
        fun extractSseResponse(stream: String, id: Int): JsonObject? {
            val events = stream.replace("\r\n", "\n").split("\n\n")
            for (event in events) {
                val data = event.lineSequence()
                    .filter { it.startsWith("data:") }
                    .joinToString("\n") { it.removePrefix("data:").trim() }
                if (data.isBlank()) continue
                val obj = runCatching { json.decodeFromString(JsonObject.serializer(), data) }
                    .getOrNull() ?: continue
                val eventId = (obj["id"] as? JsonPrimitive)?.intOrNull ?: continue
                if (eventId == id) return obj
            }
            return null
        }
    }
}
