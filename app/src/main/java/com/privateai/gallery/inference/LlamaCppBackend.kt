package com.privateai.gallery.inference

import android.llama.cpp.LLamaAndroid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transformWhile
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
 *      NOTE: the wrapper does not apply a chat template and does not stop at
 *      special tokens, so it streams ChatML markers like "<|im_end|>" as plain
 *      text and keeps generating past the model's intended turn end. We stop at
 *      the first such marker and strip it (see [STOP_MARKERS]); returning false
 *      from transformWhile also cancels the native loop early. take(maxTokens)
 *      is a hard upper bound.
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

    override fun generate(prompt: String, maxTokens: Int): Flow<String> {
        val acc = StringBuilder()
        var emitted = 0
        var hitStop = false
        return engine.send(prompt)
            .take(maxTokens)
            .transformWhile { token ->
                acc.append(token)
                val text = acc.toString()
                val cut = STOP_MARKERS.mapNotNull { m -> text.indexOf(m).takeIf { it >= 0 } }.minOrNull()
                if (cut != null) {
                    if (cut > emitted) emit(text.substring(emitted, cut))
                    emitted = cut
                    hitStop = true
                    false // stop generating: model reached its turn end
                } else {
                    // Hold back a trailing fragment that could be the start of a
                    // stop marker, so partial markers never flash in the UI.
                    val safe = text.length - longestPartialStopSuffix(text)
                    if (safe > emitted) {
                        emit(text.substring(emitted, safe))
                        emitted = safe
                    }
                    true
                }
            }
            .onCompletion {
                // Generation ended at the token cap (no stop marker seen): flush
                // whatever clean text we were holding back.
                if (!hitStop && acc.length > emitted) emit(acc.substring(emitted))
            }
    }

    override suspend fun unload() {
        if (loaded) {
            engine.unload()
            loaded = false
        }
    }

    /** Longest suffix of [text] that is a prefix of any stop marker (0 if none). */
    private fun longestPartialStopSuffix(text: String): Int {
        var max = 0
        for (marker in STOP_MARKERS) {
            val limit = minOf(marker.length - 1, text.length)
            for (k in limit downTo 1) {
                if (text.regionMatches(text.length - k, marker, 0, k)) {
                    if (k > max) max = k
                    break
                }
            }
        }
        return max
    }

    private companion object {
        val STOP_MARKERS = listOf("<|im_end|>", "<|im_start|>", "<|endoftext|>")
    }
}
