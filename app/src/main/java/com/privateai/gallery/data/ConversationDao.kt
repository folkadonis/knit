package com.privateai.gallery.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE agent_id = :agentId AND context_key = :contextKey LIMIT 1")
    suspend fun firstForAgent(agentId: String, contextKey: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET updated_at = :updatedAt WHERE conversationId = :conversationId")
    suspend fun touch(conversationId: String, updatedAt: Long)

    @Query("SELECT * FROM conversations ORDER BY updated_at DESC")
    suspend fun all(): List<ConversationEntity>

    @Query("DELETE FROM conversations WHERE agent_id = :agentId AND context_key = :contextKey")
    suspend fun deleteByAgent(agentId: String, contextKey: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()
}

@Dao
interface TurnDao {
    @Query("SELECT * FROM turns WHERE conversation_id = :conversationId ORDER BY position ASC")
    suspend fun forConversation(conversationId: String): List<TurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(turn: TurnEntity)
}
