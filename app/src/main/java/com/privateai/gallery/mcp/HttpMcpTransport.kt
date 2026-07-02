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
            val envelope = post(body.toString(), id)
                ?: throw IllegalStateException("MCP: no response matched request id $id")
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
            runCatching { post(body.toString(), null) }
        }
    }

    /**
     * POSTs the JSON-RPC payload and returns the response envelope with [id],
     * or null when no matching response arrives. For SSE replies the stream is
     * read INCREMENTALLY and we return as soon as the matching event arrives —
     * real servers often hold the stream open after responding, so a
     * read-to-end here would block until the read timeout and fail calls the
     * server already answered. Null [id] (notifications) skips body parsing.
     */
    private fun post(payload: String, id: Int?): JsonObject? {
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
            if (id == null) return null // notification: response body is irrelevant
            val contentType = conn.contentType.orEmpty()
            return conn.inputStream.bufferedReader().use { reader ->
                if (contentType.startsWith("text/event-stream")) readSseResponse(reader, id)
                else json.decodeFromString(JsonObject.serializer(), reader.readText())
            }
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
         * Reads SSE events line-by-line and returns the JSON-RPC response with
         * [id] AS SOON as it arrives (without waiting for the server to close
         * the stream). Events are blank-line separated; multi-line `data:`
         * fields join with newlines per the SSE spec. Non-JSON / non-matching
         * events are skipped. Null when the stream ends with no match.
         */
        fun readSseResponse(reader: java.io.BufferedReader, id: Int): JsonObject? {
            val dataLines = mutableListOf<String>()
            fun flush(): JsonObject? {
                if (dataLines.isEmpty()) return null
                val data = dataLines.joinToString("\n")
                dataLines.clear()
                val obj = runCatching { json.decodeFromString(JsonObject.serializer(), data) }
                    .getOrNull() ?: return null
                val eventId = (obj["id"] as? JsonPrimitive)?.intOrNull ?: return null
                return if (eventId == id) obj else null
            }
            while (true) {
                val line = reader.readLine() ?: return flush()
                when {
                    line.isBlank() -> flush()?.let { return it }
                    line.startsWith("data:") -> dataLines += line.removePrefix("data:").trim()
                    // id:/event:/retry:/comments — ignored
                }
            }
        }

        /** String-input convenience over [readSseResponse] (used by tests). */
        fun extractSseResponse(stream: String, id: Int): JsonObject? =
            readSseResponse(stream.replace("\r\n", "\n").reader().buffered(), id)
    }
}
