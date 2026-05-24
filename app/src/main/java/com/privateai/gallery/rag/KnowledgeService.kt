package com.privateai.gallery.rag

import android.content.Context
import com.privateai.gallery.agent.AgentCatalog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Augments an agent's system prompt with retrieved knowledge chunks. The
 * production binding is [KnowledgeService]; unit tests can substitute a no-op.
 */
interface KnowledgeAugmenter {
    suspend fun augment(agentId: String, systemPrompt: String, query: String): String
    fun hasKnowledge(agentId: String): Boolean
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

    /** True if the given agent has any bundled or imported knowledge configured. */
    override fun hasKnowledge(agentId: String): Boolean =
        knowledgeFileByAgent.containsKey(agentId) || agentId == byoAgentId

    private suspend fun retrieverFor(agentId: String): Retriever? {
        if (agentId == byoAgentId) {
            // Delegate to the user-doc store; rebuild is handled there.
            return userDocs.retriever()
        }
        val filename = knowledgeFileByAgent[agentId] ?: return null
        // Build under a mutex so two concurrent send()s can't build the same
        // index twice on the first hit.
        lock.withLock {
            indexes[agentId]?.let { return it }
            val text = withContext(Dispatchers.IO) {
                context.assets.open("knowledge/$filename").bufferedReader().use { it.readText() }
            }
            val chunks = Chunker.chunk(text)
            val built = Bm25Index(chunks)
            indexes[agentId] = built
            return built
        }
    }

    private companion object {
        const val RETRIEVAL_K = 2
        // Calibrated empirically against tax_basics.md: irrelevant queries
        // score below ~0.3, on-topic queries score 1.5+. Keep this conservative
        // so unrelated chunks don't get injected.
        const val MIN_SCORE = 0.5f
    }
}
