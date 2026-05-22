package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import javax.inject.Inject

/**
 * Interim no-op backend so the Hilt graph compiles before the native llama.cpp
 * backend exists. Replaced by LlamaCppBackend (Task 6) once device-side inference
 * is wired. Reports no model loaded and refuses to generate.
 */
class StubInferenceBackend @Inject constructor() : InferenceBackend {
    override suspend fun load(modelPath: String, contextLength: Int) {
        throw UnsupportedOperationException("No inference backend wired yet (stub).")
    }

    override fun isLoaded(): Boolean = false

    override fun generate(prompt: String, maxTokens: Int): Flow<String> = flow {
        throw UnsupportedOperationException("No inference backend wired yet (stub).")
    }

    override suspend fun unload() {}
}
