package com.privateai.gallery.inference

/**
 * Per-model-family prompt format and end-of-turn markers.
 *
 * The vendored llama.cpp wrapper does not apply chat templates, so we build
 * the raw text ourselves. Different model families use different special
 * tokens; feeding a Qwen-formatted prompt to a Llama-3 model produces garbage.
 *
 * Stop markers are surfaced separately so the backend can halt generation as
 * soon as the model emits the family's end-of-turn token.
 */
interface ChatTemplate {
    fun build(systemPrompt: String, turns: List<Pair<String, String>>): String
    val stopMarkers: List<String>
}

/**
 * Qwen ChatML. Used by Qwen2.5-* models.
 *
 * Format:
 *   <|im_start|>system\n{system}<|im_end|>\n
 *   <|im_start|>user\n{content}<|im_end|>\n
 *   <|im_start|>assistant\n
 */
object QwenChatMlTemplate : ChatTemplate {
    override val stopMarkers = listOf("<|im_end|>", "<|im_start|>", "<|endoftext|>")

    override fun build(systemPrompt: String, turns: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
        turns.forEach { (role, content) ->
            sb.append("<|im_start|>").append(role).append("\n").append(content).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>assistant\n")
        return sb.toString()
    }
}

/**
 * Llama-3 / Llama-3.2 chat template.
 *
 * Format:
 *   <|begin_of_text|><|start_header_id|>system<|end_header_id|>\n\n{system}<|eot_id|>
 *   <|start_header_id|>{role}<|end_header_id|>\n\n{content}<|eot_id|>
 *   <|start_header_id|>assistant<|end_header_id|>\n\n
 *
 * (BOS is fine to include even though tokenizers add one — GGUF set-ups vary;
 * worst case it produces a redundant leading token, not bad output.)
 */
object LlamaChatTemplate : ChatTemplate {
    override val stopMarkers = listOf("<|eot_id|>", "<|end_of_text|>", "<|start_header_id|>")

    override fun build(systemPrompt: String, turns: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<|begin_of_text|>")
        sb.append("<|start_header_id|>system<|end_header_id|>\n\n")
            .append(systemPrompt).append("<|eot_id|>")
        turns.forEach { (role, content) ->
            sb.append("<|start_header_id|>").append(role).append("<|end_header_id|>\n\n")
                .append(content).append("<|eot_id|>")
        }
        sb.append("<|start_header_id|>assistant<|end_header_id|>\n\n")
        return sb.toString()
    }
}

object ChatTemplates {
    /** Picks the template for the given model family, falling back to Qwen. */
    fun forFamily(family: String): ChatTemplate = when (family.lowercase()) {
        "llama" -> LlamaChatTemplate
        "qwen" -> QwenChatMlTemplate
        else -> QwenChatMlTemplate
    }
}
