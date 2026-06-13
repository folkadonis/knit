package com.privateai.gallery.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Argument value type for a tool parameter. */
enum class ArgType { STRING, INT, NUMBER, BOOL, STRING_ARRAY, ENUM }

/**
 * One declared tool argument. [aliases] are alternative keys a model might use
 * (e.g. "id" for "ids"); [default] is applied when the arg is absent.
 */
data class ArgSpec(
    val name: String,
    val type: ArgType,
    val required: Boolean = false,
    val enumValues: List<String> = emptyList(),
    val default: JsonElement? = null,
    val aliases: List<String> = emptyList(),
    val description: String = "",
)

/** Result of validating/coercing a tool call's raw args against a [ToolSchema]. */
sealed class CoerceResult {
    data class Ok(val args: JsonObject) : CoerceResult()
    data class Invalid(val problems: List<String>) : CoerceResult()
}

/**
 * The declared argument schema for a tool. Empty schema = no validation
 * (backward compatible). [validateAndCoerce] fixes the things small models get
 * wrong: stringy numbers/bools, comma-or-single values for arrays, near-miss
 * key names, missing optionals (defaults), and reports required/enum violations.
 */
data class ToolSchema(val args: List<ArgSpec>) {

    fun validateAndCoerce(raw: JsonObject): CoerceResult {
        val problems = mutableListOf<String>()
        // Start from raw so unknown keys pass through; we overwrite known ones.
        val out = raw.toMutableMap()

        for (spec in args) {
            // Resolve the value from the canonical key or any alias.
            val aliasKey = spec.aliases.firstOrNull { raw.containsKey(it) }
            val present = raw.containsKey(spec.name) || aliasKey != null
            val rawValue: JsonElement? = raw[spec.name] ?: aliasKey?.let { raw[it] }

            // Drop alias keys so only the canonical name remains.
            spec.aliases.forEach { out.remove(it) }

            if (!present || rawValue == null) {
                when {
                    spec.default != null -> out[spec.name] = spec.default
                    spec.required -> problems += "missing required '${spec.name}'"
                    else -> out.remove(spec.name)
                }
                continue
            }

            when (val coerced = coerce(spec, rawValue)) {
                null -> problems += "'${spec.name}' must be ${describe(spec)} (got ${rawValue})"
                else -> out[spec.name] = coerced
            }
        }

        return if (problems.isEmpty()) CoerceResult.Ok(JsonObject(out))
        else CoerceResult.Invalid(problems)
    }

    /**
     * Renders this tool's cheat-sheet line(s) from the schema. [compact] gives an
     * ~one-line form for small-context models; verbose lists each param.
     */
    fun toPromptDoc(toolName: String, toolDescription: String, compact: Boolean): String {
        if (compact) {
            val params = args.joinToString(",") { p ->
                val t = p.type.name.lowercase().take(3)
                if (p.required) "${p.name}:$t" else "${p.name}?:$t"
            }
            return "- $toolName($params) — ${toolDescription.take(60)}"
        }
        val sb = StringBuilder()
        sb.append("- ").append(toolName).append(": ").append(toolDescription).append('\n')
        if (args.isNotEmpty()) {
            sb.append("  args: ")
            sb.append(args.joinToString(", ") { p ->
                val req = if (p.required) "required" else "optional"
                val enum = if (p.type == ArgType.ENUM) " [${p.enumValues.joinToString("/")}]" else ""
                "${p.name} (${p.type.name.lowercase()}, $req$enum)"
            })
        }
        return sb.toString()
    }

    private fun coerce(spec: ArgSpec, value: JsonElement): JsonElement? {
        val str = (value as? JsonPrimitive)?.content
        return when (spec.type) {
            ArgType.STRING -> if (str != null) JsonPrimitive(str) else null
            ArgType.INT -> str?.let {
                it.toLongOrNull()?.let { n -> JsonPrimitive(n) }
                    ?: it.toDoubleOrNull()?.takeIf { d -> d % 1.0 == 0.0 }?.let { d -> JsonPrimitive(d.toLong()) }
            }
            ArgType.NUMBER -> str?.toDoubleOrNull()?.let { JsonPrimitive(it) }
            ArgType.BOOL -> when (str?.lowercase()) {
                "true", "1", "yes", "y" -> JsonPrimitive(true)
                "false", "0", "no", "n" -> JsonPrimitive(false)
                else -> null
            }
            ArgType.STRING_ARRAY -> coerceArray(value)
            ArgType.ENUM -> {
                val match = spec.enumValues.firstOrNull { it.equals(str, ignoreCase = true) }
                match?.let { JsonPrimitive(it) }
            }
        }
    }

    private fun coerceArray(value: JsonElement): JsonElement {
        return when (value) {
            is JsonArray -> JsonArray(value.map { el ->
                JsonPrimitive((el as? JsonPrimitive)?.content ?: el.toString())
            })
            is JsonPrimitive -> {
                val s = value.content
                val parts = if (s.contains(",")) s.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                else listOf(s)
                JsonArray(parts.map { JsonPrimitive(it) })
            }
            else -> JsonArray(emptyList())
        }
    }

    private fun describe(spec: ArgSpec): String = when (spec.type) {
        ArgType.STRING -> "a string"
        ArgType.INT -> "an integer"
        ArgType.NUMBER -> "a number"
        ArgType.BOOL -> "a boolean"
        ArgType.STRING_ARRAY -> "a string array"
        ArgType.ENUM -> "one of ${spec.enumValues.joinToString("/")}"
    }

    companion object {
        val EMPTY = ToolSchema(emptyList())
    }
}

/** Builds the structured error a model can self-correct from. */
fun invalidArgsError(
    toolName: String,
    problems: List<String>,
    schema: ToolSchema,
): JsonObject = buildJsonObject {
    put("error", JsonPrimitive("invalid_args"))
    put("tool", JsonPrimitive(toolName))
    put("problems", JsonArray(problems.map { JsonPrimitive(it) }))
    put("expected", buildJsonObject {
        schema.args.forEach { spec ->
            val req = if (spec.required) "" else "?"
            val type = spec.type.name.lowercase()
            put(spec.name, JsonPrimitive("$type$req"))
        }
    })
}
