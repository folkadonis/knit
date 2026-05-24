package com.privateai.gallery.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Extracts a tool call from a piece of model output, if present.
 *
 * Protocol the agent prompt teaches the model:
 *   To use a tool, output ONLY a JSON object of the form
 *     {"tool":"<name>","args":{...}}
 *   on its own. Nothing else around it.
 *
 * Parser tolerates surrounding whitespace and one common slip — the model
 * wrapping the JSON in a ```json fence. Returns null if no valid call is found.
 *
 * A "valid" call has a string `tool` field and an object `args` field.
 */
object ToolCallParser {

    data class Call(val tool: String, val args: JsonObject)

    private val json = Json { ignoreUnknownKeys = true }
    private val fence = Regex("^```(?:json)?\\s*|\\s*```$", RegexOption.MULTILINE)

    fun parse(rawOutput: String): Call? {
        val candidate = extractJsonObject(rawOutput.replace(fence, "").trim())
            ?: return null
        return try {
            val obj = json.decodeFromString(JsonObject.serializer(), candidate)
            val name = obj["tool"]?.jsonPrimitive?.content ?: return null
            val args = obj["args"]?.jsonObject ?: return null
            Call(name, args)
        } catch (e: Exception) {
            null
        }
    }

    /** Finds the first balanced `{...}` substring; returns null if absent. */
    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            if (escaped) { escaped = false; continue }
            if (c == '\\' && inString) { escaped = true; continue }
            if (c == '"') { inString = !inString; continue }
            if (inString) continue
            if (c == '{') depth++
            else if (c == '}') {
                depth--
                if (depth == 0) return text.substring(start, i + 1)
            }
        }
        return null
    }
}
