package com.privateai.gallery.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One conversation per (agent, context) pair. [contextKey] is empty for most
 * agents — they get a single conversation. The BYO Document agent uses the
 * active document id as the context so each imported doc gets its own thread.
 */
@Entity(
    tableName = "conversations",
    indices = [Index(value = ["agent_id", "context_key"])],
)
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    @androidx.room.ColumnInfo(name = "agent_id") val agentId: String,
    @androidx.room.ColumnInfo(name = "context_key", defaultValue = "''") val contextKey: String = "",
    @androidx.room.ColumnInfo(name = "created_at") val createdAt: Long,
    @androidx.room.ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "turns",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["conversationId"],
            childColumns = ["conversation_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["conversation_id", "position"])],
)
data class TurnEntity(
    @PrimaryKey val turnId: String,
    @androidx.room.ColumnInfo(name = "conversation_id") val conversationId: String,
    val position: Int,
    val role: String,
    val content: String,
    @androidx.room.ColumnInfo(name = "created_at") val createdAt: Long,
)
