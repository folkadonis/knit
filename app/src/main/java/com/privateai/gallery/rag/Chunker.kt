package com.privateai.gallery.rag

/**
 * Splits plain text / markdown into retrieval chunks.
 *
 * Strategy: split on blank-line paragraph boundaries, then greedily concatenate
 * paragraphs until the chunk reaches a target size. A paragraph larger than
 * [maxChars] on its own is split on sentence boundaries (". ", "? ", "! ").
 *
 * Designed for small models with a tight context budget: smaller, focused
 * chunks beat large ones once retrieval is filtering them anyway.
 */
object Chunker {
    private const val TARGET_CHARS = 800
    private const val MAX_CHARS = 1500

    fun chunk(text: String): List<String> {
        val paragraphs = text
            .split(Regex("\\n\\s*\\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val out = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            if (current.isNotEmpty()) {
                out += current.toString().trim()
                current.clear()
            }
        }

        for (p in paragraphs) {
            if (p.length > MAX_CHARS) {
                flush()
                out += splitLongParagraph(p)
                continue
            }
            if (current.length + p.length + 2 > TARGET_CHARS && current.isNotEmpty()) {
                flush()
            }
            if (current.isNotEmpty()) current.append("\n\n")
            current.append(p)
        }
        flush()
        return out
    }

    private fun splitLongParagraph(p: String): List<String> {
        val sentences = p.split(Regex("(?<=[.!?])\\s+"))
        val pieces = mutableListOf<String>()
        val current = StringBuilder()
        for (s in sentences) {
            if (current.length + s.length + 1 > TARGET_CHARS && current.isNotEmpty()) {
                pieces += current.toString().trim()
                current.clear()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(s)
        }
        if (current.isNotEmpty()) pieces += current.toString().trim()
        return pieces
    }
}
