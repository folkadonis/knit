package com.privateai.gallery.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Minimal MCP client implementing the three methods needed for tool use.
 *
 * Holds a [McpTransport] and communicates with a remote MCP server via JSON-RPC 2.0.
 * The client is stateless between calls (no session token required by the current
 * MCP spec for basic tool use), but [initialize] MUST be called once before listing
 * or invoking tools so that the protocol version is negotiated.
 *
 * **Thread safety:** all public functions are `suspend`; the client is not thread-safe
 * for concurrent mutation of internal state, but concurrent reads (tool calls on an
 * already-initialized client) are safe because [protocolVersion] is written only once.
 */
class McpClient(private val transport: McpTransport) {

    /** MCP protocol version negotiated during [initialize]. Null until then. */
    var protocolVersion: String? = null
        private set

    /**
     * Sends the `initialize` RPC to negotiate the protocol version.
     * Must be called before [toolsList] or [callTool].
     */
    suspend fun initialize() {
        val params = buildJsonObject {
            put("protocolVersion", PROTOCOL_VERSION)
            put("clientInfo", buildJsonObject {
                put("name", "knit-android")
                put("version", "1.0")
            })
            put("capabilities", buildJsonObject {
                put("tools", buildJsonObject {})
            })
        }
        val result = transport.rpc("initialize", params)
        protocolVersion = result.jsonObject["protocolVersion"]?.jsonPrimitive?.content
            ?: PROTOCOL_VERSION
        // Spec-required acknowledgement; no-op on transports that don't need it.
        transport.notify("notifications/initialized")
    }

    /**
     * Retrieves the list of tools exposed by the remote server.
     *
     * The server response is expected to have the shape:
     * ```json
     * { "tools": [ { "name": "...", "description": "...", "inputSchema": { ... } } ] }
     * ```
     *
     * @return List of [McpTool]s; empty list if the server advertises no tools.
     */
    suspend fun toolsList(): List<McpTool> {
        val result = transport.rpc("tools/list", null)
        val toolsArray = result.jsonObject["tools"]?.jsonArray ?: return emptyList()
        // Lenient: skip a malformed entry (e.g. missing name) rather than abort the
        // whole list — one bad tool shouldn't sink the server's other tools.
        return toolsArray.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val description = (obj["description"] as? JsonPrimitive)?.content ?: ""
            val inputSchema = obj["inputSchema"]?.jsonObject ?: JsonObject(emptyMap())
            McpTool(name = name, description = description, inputSchema = inputSchema)
        }
    }

    /**
     * Invokes a tool on the remote MCP server.
     *
     * The server response is expected to have the shape:
     * ```json
     * {
     *   "content": [ { "type": "text", "text": "..." }, ... ],
     *   "isError": false
     * }
     * ```
     * All `type=text` content parts are joined with a single space into [McpResult.text].
     * Non-text parts (images, etc.) are silently skipped (out of scope for MVP tools).
     *
     * @param name Tool name as advertised in [toolsList].
     * @param args Structured arguments matching the tool's `inputSchema`.
     * @return [McpResult] with joined text and the server's `isError` flag.
     */
    suspend fun callTool(name: String, args: JsonObject): McpResult {
        val params = buildJsonObject {
            put("name", name)
            put("arguments", args)
        }
        val result = transport.rpc("tools/call", params)
        val obj = result.jsonObject

        val contentArray = obj["content"]?.jsonArray ?: return McpResult(text = "", isError = false)
        val textParts = contentArray
            .filter { it.jsonObject["type"]?.jsonPrimitive?.content == "text" }
            .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }

        val joinedText = textParts.joinToString(" ")

        val isError = obj["isError"]?.jsonPrimitive?.booleanOrNull ?: false
        return McpResult(text = joinedText, isError = isError)
    }

    /**
     * Lists the resources the server exposes (`resources/list`).
     *
     * Servers that don't implement resources reply with a JSON-RPC "method not
     * found" error, which surfaces as an exception — callers (see
     * [McpToolSource]) treat that as "no resources" rather than a failure.
     *
     * @return Parsed resources; empty list if the server advertises none.
     */
    suspend fun resourcesList(): List<McpResource> {
        val result = transport.rpc("resources/list", null)
        val arr = result.jsonObject["resources"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val uri = (obj["uri"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            McpResource(
                uri = uri,
                name = (obj["name"] as? JsonPrimitive)?.content ?: uri,
                description = (obj["description"] as? JsonPrimitive)?.content ?: "",
                mimeType = (obj["mimeType"] as? JsonPrimitive)?.content ?: "",
            )
        }
    }

    /**
     * Reads a resource by [uri] (`resources/read`). All text content parts are
     * joined with blank lines; binary (`blob`) parts are skipped (out of scope).
     */
    suspend fun readResource(uri: String): McpResult {
        val params = buildJsonObject { put("uri", uri) }
        val result = transport.rpc("resources/read", params)
        val contents = result.jsonObject["contents"]?.jsonArray
            ?: return McpResult(text = "", isError = false)
        val textParts = contents.mapNotNull { (it as? JsonObject)?.get("text") }
            .mapNotNull { (it as? JsonPrimitive)?.content }
        return McpResult(text = textParts.joinToString("\n\n"), isError = false)
    }

    companion object {
        /** Protocol version this client announces during handshake. */
        private const val PROTOCOL_VERSION = "2024-11-05"
    }
}
