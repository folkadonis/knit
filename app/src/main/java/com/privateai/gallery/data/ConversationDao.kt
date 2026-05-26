package com.privateai.gallery.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversations WHERE agent_id = :agentId AND context_key = :contextKey AND session_id = :sessionId LIMIT 1")
    suspend fun firstForSession(agentId: String, contextKey: String, sessionId: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE agent_id = :agentId AND context_key = :contextKey ORDER BY updated_at DESC LIMIT 1")
    suspend fun mostRecentForAgent(agentId: String, contextKey: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conversation: ConversationEntity)

    @Query("UPDATE conversations SET updated_at = :updatedAt WHERE conversationId = :conversationId")
    suspend fun touch(conversationId: String, updatedAt: Long)

    @Query("UPDATE conversations SET title = :title WHERE conversationId = :conversationId")
    suspend fun setTitle(conversationId: String, title: String)

    @Query("SELECT * FROM conversations ORDER BY updated_at DESC")
    suspend fun all(): List<ConversationEntity>

    /** Reactive variant — Room re-emits whenever any row in the conversations
     *  table is inserted/updated/deleted. Every `append` flow goes through
     *  conversations.touch(), so chats stay live without explicit refreshes. */
    @Query("SELECT * FROM conversations ORDER BY updated_at DESC")
    fun allFlow(): Flow<List<ConversationEntity>>

    @Query("DELETE FROM conversations WHERE agent_id = :agentId AND context_key = :contextKey AND session_id = :sessionId")
    suspend fun deleteSession(agentId: String, contextKey: String, sessionId: String)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()

    /** Removes every conversation whose agent_id is NOT in [knownIds]. Used
     *  to purge sessions that belong to deleted or never-created agents. */
    @Query("DELETE FROM conversations WHERE agent_id NOT IN (:knownIds)")
    suspend fun deleteForAgentsNotIn(knownIds: List<String>)

    @Query("SELECT * FROM conversations WHERE conversationId = :id LIMIT 1")
    suspend fun findById(id: String): ConversationEntity?
}

@Dao
interface TurnDao {
    @Query("SELECT * FROM turns WHERE conversation_id = :conversationId ORDER BY position ASC")
    suspend fun forConversation(conversationId: String): List<TurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(turn: TurnEntity)

    @Query("DELETE FROM turns WHERE turnId = :turnId")
    suspend fun deleteById(turnId: String)

    /** Deletes the turn with the highest position for the given conversation —
     *  used by regenerate to drop the last assistant reply before re-running. */
    @Query("DELETE FROM turns WHERE conversation_id = :conversationId AND position = (SELECT MAX(position) FROM turns WHERE conversation_id = :conversationId)")
    suspend fun deleteLast(conversationId: String)

    @Query("SELECT conversation_id, content FROM turns WHERE content LIKE '%' || :query || '%' ORDER BY created_at DESC LIMIT :limit")
    suspend fun searchContent(query: String, limit: Int): List<TurnSnippet>
}

data class TurnSnippet(
    @androidx.room.ColumnInfo(name = "conversation_id") val conversationId: String,
    val content: String,
)
