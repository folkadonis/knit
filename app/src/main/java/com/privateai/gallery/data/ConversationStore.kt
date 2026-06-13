package com.privateai.gallery.data

import kotlinx.coroutines.flow.Flow

/** Persisted role/content pair for a single conversational turn.
 *  [latencyMs] + [tokens] are only set for assistant turns saved on v4+;
 *  earlier rows and user turns expose them as null. */
data class StoredTurn(
    val role: String,
    val content: String,
    val latencyMs: Long? = null,
    val tokens: Int? = null,
)

/** Summary of one persisted session for list views. */
data class ConversationSummary(
    val agentId: String,
    val contextKey: String,
    val sessionId: String,
    val title: String?,
    val updatedAt: Long,
    val turnCount: Int,
    val lastMessage: String?,
)

/**
 * Storage contract the chat layer depends on. Conversations are keyed by
 * (agentId, contextKey, sessionId). The "" sessionId is the legacy single-
 * session conversation kept around for backwards compatibility with data
 * created before multi-session shipped.
 */
interface ConversationStore {
    /** Returns the turns of a specific session. */
    suspend fun load(agentId: String, contextKey: String = "", sessionId: String = ""): List<StoredTurn>

    /** Appends a turn to the (agent, context, session) conversation,
     *  creating it on first use. If [title] is provided AND the conversation
     *  currently has no title, it's saved (used to auto-name from the first
     *  user message). */
    suspend fun append(
        agentId: String,
        contextKey: String = "",
        sessionId: String = "",
        role: String,
        content: String,
        title: String? = null,
        latencyMs: Long? = null,
        tokens: Int? = null,
    )

    /** Returns every session summary, most-recently-updated first. */
    suspend fun allConversations(): List<ConversationSummary>

    /** Reactive variant of [allConversations]: re-emits whenever any
     *  conversation row changes (insert/update/delete). */
    fun observeConversations(): Flow<List<ConversationSummary>>

    /** Returns the most-recently-touched session for an (agent, context), or
     *  null if there are no sessions yet. Used to "resume" when the user taps
     *  an agent. */
    suspend fun mostRecentSession(agentId: String, contextKey: String = ""): ConversationSummary?

    /** Renames a session (or sets an initial title if it had none). No-op if
     *  the session doesn't exist. Pass an empty string to clear the title. */
    suspend fun setTitle(agentId: String, contextKey: String = "", sessionId: String = "", title: String)

    /** Deletes a single session if it exists. */
    suspend fun deleteSession(agentId: String, contextKey: String = "", sessionId: String = "")

    /** Deletes the most recent turn of a session, if any. Used by regenerate
     *  to drop the last assistant reply before re-running generation. */
    suspend fun deleteLastTurn(agentId: String, contextKey: String = "", sessionId: String = "")

    /** Wipes every stored session. Called when the user switches models. */
    suspend fun clearAll()

    /** Removes all sessions whose agentId is not in [knownIds]. Used to
     *  clean up sessions from deleted or removed agents. */
    suspend fun deleteOrphanedSessions(knownIds: Set<String>)

    /** Full-text search across conversation titles and turn content.
     *  Returns up to [limit] matching conversations with a content snippet. */
    suspend fun searchConversations(query: String, limit: Int = 10): List<ConversationSearchResult>
}

data class ConversationSearchResult(
    val agentId: String,
    val title: String?,
    val updatedAt: Long,
    val snippet: String,
)
