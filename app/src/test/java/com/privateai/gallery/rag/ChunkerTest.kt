package com.privateai.gallery.rag

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ChunkerTest {
    @Test fun `splits on blank-line paragraph boundaries`() {
        val text = """
            First paragraph.

            Second paragraph.

            Third paragraph.
        """.trimIndent()
        val chunks = Chunker.chunk(text)
        // Short paragraphs get grouped into a single chunk because they're under target.
        assertThat(chunks).hasSize(1)
        assertThat(chunks[0]).contains("First paragraph")
        assertThat(chunks[0]).contains("Third paragraph")
    }

    @Test fun `starts a new chunk when target size is exceeded`() {
        val p1 = "a".repeat(500)
        val p2 = "b".repeat(500)
        val text = "$p1\n\n$p2"
        val chunks = Chunker.chunk(text)
        // 500 + 500 = 1000 > target 800 → second paragraph forms its own chunk.
        assertThat(chunks).hasSize(2)
        assertThat(chunks[0]).startsWith("a")
        assertThat(chunks[1]).startsWith("b")
    }

    @Test fun `splits a single oversized paragraph on sentence boundaries`() {
        val sentence = "X".repeat(400) + "."
        // 4 sentences of 401 chars each = 1604 chars > MAX_CHARS (1500).
        val text = (1..4).joinToString(" ") { sentence }
        val chunks = Chunker.chunk(text)
        assertThat(chunks.size).isGreaterThan(1)
    }

    @Test fun `empty input yields no chunks`() {
        assertThat(Chunker.chunk("")).isEmpty()
        assertThat(Chunker.chunk("   \n\n  \n")).isEmpty()
    }
}
