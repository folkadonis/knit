package com.privateai.gallery.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * One executable local tool. Tools are pure functions over JSON args returning
 * a JSON object. They never touch the network or filesystem (this MVP).
 */
data class Tool(
    val name: String,
    val description: String,
    val example: String,
    val execute: (JsonObject) -> JsonObject,
)

/**
 * The set of tools available to agents that opt in. Lookups are by exact name.
 * Adding a tool is a one-liner here plus its impl in this package.
 */
object ToolRegistry {

    private val json = Json { ignoreUnknownKeys = true }

    val tools: Map<String, Tool> = listOf(
        Tool(
            name = "time.now",
            description = "Returns the current wall-clock date and time in the user's local timezone.",
            example = """{"tool":"time.now","args":{}}""",
            execute = { _ ->
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
                fmt.timeZone = TimeZone.getDefault()
                buildJsonObject {
                    put("now", JsonPrimitive(fmt.format(Date())))
                }
            },
        ),
        Tool(
            name = "calculator",
            description = "Evaluates an arithmetic expression. Supports + - * / ^ % and parentheses.",
            example = """{"tool":"calculator","args":{"expression":"(3+4)*5"}}""",
            execute = { args ->
                val expr = args["expression"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalArgumentException("missing 'expression'")
                val value = Calculator.evaluate(expr)
                buildJsonObject {
                    put("expression", JsonPrimitive(expr))
                    put("value", JsonPrimitive(value))
                }
            },
        ),
        Tool(
            name = "unit_converter",
            description = "Converts a numeric value between units (volume, weight, distance, time, temperature). " +
                "Examples of units: tsp, tbsp, cup, ml, l, g, kg, oz, lb, m, km, in, ft, mi, c, f, k.",
            example = """{"tool":"unit_converter","args":{"value":240,"from":"ml","to":"cup"}}""",
            execute = { args ->
                val value = args["value"]?.jsonPrimitive?.doubleOrNull
                    ?: throw IllegalArgumentException("missing or non-numeric 'value'")
                val from = args["from"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalArgumentException("missing 'from'")
                val to = args["to"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalArgumentException("missing 'to'")
                val result = UnitConverter.convert(value, from, to)
                buildJsonObject {
                    put("value", JsonPrimitive(value))
                    put("from", JsonPrimitive(from))
                    put("to", JsonPrimitive(result.unit))
                    put("result", JsonPrimitive(result.value))
                }
            },
        ),
    ).associateBy { it.name }

    /**
     * Executes a tool call. Returns a JSON object that the orchestration layer
     * will feed back into the model. Errors are returned as `{"error":"..."}`
     * rather than thrown so the model can react and continue.
     */
    fun dispatch(name: String, args: JsonObject): JsonObject {
        val tool = tools[name] ?: return buildJsonObject {
            put("error", JsonPrimitive("unknown tool: $name"))
        }
        return try {
            tool.execute(args)
        } catch (e: Exception) {
            buildJsonObject { put("error", JsonPrimitive(e.message ?: "tool failed")) }
        }
    }

    fun parse(raw: String): JsonObject = json.decodeFromString(JsonObject.serializer(), raw)
}
