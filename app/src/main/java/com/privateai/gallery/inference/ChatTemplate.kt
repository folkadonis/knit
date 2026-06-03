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

/**
 * Gemma 3 chat template.
 *
 * Format:
 *   <bos><start_of_turn>system\n{system}<end_of_turn>\n
 *   <start_of_turn>user\n{content}<end_of_turn>\n
 *   <start_of_turn>model\n{response}<end_of_turn>\n
 *   ...
 *   <start_of_turn>model\n
 */
object GemmaChatTemplate : ChatTemplate {
    override val stopMarkers = listOf("<end_of_turn>", "<start_of_turn>")

    override fun build(systemPrompt: String, turns: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<bos><start_of_turn>system\n").append(systemPrompt).append("<end_of_turn>\n")
        turns.forEach { (role, content) ->
            val gemmaRole = if (role == "assistant") "model" else role
            sb.append("<start_of_turn>").append(gemmaRole).append("\n").append(content).append("<end_of_turn>\n")
        }
        sb.append("<start_of_turn>model\n")
        return sb.toString()
    }
}

/**
 * Phi-4 Mini chat template.
 *
 * Format:
 *   <|system|>\n{system}<|end|>\n
 *   <|user|>\n{content}<|end|>\n
 *   <|assistant|>\n{response}<|end|>\n
 *   ...
 *   <|assistant|>\n
 */
object Phi4ChatTemplate : ChatTemplate {
    override val stopMarkers = listOf("<|end|>", "<|user|>", "<|endoftext|>")

    override fun build(systemPrompt: String, turns: List<Pair<String, String>>): String {
        val sb = StringBuilder()
        sb.append("<|system|>\n").append(systemPrompt).append("<|end|>\n")
        turns.forEach { (role, content) ->
            val tag = if (role == "assistant") "<|assistant|>" else "<|user|>"
            sb.append(tag).append("\n").append(content).append("<|end|>\n")
        }
        sb.append("<|assistant|>\n")
        return sb.toString()
    }
}

/**
 * Mistral instruct template.
 *
 * Format (no separate system role — system text is folded into the first
 * instruction):
 *   <s>[INST] {system}\n\n{user} [/INST] {response}</s>[INST] {user} [/INST]
 */
object MistralChatTemplate : ChatTemplate {
    override val stopMarkers = listOf("</s>", "[INST]")

    override fun build(systemPrompt: String, turns: List<Pair<String, String>>): String {
        val sb = StringBuilder("<s>")
        var systemInjected = false
        turns.forEach { (role, content) ->
            if (role == "assistant") {
                sb.append(" ").append(content).append("</s>")
            } else {
                sb.append("[INST] ")
                if (!systemInjected && systemPrompt.isNotBlank()) {
                    sb.append(systemPrompt).append("\n\n")
                    systemInjected = true
                }
                sb.append(content).append(" [/INST]")
            }
        }
        return sb.toString()
    }
}

object ChatTemplates {
    /** Picks the template for the given model family, falling back to Qwen. */
    fun forFamily(family: String): ChatTemplate = when (family.lowercase()) {
        "llama" -> LlamaChatTemplate
        "qwen" -> QwenChatMlTemplate
        "gemma" -> GemmaChatTemplate
        "phi4" -> Phi4ChatTemplate
        "mistral" -> MistralChatTemplate
        else -> QwenChatMlTemplate
    }
}
