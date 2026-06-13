package com.privateai.gallery.mcp

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Transport abstraction for the MCP JSON-RPC 2.0 protocol.
 *
 * Implementations are responsible for serializing the request and deserializing
 * the response; [McpClient] operates purely at the logical method level.
 *
 * Phase A only defines this interface; the real [HttpMcpTransport] that performs
 * Streamable HTTP (POST + optional SSE) is implemented in Phase C.
 *
 * @see McpClient
 */
interface McpTransport {
    /**
     * Executes a JSON-RPC call and returns the unwrapped `result` payload.
     *
     * @param method The RPC method name (e.g. "initialize", "tools/list", "tools/call").
     * @param params Optional structured params; null when the method takes no arguments.
     * @return The JSON-RPC `result` value (never the error object — callers receive an
     *         exception if the server returns a JSON-RPC error).
     * @throws McpRpcException if the server responds with a JSON-RPC error object.
     * @throws Exception       for transport-level failures (network, timeout, etc.).
     */
    suspend fun rpc(method: String, params: JsonObject?): JsonElement

    /**
     * Sends a JSON-RPC notification (no id, no response expected) — e.g. the
     * spec-required `notifications/initialized` after the handshake. Default
     * no-op so in-memory/test transports don't need to care.
     */
    suspend fun notify(method: String, params: JsonObject? = null) {}
}

/** Thrown when the MCP server returns a JSON-RPC error object. */
class McpRpcException(val error: JsonRpcError) :
    Exception("MCP RPC error ${error.code}: ${error.message}")
