package com.privateai.gallery.data

import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomConversationStore @Inject constructor(
    private val db: AppDatabase,
) : ConversationStore {

    override suspend fun load(agentId: String, contextKey: String): List<StoredTurn> {
        val conv = db.conversations().firstForAgent(agentId, contextKey) ?: return emptyList()
        return db.turns().forConversation(conv.conversationId)
            .map { StoredTurn(role = it.role, content = it.content) }
    }

    override suspend fun append(agentId: String, contextKey: String, role: String, content: String) {
        val now = System.currentTimeMillis()
        val conv = db.conversations().firstForAgent(agentId, contextKey)
            ?: ConversationEntity(
                conversationId = UUID.randomUUID().toString(),
                agentId = agentId,
                contextKey = contextKey,
                createdAt = now,
                updatedAt = now,
            ).also { db.conversations().upsert(it) }

        val existingCount = db.turns().forConversation(conv.conversationId).size
        db.turns().upsert(
            TurnEntity(
                turnId = UUID.randomUUID().toString(),
                conversationId = conv.conversationId,
                position = existingCount,
                role = role,
                content = content,
                createdAt = now,
            )
        )
        db.conversations().touch(conv.conversationId, now)
    }

    override suspend fun allConversations(): List<ConversationSummary> {
        return db.conversations().all().map { conv ->
            val turns = db.turns().forConversation(conv.conversationId)
            val last = turns.lastOrNull { it.role == "assistant" } ?: turns.lastOrNull()
            ConversationSummary(
                agentId = conv.agentId,
                contextKey = conv.contextKey,
                updatedAt = conv.updatedAt,
                turnCount = turns.size,
                lastMessage = last?.content,
            )
        }
    }

    override suspend fun deleteConversation(agentId: String, contextKey: String) {
        // Cascading FK on turns drops them with the conversation.
        db.conversations().deleteByAgent(agentId, contextKey)
    }

    override suspend fun clearAll() {
        // Cascading FK on turns drops them with the conversation.
        db.conversations().deleteAll()
    }
}
