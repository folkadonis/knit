package com.privateai.gallery.inference

import ai.mlc.mlcllm.MLCEngine
import ai.mlc.mlcllm.OpenAIProtocol
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MlcLlmBackend @Inject constructor(
    @ApplicationContext private val context: Context,
) : InferenceBackend {

    private val engine = MLCEngine()
    @Volatile private var loaded = false
    private var loadedModelLib = ""

    // modelPath is the model DIRECTORY (contains params_shard_*.bin, mlc-chat-config.json, etc.)
    // contextLength is ignored — MLC manages context internally
    override suspend fun load(modelPath: String, contextLength: Int) {
        withContext(Dispatchers.IO) {
            if (loaded) engine.unload()
            // modelLib is encoded in the path as a suffix after '|' (see MainViewModel.fileFor)
            val parts = modelPath.split("|", limit = 2)
            val path = parts[0]
            val lib = if (parts.size > 1) parts[1] else ""
            engine.reload(path, lib)
            loadedModelLib = lib
            loaded = true
        }
    }

    override fun isLoaded(): Boolean = loaded

    override fun generate(
        prompt: String,
        params: GenerationParams,
        stopMarkers: List<String>,
    ): Flow<String> = flow {
        val messages = listOf(
            OpenAIProtocol.ChatCompletionMessage(
                role = OpenAIProtocol.ChatCompletionRole.user,
                content = OpenAIProtocol.ChatCompletionMessageContent(text = prompt),
            )
        )
        val responses = withContext(Dispatchers.IO) {
            engine.chat.completions.create(
                messages = messages,
                stream_options = OpenAIProtocol.StreamOptions(include_usage = false),
            )
        }
        for (response in responses) {
            for (choice in response.choices) {
                val text = choice.delta?.asText()
                if (!text.isNullOrEmpty()) emit(text)
            }
        }
    }

    override suspend fun unload() {
        withContext(Dispatchers.IO) { engine.unload() }
        loaded = false
    }
}
