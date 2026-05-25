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
        val cleaned = rawOutput.replace(fence, "").trim()
        val candidate = extractJsonObject(cleaned) ?: return null
        // Try strict first, then a leniency pass for common small-model slips.
        return tryDecode(candidate) ?: tryDecode(repair(candidate))
    }

    /**
     * True if the model's reply *looks* like it was attempting a tool call
     * (starts with `{` or a ```json fence) but couldn't be parsed. Used by
     * the chat layer to distinguish "malformed tool call worth retrying"
     * from "ordinary text reply that happens to mention a brace".
     */
    fun looksLikeBrokenToolCall(rawOutput: String): Boolean {
        val cleaned = rawOutput.replace(fence, "").trim()
        if (!cleaned.startsWith("{")) return false
        return parse(rawOutput) == null
    }

    private fun tryDecode(candidate: String): Call? = try {
        val obj = json.decodeFromString(JsonObject.serializer(), candidate)
        val name = obj["tool"]?.jsonPrimitive?.content
        val args = obj["args"]?.jsonObject
        if (name != null && args != null) Call(name, args) else null
    } catch (e: Exception) {
        null
    }

    /**
     * Small forgiving transforms for the kind of garbage small-model JSON
     * looks like: trailing commas before `}`/`]`, ASCII smart-quote drift,
     * single-quoted strings. Keep this conservative — over-aggressive repair
     * would mask real malformation and make debugging harder.
     */
    private fun repair(text: String): String {
        var out = text
        // Strip trailing commas before } or ].
        out = out.replace(Regex(",(\\s*[}\\]])"), "$1")
        // Replace smart quotes with ASCII quotes.
        out = out.replace('“', '"').replace('”', '"')
            .replace('‘', '"').replace('’', '"')
        return out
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
