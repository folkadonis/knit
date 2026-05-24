package com.privateai.gallery.data

import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RoomConversationStore @Inject constructor(
    private val db: AppDatabase,
) : ConversationStore {

    override suspend fun load(agentId: String): List<StoredTurn> {
        val conv = db.conversations().firstForAgent(agentId) ?: return emptyList()
        return db.turns().forConversation(conv.conversationId)
            .map { StoredTurn(role = it.role, content = it.content) }
    }

    override suspend fun append(agentId: String, role: String, content: String) {
        val now = System.currentTimeMillis()
        val conv = db.conversations().firstForAgent(agentId)
            ?: ConversationEntity(
                conversationId = UUID.randomUUID().toString(),
                agentId = agentId,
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

    override suspend fun clearAll() {
        // Cascading FK on turns drops them with the conversation.
        db.conversations().deleteAll()
    }
}
