package com.privateai.gallery.ui.chat

/** Result of splitting an assistant reply into reasoning vs. user-facing answer. */
data class ReasoningSplit(
    /** Text between <think>...</think> if any, trimmed. Null if no reasoning markup. */
    val reasoning: String?,
    /** The answer the user should read. Empty while the model is still mid-thinking. */
    val answer: String,
)

/**
 * Parses optional reasoning blocks from "thinking" models (DeepSeek-R1 family,
 * Qwen3-Thinking, etc.) which emit a `<think>...</think>` block before the
 * user-facing reply.
 *
 * Streaming-aware: an open <think> with no matching close means we're still
 * generating the reasoning — return what's accumulated so far as the reasoning
 * and leave the answer empty.
 */
object ReasoningParser {
    private const val OPEN = "<think>"
    private const val CLOSE = "</think>"

    fun parse(content: String): ReasoningSplit {
        val openIdx = content.indexOf(OPEN)
        if (openIdx == -1) return ReasoningSplit(null, content)

        val closeIdx = content.indexOf(CLOSE, startIndex = openIdx + OPEN.length)
        val before = content.substring(0, openIdx).trim()

        if (closeIdx == -1) {
            // Still streaming the reasoning block.
            val reasoning = content.substring(openIdx + OPEN.length).trim()
            return ReasoningSplit(reasoning = reasoning, answer = before)
        }

        val reasoning = content.substring(openIdx + OPEN.length, closeIdx).trim()
        val after = content.substring(closeIdx + CLOSE.length).trim()
        val answer = listOf(before, after).filter { it.isNotEmpty() }.joinToString("\n\n")
        return ReasoningSplit(reasoning = reasoning, answer = answer)
    }
}
