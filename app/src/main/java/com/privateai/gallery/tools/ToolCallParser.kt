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
 * Parser tolerates:
 *  - Surrounding whitespace and one common slip — the model wrapping in a ```json fence.
 *  - DeepSeek-R1 style <think>…</think> blocks before the call.
 *  - Explicit <tool_call>…</tool_call> tag form (open or unclosed/truncated).
 *  - Truncated / unclosed JSON (balanceBraces closes missing `}`s).
 *  - Key-name variants: tool|name|function for the tool name; args|arguments|parameters for args.
 *  - Tool-name aliases (e.g. "listunread" → "gmail.list_unread").
 *
 * Returns null if no valid call is found.
 *
 * A "valid" call has a string tool-name field and an object args field.
 */
object ToolCallParser {

    data class Call(val tool: String, val args: JsonObject)

    private val json = Json { ignoreUnknownKeys = true }
    private val fence = Regex("^```(?:json)?\\s*|\\s*```$", RegexOption.MULTILINE)

    // DeepSeek-R1 style reasoning blocks.
    private val thinkRe = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)

    // Closed tag form: <tool_call>{…}</tool_call>
    private val toolCallTagRe = Regex("<tool_call>([\\s\\S]*?)</tool_call>", RegexOption.IGNORE_CASE)

    // Common model name-variants → our canonical tool names. Misses fall through
    // unchanged (dispatch then suggests near-matches).
    // Keys are normalized (lowercase, no separators) so every short form — with or
    // without dots/underscores/hyphens — maps to the canonical tool name. The full
    // canonical names already dispatch directly, so they need no entry here.
    private val nameAliases = mapOf(
        "listunread" to "gmail.list_unread",
        "setpriority" to "gmail.set_priority",
        "createdraft" to "gmail.create_draft",
        "senddraft" to "gmail.send_draft",
        "readtransactions" to "statement.analyze",
        "analyzestatement" to "statement.analyze",
        "analysestatement" to "statement.analyze",
        "readstatement" to "statement.analyze",
        "calendarread" to "calendar_read",
        "websearch" to "web_search",
        "search" to "web_search",
    )

    private fun canonicalName(name: String): String =
        nameAliases[name.lowercase().replace(".", "").replace("-", "").replace("_", "")] ?: name

    fun parse(rawOutput: String): Call? {
        // Strip DeepSeek-R1 style reasoning so it doesn't shadow the call.
        val noThink = rawOutput.replace(thinkRe, "").trim()

        // Prefer an explicit closed <tool_call>…</tool_call> tag if present.
        val tagInner = toolCallTagRe.find(noThink)?.groupValues?.get(1)?.trim()

        // If no closed tag, look for an unclosed <tool_call>{ — truncated output.
        val unclosed = if (tagInner == null) {
            Regex("<tool_call>\\s*(\\{[\\s\\S]*)", RegexOption.IGNORE_CASE)
                .find(noThink)?.groupValues?.get(1)?.trim()
        } else null

        val source = tagInner ?: unclosed ?: noThink

        val cleaned = source.replace(fence, "").trim()

        // Try to extract a balanced JSON object; fall back to balancing braces.
        val candidate0 = extractJsonObject(cleaned)
            ?: cleaned.indexOf('{').takeIf { it >= 0 }?.let { balanceBraces(cleaned.substring(it)) }
            ?: return null

        // If candidate0 is not itself balanced yet, balance it once more.
        val candidate = if (extractJsonObject(candidate0) != null) candidate0 else balanceBraces(candidate0)

        return tryDecode(candidate)
            ?: tryDecode(repair(candidate))
            ?: tryDecode(repair(balanceBraces(candidate)))
    }

    /**
     * True if the model's reply *looks* like it was attempting a tool call
     * (starts with `{`, a ```json fence, a <think> block, or a <tool_call> tag)
     * but couldn't be parsed. Used by the chat layer to distinguish
     * "malformed tool call worth retrying" from "ordinary text reply".
     */
    fun looksLikeBrokenToolCall(rawOutput: String): Boolean {
        val noThink = rawOutput.replace(thinkRe, "").trim()
        val hasTag = toolCallTagRe.containsMatchIn(noThink)
        val cleaned = noThink.replace(fence, "").trim()
        if (!hasTag && !cleaned.startsWith("{")) return false
        return parse(rawOutput) == null
    }

    private fun tryDecode(candidate: String): Call? = try {
        val obj = json.decodeFromString(JsonObject.serializer(), candidate)
        val rawName = obj["tool"]?.jsonPrimitive?.content
            ?: obj["name"]?.jsonPrimitive?.content
            ?: obj["function"]?.jsonPrimitive?.content
        val args = (obj["args"] ?: obj["arguments"] ?: obj["parameters"])?.jsonObject
        if (rawName != null && args != null) Call(canonicalName(rawName), args) else null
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

    /**
     * Closes any unclosed `{` braces in [input] by appending the right number
     * of `}` chars. Used to recover tool calls that were cut off mid-stream.
     */
    private fun balanceBraces(input: String): String {
        var depth = 0; var inString = false; var escaped = false
        for (c in input) {
            if (escaped) { escaped = false; continue }
            if (c == '\\' && inString) { escaped = true; continue }
            if (c == '"') { inString = !inString; continue }
            if (!inString) { if (c == '{') depth++ else if (c == '}') depth-- }
        }
        val sb = StringBuilder(input)
        while (depth > 0) { sb.append('}'); depth-- }
        return sb.toString()
    }
}
