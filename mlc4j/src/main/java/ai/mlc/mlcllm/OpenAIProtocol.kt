package ai.mlc.mlcllm

// Stub that mirrors the real OpenAIProtocol from mlc4j.
// Replace this module with the real mlc4j once you run `mlc_llm package`.
object OpenAIProtocol {
    enum class ChatCompletionRole { system, user, assistant }

    data class ChatCompletionMessageContent(val text: String?) {
        fun asText(): String = text ?: ""
    }

    data class ChatCompletionMessage(
        val role: ChatCompletionRole,
        val content: ChatCompletionMessageContent? = null,
    )

    data class StreamOptions(val include_usage: Boolean = false)

    data class ChatCompletionResponseChoice(
        val delta: ChatCompletionMessageContent? = null,
    )

    data class ChatCompletionResponse(
        val choices: List<ChatCompletionResponseChoice> = emptyList(),
    )
}
