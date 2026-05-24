package com.privateai.gallery.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One conversation per agent (MVP). When the conversation list UI lands a
 * single agent will own many conversations; the schema already keys by id so
 * that future change does not require a migration.
 */
@Entity(
    tableName = "conversations",
    indices = [Index("agent_id")],
)
data class ConversationEntity(
    @PrimaryKey val conversationId: String,
    @androidx.room.ColumnInfo(name = "agent_id") val agentId: String,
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
