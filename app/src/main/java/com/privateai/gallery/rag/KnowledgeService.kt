package com.privateai.gallery.rag

import android.content.Context
import com.privateai.gallery.agent.AgentCatalog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Augments an agent's system prompt with retrieved knowledge chunks. The
 * production binding is [KnowledgeService]; unit tests can substitute a no-op.
 */
interface KnowledgeAugmenter {
    suspend fun augment(agentId: String, systemPrompt: String, query: String): String
    fun hasKnowledge(agentId: String): Boolean
    fun invalidateCache(agentId: String) {}
}

/**
 * Lazy per-agent knowledge retrieval. Loads an agent's bundled knowledge file
 * from `assets/knowledge/` on first use, chunks it, and builds a [Bm25Index].
 *
 * Held entirely in memory: the chunks are small (~1500 chars max), BM25 build
 * is sub-millisecond, and rebuilding on each app start keeps the storage path
 * simple. If knowledge files grow large or move to user-supplied docs this
 * should persist the index in Room.
 */
@Singleton
class KnowledgeService @Inject constructor(
    @ApplicationContext private val context: Context,
    private val userDocs: UserDocumentStore,
) : KnowledgeAugmenter {
    private val indexes = mutableMapOf<String, Retriever>()
    private val knowledgeFileByAgent: Map<String, String> by lazy {
        AgentCatalog.loadFromAssets(context)
            .mapNotNull { a -> a.knowledgeFile?.let { a.agentId to it } }
            .toMap()
    }
    private val lock = Mutex()

    /** Special agent id whose knowledge comes from the user-imported document. */
    private val byoAgentId = "my-doc"

    /**
     * Augments [systemPrompt] with the top retrieved chunks for [query].
     * Returns the original prompt unchanged if the agent has no knowledge or
     * nothing relevant came back.
     */
    override suspend fun augment(agentId: String, systemPrompt: String, query: String): String {
        val retriever = retrieverFor(agentId) ?: return systemPrompt
        val hits = retriever.retrieve(query, k = RETRIEVAL_K, minScore = MIN_SCORE)
        if (hits.isEmpty()) return systemPrompt
        val knowledge = hits.joinToString("\n\n---\n\n") { it.text }
        return buildString {
            append(systemPrompt)
            append("\n\nUse ONLY the following knowledge to answer the user. ")
            append("If the answer isn't in the knowledge, say so plainly.\n\n")
            append("Knowledge:\n")
            append(knowledge)
        }
    }

    /** True if the given agent has any bundled, imported, or custom knowledge configured. */
    override fun hasKnowledge(agentId: String): Boolean =
        knowledgeFileByAgent.containsKey(agentId) ||
        agentId == byoAgentId ||
        customKnowledgeFile(agentId).exists()

    override fun invalidateCache(agentId: String) {
        indexes.remove(agentId)
    }

    private fun customKnowledgeFile(agentId: String): File =
        File(context.filesDir, "agent_kb/$agentId.txt")

    private suspend fun retrieverFor(agentId: String): Retriever? {
        if (agentId == byoAgentId) {
            return userDocs.retriever()
        }
        val filename = knowledgeFileByAgent[agentId]
        if (filename != null) {
            lock.withLock {
                indexes[agentId]?.let { return it }
                val text = withContext(Dispatchers.IO) {
                    context.assets.open("knowledge/$filename").bufferedReader().use { it.readText() }
                }
                val chunks = Chunker.chunk(text)
                val built = HybridIndex(chunks)
                indexes[agentId] = built
                return built
            }
        }
        // Custom agent knowledge stored in private files dir.
        val customFile = customKnowledgeFile(agentId)
        if (!customFile.exists()) return null
        lock.withLock {
            indexes[agentId]?.let { return it }
            val text = withContext(Dispatchers.IO) { customFile.readText() }
            val chunks = Chunker.chunk(text)
            val built = HybridIndex(chunks)
            indexes[agentId] = built
            return built
        }
    }

    private companion object {
        // Increased from 2 → 4: hybrid ranking surfaces better results so
        // injecting more context improves answer quality without much noise.
        const val RETRIEVAL_K = 4
        // BM25 gate threshold — calibrated against tax_basics.md. HybridIndex
        // uses this for the BM25 relevance check before RRF fusion.
        const val MIN_SCORE = 0.5f
    }
}
