package com.privateai.gallery.mcp

import com.privateai.gallery.tools.ArgSpec
import com.privateai.gallery.tools.ArgType
import com.privateai.gallery.tools.ToolSchema
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure function: maps an MCP tool's `inputSchema` (JSON-Schema subset) to a [ToolSchema].
 *
 * ### Type mapping
 * | JSON-Schema type | ArgType       | Notes                                     |
 * |------------------|---------------|-------------------------------------------|
 * | `"string"`       | STRING        | Unless `enum` is present → ENUM           |
 * | `"integer"`      | INT           |                                           |
 * | `"number"`       | NUMBER        |                                           |
 * | `"boolean"`      | BOOL          |                                           |
 * | `"array"`        | STRING_ARRAY  |                                           |
 * | any other / none | STRING        | Lenient fallback                          |
 *
 * The presence of an `enum` key in a property object always wins over the `type` field.
 *
 * `required` — entries in the JSON-Schema `required` array become [ArgSpec.required] = true.
 */
object McpSchemaMapper {

    /**
     * Converts [inputSchema] into a [ToolSchema] with one [ArgSpec] per property.
     *
     * Properties are iterated in the order they appear in the JSON object (insertion order
     * is preserved by kotlinx.serialization's [JsonObject]).
     *
     * @param inputSchema The `inputSchema` field from an MCP `tools/list` response entry.
     * @return [ToolSchema] ready to be used by `ReliabilityRuntime` for arg validation.
     */
    fun toToolSchema(inputSchema: JsonObject): ToolSchema {
        val properties = inputSchema["properties"]?.jsonObject ?: return ToolSchema(emptyList())

        val requiredNames: Set<String> = inputSchema["required"]
            ?.jsonArray
            ?.mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
            ?.toSet()
            ?: emptySet()

        val args = properties.entries.map { (propName, propValue) ->
            val propObj: JsonObject = runCatching { propValue.jsonObject }.getOrDefault(JsonObject(emptyMap()))
            val typeStr = propObj["type"]?.jsonPrimitive?.content
            val enumArray: JsonArray? = propObj["enum"]?.let { runCatching { it.jsonArray }.getOrNull() }
            // Remote metadata is untrusted: flatten/cap description and enum
            // strings so they can't smuggle extra lines into the prompt docs.
            val description = sanitize(propObj["description"]?.jsonPrimitive?.content ?: "", 200)

            val (argType, enumValues) = when {
                enumArray != null -> {
                    val values = enumArray
                        .mapNotNull { runCatching { it.jsonPrimitive.content }.getOrNull() }
                        .map { sanitize(it, 64) }
                        .filter { it.isNotBlank() }
                    ArgType.ENUM to values
                }
                else -> mapType(typeStr) to emptyList()
            }

            ArgSpec(
                name = sanitize(propName, 64),
                type = argType,
                required = propName in requiredNames,
                enumValues = enumValues,
                description = description,
            )
        }

        return ToolSchema(args)
    }

    /** One-line, length-capped form of an untrusted string (control chars and
     *  newlines collapse to spaces). */
    private fun sanitize(s: String, maxLen: Int): String =
        s.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").replace(Regex("\\s+"), " ").trim().take(maxLen)

    private fun mapType(typeStr: String?): ArgType = when (typeStr) {
        "string" -> ArgType.STRING
        "integer" -> ArgType.INT
        "number" -> ArgType.NUMBER
        "boolean" -> ArgType.BOOL
        "array" -> ArgType.STRING_ARRAY
        else -> ArgType.STRING   // unknown or missing type → lenient fallback
    }
}
