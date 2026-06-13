package com.privateai.gallery.rag

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class Bm25IndexTest {
    private val docs = listOf(
        "The new tax regime applies by default for individuals.",
        "Section 80C allows deductions up to one lakh fifty thousand for ELSS and PPF.",
        "Capital gains on listed equity held over twelve months are long-term.",
        "Filing deadline for individuals without audit is July 31.",
    )

    private val index = Bm25Index(docs)

    @Test fun `returns the most relevant chunk for a keyword query`() {
        val hits = index.retrieve(query = "ELSS 80C deduction", k = 2)
        assertThat(hits).isNotEmpty()
        assertThat(hits.first().text).contains("80C")
    }

    @Test fun `ranks higher when more query terms match`() {
        val hits = index.retrieve(query = "filing deadline July", k = docs.size)
        assertThat(hits.first().text).contains("Filing deadline")
    }

    @Test fun `returns empty when no query term appears in the corpus`() {
        val hits = index.retrieve(query = "submarine quantum kangaroo", k = 5)
        assertThat(hits).isEmpty()
    }

    @Test fun `minScore filters out hits at or below the threshold`() {
        // Test the contract, not specific score magnitudes: pick a real top
        // score, then verify a minScore above it filters everything out.
        val allHits = index.retrieve(query = "filing deadline", k = docs.size, minScore = 0f)
        assertThat(allHits).isNotEmpty()
        val topScore = allHits.first().score
        val filtered = index.retrieve(query = "filing deadline", k = docs.size, minScore = topScore + 0.01f)
        assertThat(filtered).isEmpty()
    }

    @Test fun `empty corpus returns empty`() {
        assertThat(Bm25Index(emptyList()).retrieve("anything", k = 5)).isEmpty()
    }
}
