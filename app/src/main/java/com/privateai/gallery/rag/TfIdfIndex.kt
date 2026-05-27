package com.privateai.gallery.rag

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * TF-IDF retriever with cosine similarity.
 *
 * Complements [Bm25Index] in the hybrid retriever: BM25 handles exact-term
 * frequency matching well; TF-IDF cosine picks up synonym proximity and
 * distributional similarity slightly better when the query shares few exact
 * tokens with the document.
 *
 * Tokenisation mirrors [Bm25Index] (unicode letter/digit splits, lowercase).
 * IDF uses sklearn's smooth formula: log((N+1)/(df+1)) + 1.
 * Vectors are L2-normalised so dot product == cosine similarity.
 */
class TfIdfIndex(private val chunks: List<String>) : Retriever {

    private val tokenized: List<List<String>> = chunks.map(::tokenize)
    private val n = chunks.size

    // term → dense vector index
    private val vocab: Map<String, Int>
    // IDF per term index
    private val idf: FloatArray
    // Per-doc normalized TF-IDF (sparse map: termIdx → weight)
    private val docVectors: List<Map<Int, Float>>

    init {
        val allTerms = sortedSetOf<String>()
        tokenized.forEach { allTerms.addAll(it) }
        vocab = allTerms.mapIndexed { i, t -> t to i }.toMap()
        val v = vocab.size

        val df = IntArray(v)
        tokenized.forEach { doc ->
            doc.toSet().forEach { term -> vocab[term]?.let { df[it]++ } }
        }

        // Smooth IDF: log((N+1)/(df+1)) + 1  (avoids zero for unseen terms)
        idf = FloatArray(v) { i ->
            (ln((n + 1.0) / (df[i] + 1.0)) + 1.0).toFloat()
        }

        docVectors = tokenized.map { doc ->
            buildNormalizedVector(doc.groupingBy { it }.eachCount(), doc.size)
        }
    }

    override fun retrieve(query: String, k: Int, minScore: Float): List<Retriever.Hit> {
        if (chunks.isEmpty()) return emptyList()
        val qTokens = tokenize(query)
        if (qTokens.isEmpty()) return emptyList()

        val qVec = buildNormalizedVector(qTokens.groupingBy { it }.eachCount(), qTokens.size)
        if (qVec.isEmpty()) return emptyList()

        return chunks.indices
            .map { i ->
                val sim = qVec.entries.sumOf { (idx, qw) ->
                    ((docVectors[i][idx] ?: 0f) * qw).toDouble()
                }.toFloat()
                Retriever.Hit(chunkIndex = i, score = sim, text = chunks[i])
            }
            .filter { it.score >= minScore }
            .sortedByDescending { it.score }
            .take(k)
    }

    private fun buildNormalizedVector(
        tf: Map<String, Int>,
        docLen: Int,
    ): Map<Int, Float> {
        val len = docLen.coerceAtLeast(1)
        val vec = mutableMapOf<Int, Float>()
        for ((term, count) in tf) {
            val idx = vocab[term] ?: continue
            vec[idx] = (count.toFloat() / len) * idf[idx]
        }
        val norm = sqrt(vec.values.sumOf { (it * it).toDouble() }).toFloat()
        if (norm == 0f) return emptyMap()
        return vec.mapValues { (_, w) -> w / norm }
    }

    companion object {
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
        internal fun tokenize(text: String): List<String> =
            text.lowercase().split(SPLIT).filter { it.isNotEmpty() }
    }
}
