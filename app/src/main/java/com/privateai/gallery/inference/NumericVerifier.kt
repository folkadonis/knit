package com.privateai.gallery.inference

/**
 * Grounding safety net (Phase 3, Layer 3): finds numbers a model printed that do
 * NOT appear in the allowed sources (tool results / rendered facts / the user's
 * own message). Pure + deterministic. Used to catch fabricated figures (e.g. a
 * hallucinated spend total) before they reach the user.
 *
 * Comparison is value-based with a small tolerance so harmless rounding
 * ("₹5,000.00" vs 5000, "33.3%" vs 33.33) is not flagged.
 */
object NumericVerifier {

    // Matches ₹1,234.50 / 1234 / 12.5 / 80% — capturing the numeric core.
    private val NUMBER_RE = Regex("""\d[\d,]*(?:\.\d+)?""")

    fun extractNumbers(text: String): List<Double> =
        NUMBER_RE.findAll(text)
            .mapNotNull { it.value.replace(",", "").toDoubleOrNull() }
            .toList()

    /**
     * Numbers present in [reply] that don't match any number in [allowedSources]
     * within tolerance. Empty list ⇒ fully grounded.
     */
    fun fabricated(
        reply: String,
        allowedSources: List<String>,
        absTolerance: Double = 1.0,
        relTolerance: Double = 0.02,
    ): List<Double> {
        val allowed = allowedSources.flatMap { extractNumbers(it) }
        if (allowed.isEmpty()) return extractNumbers(reply).distinct()
        return extractNumbers(reply).filter { n ->
            allowed.none { a ->
                val diff = kotlin.math.abs(n - a)
                diff <= absTolerance || (a != 0.0 && diff / kotlin.math.abs(a) <= relTolerance)
            }
        }.distinct()
    }

    fun isGrounded(reply: String, allowedSources: List<String>): Boolean =
        fabricated(reply, allowedSources).isEmpty()
}
