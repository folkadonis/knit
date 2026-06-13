package com.privateai.gallery.tools

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

fun csvQueryTool(): Tool = Tool(
    name = "csv_query",
    description = "Parses CSV text and returns rows matching a filter or a summary. " +
        "Args: csv (the CSV text), filter_col (optional column name to filter on), filter_val (optional value to match), " +
        "limit (max rows to return, default 20).",
    example = """{"tool":"csv_query","args":{"csv":"name,age\nAlice,30\nBob,25","filter_col":"age","filter_val":"30"}}""",
    execute = { args ->
        val csv = args["csv"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'csv'")
        val filterCol = args["filter_col"]?.jsonPrimitive?.contentOrNull
        val filterVal = args["filter_val"]?.jsonPrimitive?.contentOrNull
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 100) ?: 20
        parseAndQueryCsv(csv, filterCol, filterVal, limit)
    },
)

fun jsonQueryTool(): Tool = Tool(
    name = "json_query",
    description = "Extracts a value from a JSON string using a dot-path (e.g. 'user.address.city'). " +
        "Args: json (the JSON text), path (dot-separated key path, e.g. 'results.0.title').",
    example = """{"tool":"json_query","args":{"json":"{\"name\":\"Folk\",\"age\":30}","path":"name"}}""",
    execute = { args ->
        val jsonText = args["json"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'json'")
        val path = args["path"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'path'")
        queryJson(jsonText, path)
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun parseAndQueryCsv(csv: String, filterCol: String?, filterVal: String?, limit: Int): JsonObject {
    val lines = csv.trim().lines()
    if (lines.isEmpty()) return buildJsonObject { put("error", JsonPrimitive("empty CSV")) }
    val headers = parseCsvRow(lines[0])
    val filterIdx = filterCol?.let { col -> headers.indexOfFirst { it.equals(col, ignoreCase = true) } }
        ?.takeIf { it >= 0 }

    val allRows = lines.drop(1).mapNotNull { line ->
        val cells = parseCsvRow(line)
        if (cells.isEmpty()) return@mapNotNull null
        headers.indices.associate { i -> headers[i] to (cells.getOrNull(i) ?: "") }
    }
    val filtered = if (filterIdx != null && filterVal != null) {
        val col = headers[filterIdx]
        allRows.filter { row -> row[col].equals(filterVal, ignoreCase = true) }
    } else {
        allRows
    }
    val limited = filtered.take(limit)
    return buildJsonObject {
        put("total_rows", JsonPrimitive(allRows.size))
        put("matched_rows", JsonPrimitive(filtered.size))
        put("returned", JsonPrimitive(limited.size))
        put("headers", buildJsonArray { headers.forEach { add(JsonPrimitive(it)) } })
        put("rows", buildJsonArray {
            limited.forEach { row ->
                add(buildJsonObject { row.forEach { (k, v) -> put(k, JsonPrimitive(v)) } })
            }
        })
    }
}

private fun parseCsvRow(line: String): List<String> {
    val result = mutableListOf<String>()
    var inQuotes = false
    val current = StringBuilder()
    for (ch in line) {
        when {
            ch == '"' -> inQuotes = !inQuotes
            ch == ',' && !inQuotes -> { result.add(current.toString()); current.clear() }
            else -> current.append(ch)
        }
    }
    result.add(current.toString())
    return result
}

private fun queryJson(jsonText: String, path: String): JsonObject {
    return try {
        var element: JsonElement = json.decodeFromString(JsonElement.serializer(), jsonText)
        for (key in path.split(".")) {
            element = when {
                element is JsonObject -> element.jsonObject[key]
                    ?: return buildJsonObject { put("error", JsonPrimitive("key '$key' not found")) }
                element is kotlinx.serialization.json.JsonArray -> {
                    val idx = key.toIntOrNull()
                        ?: return buildJsonObject { put("error", JsonPrimitive("'$key' is not a valid array index")) }
                    element.jsonArray.getOrNull(idx)
                        ?: return buildJsonObject { put("error", JsonPrimitive("index $idx out of bounds")) }
                }
                else -> return buildJsonObject { put("error", JsonPrimitive("cannot descend into primitive at '$key'")) }
            }
        }
        buildJsonObject {
            put("path", JsonPrimitive(path))
            put("value", JsonPrimitive(element.toString()))
            if (element is JsonPrimitive) put("raw", element)
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "parse failed")) }
    }
}
