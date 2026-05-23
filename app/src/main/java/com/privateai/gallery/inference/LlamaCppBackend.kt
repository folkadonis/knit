package com.privateai.gallery.inference

import android.llama.cpp.LLamaAndroid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Native llama.cpp inference backend.
 *
 * Delegates to the vendored [LLamaAndroid] JNI wrapper (module `:llama`,
 * native lib `llama-android`). That wrapper runs all native calls on a single
 * dedicated thread and manages the model/context/batch/sampler handles.
 *
 * API mapping (wrapper -> our interface):
 *  - LLamaAndroid.instance()        -> singleton accessor
 *  - suspend load(pathToModel)      -> load(modelPath, contextLength)
 *      NOTE: the wrapper does not accept a context length; [contextLength] is
 *      currently ignored. The wrapper uses a fixed context/batch internally.
 *  - send(message): Flow<String>    -> generate(prompt, maxTokens)
 *      NOTE: the wrapper caps generation internally (nlen=64). We additionally
 *      apply take(maxTokens) so callers cannot over-collect.
 *  - suspend unload()               -> unload()
 */
@Singleton
class LlamaCppBackend @Inject constructor() : InferenceBackend {
    private val engine = LLamaAndroid.instance()

    @Volatile
    private var loaded = false

    override suspend fun load(modelPath: String, contextLength: Int) {
        engine.load(modelPath)
        loaded = true
    }

    override fun isLoaded(): Boolean = loaded

    override fun generate(prompt: String, maxTokens: Int): Flow<String> = flow {
        engine.send(prompt).take(maxTokens).collect { token -> emit(token) }
    }

    override suspend fun unload() {
        if (loaded) {
            engine.unload()
            loaded = false
        }
    }
}
