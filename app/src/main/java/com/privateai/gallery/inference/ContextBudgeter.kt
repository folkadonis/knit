package com.privateai.gallery.inference

/**
 * Keeps a prompt within the loaded model's context window. Pure + deterministic
 * (no model calls). Strategy, applied only when over budget:
 *   1. drop oldest turns, protecting the most recent [protectRecent] + the final turn
 *   2. truncate an oversized system prompt (keep head + notice)
 *   3. head+tail-truncate a single oversized current turn (rather than drop it)
 * Returns the input unchanged when it already fits.
 */
object ContextBudgeter {

    /** ~3.3 chars/token, matching the rest of the app's rough estimate. */
    fun estimateTokens(text: String): Int = (text.length * 0.3).toInt() + 4

    data class Budgeted(val systemPrompt: String, val turns: List<Pair<String, String>>)

    private fun total(system: String, turns: List<Pair<String, String>>): Int =
        estimateTokens(system) + turns.sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }

    fun fit(
        systemPrompt: String,
        turns: List<Pair<String, String>>,
        contextTokens: Int,
        reserve: Int = 512,
        protectRecent: Int = 8,
    ): Budgeted {
        val budget = (contextTokens - reserve).coerceAtLeast(256)
        if (total(systemPrompt, turns) <= budget) return Budgeted(systemPrompt, turns)

        // 1. Drop oldest turns; never drop the final (current) turn.
        val kept = turns.toMutableList()
        while (kept.size > 1 && total(systemPrompt, kept) > budget) {
            kept.removeAt(0)
        }
        if (total(systemPrompt, kept) <= budget) return Budgeted(systemPrompt, kept)

        // 2. One turn left and still over → truncate the system prompt.
        var sys = systemPrompt
        if (total(sys, kept) > budget && sys.length > 800) {
            val turnsTokens = kept.sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }
            val sysBudgetChars = ((budget - turnsTokens).coerceAtLeast(120) / 0.3).toInt()
            if (sysBudgetChars < sys.length) {
                sys = sys.take(sysBudgetChars).trimEnd() + "\n[system prompt truncated for context limits]"
            }
        }
        if (total(sys, kept) <= budget) return Budgeted(sys, kept)

        // 3. Still over → the single current turn is too big; head+tail truncate it.
        val last = kept.last()
        val overhead = estimateTokens(sys) + estimateTokens(last.first) + 4 +
            kept.dropLast(1).sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }
        val turnBudgetChars = ((budget - overhead).coerceAtLeast(120) / 0.3).toInt()
        if (turnBudgetChars < last.second.length) {
            kept[kept.size - 1] = last.first to headTail(last.second, turnBudgetChars)
        }
        return Budgeted(sys, kept)
    }

    private fun headTail(text: String, budgetChars: Int): String {
        val notice = "\n\n[…truncated for context limits…]\n\n"
        val keep = (budgetChars - notice.length).coerceAtLeast(120)
        val head = (keep * 0.6).toInt()
        val tail = keep - head
        return text.take(head).trimEnd() + notice + text.takeLast(tail).trimStart()
    }
}
