package com.privateai.gallery.rag

import kotlin.math.ln

/**
 * Lightweight BM25 retrieval over a fixed list of text chunks.
 *
 * Pure Kotlin, no native deps. Suitable for small bundled knowledge files
 * (hundreds of chunks at most). Tokenization is whitespace + punctuation
 * splitting with lowercasing; it works for any script that delimits words on
 * whitespace (English, Tamil, Hindi, etc.).
 *
 * Swappable later: this class implements [Retriever]; an ONNX-embedding-based
 * dense retriever can be dropped in without touching callers.
 */
interface Retriever {
    data class Hit(val chunkIndex: Int, val score: Float, val text: String)
    fun retrieve(query: String, k: Int, minScore: Float = 0f): List<Hit>
}

class Bm25Index(private val chunks: List<String>) : Retriever {

    private val tokenized: List<List<String>> = chunks.map { tokenize(it) }
    private val docLengths: IntArray = IntArray(chunks.size) { tokenized[it].size }
    private val avgDocLength: Double = if (chunks.isEmpty()) 0.0
        else docLengths.average()

    /** Document frequency: how many docs contain each term. */
    private val df: Map<String, Int> = buildMap {
        tokenized.forEach { doc ->
            doc.toSet().forEach { term -> merge(term, 1, Int::plus) }
        }
    }

    /** Per-document term frequencies, keyed by term. */
    private val tf: List<Map<String, Int>> = tokenized.map { doc ->
        doc.groupingBy { it }.eachCount()
    }

    private val n: Int = chunks.size

    override fun retrieve(query: String, k: Int, minScore: Float): List<Retriever.Hit> {
        if (chunks.isEmpty()) return emptyList()
        val qTerms = tokenize(query).distinct().filter { df.containsKey(it) }
        if (qTerms.isEmpty()) return emptyList()

        val scored = IntArray(n).indices.map { docId ->
            Retriever.Hit(
                chunkIndex = docId,
                score = score(qTerms, docId),
                text = chunks[docId],
            )
        }
        return scored
            .filter { it.score >= minScore }
            .sortedByDescending { it.score }
            .take(k)
    }

    private fun score(qTerms: List<String>, docId: Int): Float {
        var s = 0.0
        val dl = docLengths[docId].toDouble()
        for (term in qTerms) {
            val termTf = tf[docId][term] ?: continue
            val termDf = df[term] ?: continue
            val idf = ln(1.0 + (n - termDf + 0.5) / (termDf + 0.5))
            val numer = termTf * (K1 + 1)
            val denom = termTf + K1 * (1 - B + B * dl / avgDocLength)
            s += idf * (numer / denom)
        }
        return s.toFloat()
    }

    private companion object {
        const val K1 = 1.5
        const val B = 0.75

        // Splits on anything that isn't a letter (any script) or digit. This is
        // unicode-aware and works for English, Tamil, Hindi, etc.
        private val SPLIT = Regex("[^\\p{L}\\p{N}]+")
        fun tokenize(text: String): List<String> =
            text.lowercase().split(SPLIT).filter { it.isNotEmpty() }
    }
}
