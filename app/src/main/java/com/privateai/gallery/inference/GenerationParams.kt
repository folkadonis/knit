package com.privateai.gallery.inference

/**
 * Sampling parameters applied per generation. Mirrors the knobs RunAnywhere
 * (and llama.cpp / LiteRT-LM) expose. Defaults are the common-sense balanced
 * set; the user can tune them in Settings → Generation.
 *
 * @param temperature  0 = deterministic (greedy). Higher = more random/creative.
 * @param topK         keep only the K most-likely tokens (0 = disabled).
 * @param topP         nucleus sampling — keep the smallest set of tokens whose
 *                     cumulative probability ≥ topP (1.0 = disabled).
 * @param maxTokens    hard cap on new tokens generated this turn.
 * @param repeatPenalty  >1.0 discourages repeating recent tokens (1.0 = off).
 */
data class GenerationParams(
    val temperature: Float = 0.7f,
    val topK: Int = 40,
    val topP: Float = 0.95f,
    // 512 is plenty for a chat reply and bounds worst-case latency on CPU: a
    // model that doesn't emit its end-of-turn token would otherwise ramble to
    // the cap (at ~10 tok/s, 2048 tokens ≈ 200s). Raise it in Settings if you
    // genuinely need long outputs.
    val maxTokens: Int = 512,
    val repeatPenalty: Float = 1.1f,
) {
    companion object {
        val DEFAULT = GenerationParams()

        // Bounds for the Settings sliders + validation.
        const val TEMP_MIN = 0.0f;  const val TEMP_MAX = 2.0f
        const val TOPK_MIN = 0;     const val TOPK_MAX = 100
        const val TOPP_MIN = 0.1f;  const val TOPP_MAX = 1.0f
        const val MAXTOK_MIN = 64;  const val MAXTOK_MAX = 4096
        const val PENALTY_MIN = 1.0f; const val PENALTY_MAX = 1.5f
    }
}
