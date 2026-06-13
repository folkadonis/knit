package com.privateai.gallery.inference

// NOTE: the <|role|> delimiters are a placeholder chat format. When wiring a specific
// model in a later task, replace with that model's actual chat template (Llama, Gemma,
// Qwen, Phi each differ).
object PromptBuilder {
    fun build(
        systemPrompt: String,
        vars: Map<String, String>,
        history: List<Pair<String, String>>, // (role, content) in chronological order
        userMessage: String,
    ): String {
        val resolvedSystem = vars.entries.fold(systemPrompt) { acc, (k, v) ->
            acc.replace("{{$k}}", v)
        }
        val sb = StringBuilder()
        sb.append("<|system|>\n").append(resolvedSystem).append("\n")
        history.forEach { (role, content) -> sb.append("<|$role|>\n").append(content).append("\n") }
        sb.append("<|user|>\n").append(userMessage).append("\n<|assistant|>\n")
        return sb.toString()
    }
}
