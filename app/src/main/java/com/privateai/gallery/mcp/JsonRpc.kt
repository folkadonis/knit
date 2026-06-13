package com.privateai.gallery.mcp

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * JSON-RPC 2.0 request envelope.
 *
 * @param id     Numeric request identifier. The corresponding response must carry the same id.
 * @param method RPC method name (e.g. "initialize", "tools/list", "tools/call").
 * @param params Optional structured parameters for the method; null when omitted.
 */
data class JsonRpcRequest(
    val id: Int,
    val method: String,
    val params: JsonObject?,
)

/**
 * JSON-RPC 2.0 response envelope.
 *
 * Exactly one of [result] or [error] will be non-null on a valid response.
 */
data class JsonRpcResponse(
    val id: Int?,
    val result: JsonElement?,
    val error: JsonRpcError?,
)

/**
 * JSON-RPC 2.0 error object, carried inside a [JsonRpcResponse] when the call fails.
 */
data class JsonRpcError(
    val code: Int,
    val message: String,
)
