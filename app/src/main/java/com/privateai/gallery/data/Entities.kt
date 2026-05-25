package com.privateai.gallery.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One row per chat session.
 *
 * - [agentId]: which agent owns this thread.
 * - [contextKey]: scoping within an agent — empty for most agents; the BYO
 *   document agent uses the active document id so each imported doc gets its
 *   own pool of sessions.
 * - [sessionId]: the actual session id. "" is the legacy/default session
 *   (the pre-multi-session conversation, kept for backwards compatibility).
 *   Any "New chat" creates a fresh UUID.
 * - [title]: short auto-generated label from the first user message.
 */
@Entity(
    tableName = "conversations",
    indices = [Index(value = ["agent_id", "context_key", "session_id"])],
)
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    @androidx.room.ColumnInfo(name = "agent_id") val agentId: String,
    @androidx.room.ColumnInfo(name = "context_key", defaultValue = "''") val contextKey: String = "",
    @androidx.room.ColumnInfo(name = "session_id", defaultValue = "''") val sessionId: String = "",
    @androidx.room.ColumnInfo(name = "title") val title: String? = null,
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
    /** Wall-clock ms the model spent producing this turn (assistant turns only). Null for user turns and for assistant turns saved before v4. */
    @androidx.room.ColumnInfo(name = "latency_ms") val latencyMs: Long? = null,
    /** Number of streamed tokens (assistant turns only). Null on user turns and for assistant turns saved before v4. */
    @androidx.room.ColumnInfo(name = "tokens") val tokens: Int? = null,
)
