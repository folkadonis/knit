package com.privateai.gallery.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomConversationStore @Inject constructor(
    private val db: AppDatabase,
) : ConversationStore {

    override suspend fun load(agentId: String, contextKey: String, sessionId: String): List<StoredTurn> {
        val conv = db.conversations().firstForSession(agentId, contextKey, sessionId) ?: return emptyList()
        return db.turns().forConversation(conv.conversationId)
            .map { StoredTurn(role = it.role, content = it.content, latencyMs = it.latencyMs, tokens = it.tokens) }
    }

    override suspend fun append(
        agentId: String,
        contextKey: String,
        sessionId: String,
        role: String,
        content: String,
        title: String?,
        latencyMs: Long?,
        tokens: Int?,
    ) {
        val now = System.currentTimeMillis()
        val conv = db.conversations().firstForSession(agentId, contextKey, sessionId)
            ?: ConversationEntity(
                conversationId = UUID.randomUUID().toString(),
                agentId = agentId,
                contextKey = contextKey,
                sessionId = sessionId,
                title = title,
                createdAt = now,
                updatedAt = now,
            ).also { db.conversations().upsert(it) }

        // Backfill the title if this conversation was created title-less and
        // the caller now has one to set.
        if (title != null && conv.title.isNullOrBlank()) {
            db.conversations().setTitle(conv.conversationId, title)
        }

        val existingCount = db.turns().forConversation(conv.conversationId).size
        db.turns().upsert(
            TurnEntity(
                turnId = UUID.randomUUID().toString(),
                conversationId = conv.conversationId,
                position = existingCount,
                role = role,
                content = content,
                createdAt = now,
                latencyMs = latencyMs,
                tokens = tokens,
            )
        )
        db.conversations().touch(conv.conversationId, now)
    }

    override suspend fun allConversations(): List<ConversationSummary> =
        db.conversations().all().map { it.toSummary() }

    override fun observeConversations(): Flow<List<ConversationSummary>> =
        db.conversations().allFlow().map { list -> list.map { it.toSummary() } }

    /** Aggregate the per-row turns for the list summary. Each emission of the
     *  conversations flow does N+1 queries (one per row) — fine for our scale
     *  (tens of conversations). Denormalize last_message / turn_count onto
     *  the conversation row when the list grows. */
    private suspend fun ConversationEntity.toSummary(): ConversationSummary {
        val turns = db.turns().forConversation(conversationId)
        val last = turns.lastOrNull { it.role == "assistant" } ?: turns.lastOrNull()
        return ConversationSummary(
            agentId = agentId,
            contextKey = contextKey,
            sessionId = sessionId,
            title = title,
            updatedAt = updatedAt,
            turnCount = turns.size,
            lastMessage = last?.content,
        )
    }

    override suspend fun mostRecentSession(agentId: String, contextKey: String): ConversationSummary? {
        val conv = db.conversations().mostRecentForAgent(agentId, contextKey) ?: return null
        val turns = db.turns().forConversation(conv.conversationId)
        val last = turns.lastOrNull { it.role == "assistant" } ?: turns.lastOrNull()
        return ConversationSummary(
            agentId = conv.agentId,
            contextKey = conv.contextKey,
            sessionId = conv.sessionId,
            title = conv.title,
            updatedAt = conv.updatedAt,
            turnCount = turns.size,
            lastMessage = last?.content,
        )
    }

    override suspend fun setTitle(agentId: String, contextKey: String, sessionId: String, title: String) {
        val conv = db.conversations().firstForSession(agentId, contextKey, sessionId) ?: return
        db.conversations().setTitle(conv.conversationId, title)
        // touch() so the chats list re-sorts/refreshes on the live flow.
        db.conversations().touch(conv.conversationId, System.currentTimeMillis())
    }

    override suspend fun deleteSession(agentId: String, contextKey: String, sessionId: String) {
        db.conversations().deleteSession(agentId, contextKey, sessionId)
    }

    override suspend fun deleteLastTurn(agentId: String, contextKey: String, sessionId: String) {
        val conv = db.conversations().firstForSession(agentId, contextKey, sessionId) ?: return
        db.turns().deleteLast(conv.conversationId)
        db.conversations().touch(conv.conversationId, System.currentTimeMillis())
    }

    override suspend fun clearAll() {
        // Cascading FK on turns drops them with the conversation.
        db.conversations().deleteAll()
    }

    override suspend fun deleteOrphanedSessions(knownIds: Set<String>) {
        if (knownIds.isEmpty()) {
            db.conversations().deleteAll()
        } else {
            db.conversations().deleteForAgentsNotIn(knownIds.toList())
        }
    }

    override suspend fun searchConversations(query: String, limit: Int): List<ConversationSearchResult> {
        val seen = mutableSetOf<String>()
        val results = mutableListOf<ConversationSearchResult>()
        // Search turn content first (most relevant).
        val turnHits = db.turns().searchContent(query, limit)
        for (hit in turnHits) {
            val conv = db.conversations().findById(hit.conversationId) ?: continue
            if (seen.add(conv.conversationId)) {
                val snippet = hit.content.trim().take(120).let {
                    if (hit.content.length > 120) "$it…" else it
                }
                results += ConversationSearchResult(
                    agentId = conv.agentId,
                    title = conv.title,
                    updatedAt = conv.updatedAt,
                    snippet = snippet,
                )
            }
            if (results.size >= limit) return results
        }
        return results
    }
}
