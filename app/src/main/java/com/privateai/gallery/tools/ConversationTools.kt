package com.privateai.gallery.tools

import com.privateai.gallery.data.ConversationStore
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun conversationSearchTool(store: ConversationStore): Tool = Tool(
    name = "conversation_search",
    description = "Searches past chat conversations for a keyword or phrase. Returns matching excerpts. " +
        "Args: query (required), limit (1–20, default 10).",
    example = """{"tool":"conversation_search","args":{"query":"flight to Mumbai"}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 20) ?: 10
        val results = store.searchConversations(query, limit)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(results.size))
            put("matches", buildJsonArray {
                results.forEach { r ->
                    add(buildJsonObject {
                        put("title", JsonPrimitive(r.title ?: "Untitled"))
                        put("agent_id", JsonPrimitive(r.agentId))
                        put("date", JsonPrimitive(fmt.format(Date(r.updatedAt))))
                        put("snippet", JsonPrimitive(r.snippet))
                    })
                }
            })
        }
    },
)

fun recentConversationsTool(store: ConversationStore): Tool = Tool(
    name = "recent_conversations",
    description = "Lists the most recently updated chat conversations. " +
        "Args: limit (1–20, default 10).",
    example = """{"tool":"recent_conversations","args":{"limit":5}}""",
    execute = { args ->
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 20) ?: 10
        val conversations = store.allConversations().take(limit)
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        buildJsonObject {
            put("count", JsonPrimitive(conversations.size))
            put("conversations", buildJsonArray {
                conversations.forEach { c ->
                    add(buildJsonObject {
                        put("title", JsonPrimitive(c.title ?: "Untitled"))
                        put("agent_id", JsonPrimitive(c.agentId))
                        put("turns", JsonPrimitive(c.turnCount))
                        put("updated", JsonPrimitive(fmt.format(Date(c.updatedAt))))
                        c.lastMessage?.take(80)?.let { put("last_message", JsonPrimitive(it)) }
                    })
                }
            })
        }
    },
)
