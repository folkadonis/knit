package com.privateai.gallery.data

/** Persisted role/content pair for a single conversational turn. */
data class StoredTurn(val role: String, val content: String)

/**
 * Storage contract the chat layer depends on. Lets unit tests substitute an
 * in-memory implementation and lets a later SQLCipher swap happen behind the
 * scenes. One conversation per agent for now; that limitation lives here, not
 * in the schema.
 */
interface ConversationStore {
    /** Returns the agent's stored turns in order (empty if no conversation yet). */
    suspend fun load(agentId: String): List<StoredTurn>

    /** Appends a turn to the agent's conversation, creating it on first use. */
    suspend fun append(agentId: String, role: String, content: String)

    /** Wipes every stored conversation. Called when the user switches models. */
    suspend fun clearAll()
}
