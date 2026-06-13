package com.privateai.gallery.tools

import com.privateai.gallery.data.AgentMemoryStore
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

fun memoryStoreTool(store: AgentMemoryStore): Tool = Tool(
    name = "memory_store",
    description = "Saves a key-value pair to persistent memory. Survives app restarts. " +
        "Args: key (string), value (string), namespace (optional, default 'global').",
    example = """{"tool":"memory_store","args":{"key":"user_name","value":"Folk"}}""",
    execute = { args ->
        val key = args["key"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'key'")
        val value = args["value"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'value'")
        val ns = args["namespace"]?.jsonPrimitive?.contentOrNull ?: "global"
        store.store(ns, key, value)
        buildJsonObject {
            put("stored", JsonPrimitive(true))
            put("key", JsonPrimitive(key))
            put("namespace", JsonPrimitive(ns))
        }
    },
)

fun memoryRecallTool(store: AgentMemoryStore): Tool = Tool(
    name = "memory_recall",
    description = "Retrieves a previously stored value by key. Returns null if not found. " +
        "Args: key (string), namespace (optional, default 'global').",
    example = """{"tool":"memory_recall","args":{"key":"user_name"}}""",
    execute = { args ->
        val key = args["key"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'key'")
        val ns = args["namespace"]?.jsonPrimitive?.contentOrNull ?: "global"
        val value = store.recall(ns, key)
        buildJsonObject {
            put("key", JsonPrimitive(key))
            put("namespace", JsonPrimitive(ns))
            if (value != null) put("value", JsonPrimitive(value))
            else put("found", JsonPrimitive(false))
        }
    },
)

fun memoryListTool(store: AgentMemoryStore): Tool = Tool(
    name = "memory_list",
    description = "Lists all stored keys (and values) in a namespace. " +
        "Args: namespace (optional, default 'global').",
    example = """{"tool":"memory_list","args":{"namespace":"global"}}""",
    execute = { args ->
        val ns = args["namespace"]?.jsonPrimitive?.contentOrNull ?: "global"
        val entries = store.list(ns)
        buildJsonObject {
            put("namespace", JsonPrimitive(ns))
            put("count", JsonPrimitive(entries.size))
            put(
                "entries",
                buildJsonArray {
                    entries.forEach { (k, v) ->
                        add(buildJsonObject {
                            put("key", JsonPrimitive(k))
                            put("value", JsonPrimitive(v))
                        })
                    }
                },
            )
        }
    },
)

fun memoryClearTool(store: AgentMemoryStore): Tool = Tool(
    name = "memory_clear",
    description = "Deletes all stored values in a namespace. " +
        "Args: namespace (optional, default 'global').",
    example = """{"tool":"memory_clear","args":{"namespace":"global"}}""",
    execute = { args ->
        val ns = args["namespace"]?.jsonPrimitive?.contentOrNull ?: "global"
        store.clear(ns)
        buildJsonObject {
            put("cleared", JsonPrimitive(true))
            put("namespace", JsonPrimitive(ns))
        }
    },
)
