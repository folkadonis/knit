package com.privateai.gallery.data

/** Persisted role/content pair for a single conversational turn. */
data class StoredTurn(val role: String, val content: String)

/**
 * Storage contract the chat layer depends on. Lets unit tests substitute an
 * in-memory implementation and lets a later SQLCipher swap happen behind the
 * scenes. Conversations are keyed by (agentId, contextKey) so the BYO doc
 * agent can keep separate threads per document — most agents pass an empty
 * contextKey and get a single thread.
 */
interface ConversationStore {
    /** Returns the (agent, context) conversation's stored turns in order. */
    suspend fun load(agentId: String, contextKey: String = ""): List<StoredTurn>

    /** Appends a turn to the (agent, context) conversation, creating it on first use. */
    suspend fun append(agentId: String, contextKey: String = "", role: String, content: String)

    /** Wipes every stored conversation. Called when the user switches models. */
    suspend fun clearAll()
}
