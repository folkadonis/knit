package ai.mlc.mlcllm

// Stub — replace mlc4j/ with the real output of `mlc_llm package`.
class MLCEngine {
    val chat = Chat()

    fun reload(modelPath: String, modelLib: String) {
        throw UnsupportedOperationException(
            "mlc4j stub: build the real mlc4j with `mlc_llm package` and replace the mlc4j/ folder."
        )
    }

    fun unload() {}
    fun reset() {}

    inner class Chat {
        val completions = Completions()
    }

    inner class Completions {
        fun create(
            messages: List<OpenAIProtocol.ChatCompletionMessage>,
            stream_options: OpenAIProtocol.StreamOptions? = null,
        ): Iterable<OpenAIProtocol.ChatCompletionResponse> = emptyList()
    }
}
