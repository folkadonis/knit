package com.privateai.gallery.rag

/**
 * Hybrid retriever: fuses [Bm25Index] and [TfIdfIndex] rankings with
 * Reciprocal Rank Fusion (RRF).
 *
 * RRF score for a chunk: Σ 1 / (K_RRF + rank_i)  across all sub-retrievers.
 * K_RRF = 60 is the standard constant that dampens the influence of very high
 * ranks while still clearly separating rank-1 from rank-100.
 *
 * Relevance gating: BM25's absolute score is used as the gate — if the top BM25
 * hit doesn't clear [minScore], the query is probably off-topic and no chunks
 * are returned. This preserves the behaviour of the old BM25-only path where
 * irrelevant queries don't inject spurious knowledge into the prompt.
 *
 * Complexity: O(N) per retrieval where N = number of chunks. Fine for knowledge
 * files up to thousands of chunks; swap to an HNSW index if N > 10k.
 */
class HybridIndex(private val chunks: List<String>) : Retriever {

    private val bm25 = Bm25Index(chunks)
    private val tfidf = TfIdfIndex(chunks)

    override fun retrieve(query: String, k: Int, minScore: Float): List<Retriever.Hit> {
        if (chunks.isEmpty()) return emptyList()

        // BM25 over the full corpus, unsorted; used for both gating and ranking.
        val bm25All = bm25.retrieve(query, chunks.size, minScore = 0f)

        // Relevance gate: if the best BM25 hit doesn't clear the threshold the
        // query is off-topic — return nothing rather than injecting noise.
        if (bm25All.isEmpty() || bm25All.first().score < minScore) return emptyList()

        val tfidfAll = tfidf.retrieve(query, chunks.size, minScore = 0f)

        // Reciprocal Rank Fusion
        val rfScores = mutableMapOf<Int, Double>()
        bm25All.forEachIndexed { rank, hit ->
            rfScores.merge(hit.chunkIndex, 1.0 / (K_RRF + rank + 1), Double::plus)
        }
        tfidfAll.forEachIndexed { rank, hit ->
            rfScores.merge(hit.chunkIndex, 1.0 / (K_RRF + rank + 1), Double::plus)
        }

        return rfScores.entries
            .sortedByDescending { it.value }
            .take(k)
            .map { (idx, score) ->
                Retriever.Hit(
                    chunkIndex = idx,
                    score = score.toFloat(),
                    text = chunks.getOrElse(idx) { "" },
                )
            }
    }

    private companion object {
        const val K_RRF = 60.0
    }
}
