package com.privateai.gallery.inference

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * LiteRT-LM backend — runs Google's .task / .litertlm models with GPU
 * acceleration on Mali/Adreno phones. Mirrors the Google AI Edge Gallery
 * helper's init + send pattern (sendMessageAsync with a MessageCallback).
 *
 * The Conversation API applies the model's chat template internally, so
 * generate() must receive the bare user text — we strip the ChatTemplate
 * markers that the rest of the app adds for the llama.cpp backend.
 */
@Singleton
class LiteRtLmBackend @Inject constructor(
    @ApplicationContext private val context: Context,
) : InferenceBackend {

    private var engine: Engine? = null
    private var conversation: Conversation? = null
    @Volatile private var loaded = false
    // Which backend actually initialized — "GPU" or "CPU". LiteRT silently falls
    // back to CPU for quants without a GPU kernel; CPU prefill is far slower, so
    // we surface this (Debug panel) to explain a sluggish "GPU" model.
    @Volatile private var accelerator = ""
    // We pull the system prompt out of each templated prompt and feed it to
    // Conversation's systemInstruction. If a later turn carries a different
    // system prompt (e.g. tool addendum added on agent switch), recreate the
    // Conversation so the new instructions actually reach the model.
    private var cachedSystemPrompt: String = ""
    // The Conversation's sampler is fixed at creation, so we also recreate it
    // when the user's sampling params change.
    private var cachedParams: GenerationParams? = null
    // Stored so generate() can guard against prompts that would overflow the
    // KV cache and trigger a native crash inside LiteRT-LM.
    private var maxContextTokens: Int = 4096
    // Vision (VLM) support: set before load() for image-capable models, and an
    // image queued by the UI to attach to the next message.
    @Volatile var visionEnabled: Boolean = false
    @Volatile var pendingImage: ByteArray? = null

    override suspend fun load(modelPath: String, contextLength: Int) {
        withContext(Dispatchers.IO) {
            if (loaded) doUnload()
            // Try GPU first for the speedup, fall back to CPU if the model's
            // quantization (e.g. q8) doesn't have a GPU kernel. Without this
            // fallback, q8 .task files fail with an opaque "internal error".
            val e = tryInit(modelPath, contextLength, Backend.GPU(), "GPU")?.also { accelerator = "GPU" }
                ?: tryInit(modelPath, contextLength, Backend.CPU(), "CPU")?.also { accelerator = "CPU" }
                ?: throw IllegalStateException("LiteRT-LM: both GPU and CPU init failed")
            engine = e
            maxContextTokens = contextLength.coerceAtLeast(1024)
            // Conversation is created lazily in generate() once we know the
            // system prompt — it can't be changed after creation, so building
            // it with an empty system would lose tool definitions.
            conversation = null
            cachedSystemPrompt = ""
            loaded = true
        }
    }

    private fun tryInit(
        modelPath: String,
        contextLength: Int,
        backendChoice: Backend,
        label: String,
    ): Engine? = try {
        val cfg = EngineConfig(
            modelPath = modelPath,
            backend = backendChoice,
            // Vision runs on the same backend as text for the spike; maxNumImages=1
            // is plenty for "what's in this picture?". Null when not a VLM.
            visionBackend = if (visionEnabled) backendChoice else null,
            maxNumImages = if (visionEnabled) 1 else null,
            maxNumTokens = contextLength.coerceAtLeast(1024),
        )
        val e = Engine(cfg)
        e.initialize()
        Log.i(TAG, "LiteRT-LM loaded on $label backend")
        e
    } catch (t: Throwable) {
        Log.w(TAG, "LiteRT-LM $label init failed: ${t.message}")
        null
    }

    override fun isLoaded(): Boolean = loaded

    override fun activeAccelerator(): String = if (loaded) accelerator else ""

    override fun generate(
        prompt: String,
        params: GenerationParams,
        stopMarkers: List<String>,
    ): Flow<String> = callbackFlow {
        val e = engine
        if (e == null) {
            close(IllegalStateException("LiteRT-LM: no model loaded"))
            return@callbackFlow
        }
        val system = extractSystem(prompt)
        val userText = extractLastUserTurn(prompt)

        // Guard: LiteRT-LM hard-crashes natively (SIGSEGV) when prefill
        // overflows the KV cache. Rough char→token estimate (4 chars/token)
        // catches the obvious wins like "agent system prompt is bigger than
        // the model's whole context window". We reserve 25% of the window
        // for the assistant's reply.
        val estTokens = ContextBudgeter.estimateTokens(system) + ContextBudgeter.estimateTokens(userText)
        val budget = (maxContextTokens * 0.75).toInt()
        if (estTokens > budget) {
            val msg = "This model's context window (${maxContextTokens} tokens) is too small for this agent." +
                " The agent's instructions alone need roughly ${estTokens} tokens." +
                " Try a larger-context model — Phi-4 Mini 4K ctx, Qwen2.5 1.5B 4K ctx, or any of the GGUF models (32K+ context)."
            trySend(msg)
            close()
            return@callbackFlow
        }

        // Re-create the Conversation when the system prompt OR sampling params
        // change (the sampler is fixed at creation). The first call after
        // load() always recreates (conversation is null).
        val needsNew = conversation == null || system != cachedSystemPrompt || params != cachedParams
        if (needsNew) {
            try { conversation?.close() } catch (_: Throwable) {}
            conversation = e.createConversation(
                ConversationConfig(
                    samplerConfig = SamplerConfig(
                        topK = params.topK,
                        topP = params.topP.toDouble(),
                        temperature = params.temperature.toDouble(),
                    ),
                    systemInstruction = if (system.isNotEmpty())
                        Contents.of(listOf(Content.Text(system))) else null,
                )
            )
            cachedSystemPrompt = system
            cachedParams = params
            Log.i(TAG, "Conversation recreated (system ${system.length} chars, temp ${params.temperature})")
        }
        val conv = conversation!!
        // Enforce maxTokens here — unlike llama.cpp, the LiteRT Conversation API
        // has no per-response token limit, so a model that doesn't stop would
        // ramble until the whole context fills (very slow). Bound it by output
        // size (~4 chars/token) and cancel once exceeded.
        val charBudget = params.maxTokens * 4
        var emittedChars = 0
        val callback = object : MessageCallback {
            override fun onMessage(message: Message) {
                val text = message.toString()
                if (text.isNotEmpty()) {
                    trySend(text)
                    emittedChars += text.length
                    if (emittedChars >= charBudget) {
                        try { conv.cancelProcess() } catch (_: Throwable) {}
                        close()
                    }
                }
            }

            override fun onDone() {
                close()
            }

            override fun onError(throwable: Throwable) {
                Log.e(TAG, "inference error", throwable)
                close(throwable)
            }
        }
        // Attach a queued image (VLM) ahead of the text — image first so the
        // model grounds the question on it. Consumed once, then cleared.
        val image = pendingImage
        pendingImage = null
        val contents = if (image != null) {
            Contents.of(listOf(Content.ImageBytes(image), Content.Text(userText)))
        } else {
            Contents.of(listOf(Content.Text(userText)))
        }
        try {
            conv.sendMessageAsync(contents, callback, emptyMap())
        } catch (t: Throwable) {
            close(t)
            return@callbackFlow
        }
        awaitClose {
            try { conv.cancelProcess() } catch (_: Throwable) {}
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun resetSession() {
        // Drop the Conversation (and its KV cache) so the next generate() builds
        // a brand-new one — no history from the previous chat carries over. The
        // engine/model stay loaded; only the conversation is discarded.
        withContext(Dispatchers.IO) {
            try { conversation?.close() } catch (_: Throwable) {}
            conversation = null
            cachedSystemPrompt = ""
            cachedParams = null
            pendingImage = null
        }
    }

    override suspend fun unload() {
        withContext(Dispatchers.IO) { doUnload() }
    }

    private fun doUnload() {
        try { conversation?.close() } catch (_: Throwable) {}
        try { engine?.close() } catch (_: Throwable) {}
        conversation = null
        engine = null
        loaded = false
        accelerator = ""
    }

    /** Pulls the last user message out of a prompt the PromptBuilder may have
     *  formatted with ChatML / Llama / Gemma / Phi-4 templates. LiteRT-LM
     *  applies its own template, so we must feed it the bare text. */
    private fun extractLastUserTurn(prompt: String): String {
        val markers = listOf(
            "<|im_start|>user\n" to "<|im_end|>",
            "<|start_header_id|>user<|end_header_id|>\n\n" to "<|eot_id|>",
            "<start_of_turn>user\n" to "<end_of_turn>",
            "<|user|>\n" to "<|end|>",
        )
        for ((open, close) in markers) {
            val start = prompt.lastIndexOf(open)
            if (start < 0) continue
            val from = start + open.length
            val end = prompt.indexOf(close, from)
            if (end > from) return prompt.substring(from, end).trim()
        }
        return prompt
    }

    /** Pulls the system prompt out of a templated chat prompt. Falls back to
     *  empty if none is present (e.g. for legacy agents without instructions). */
    private fun extractSystem(prompt: String): String {
        val markers = listOf(
            "<|im_start|>system\n" to "<|im_end|>",
            "<|start_header_id|>system<|end_header_id|>\n\n" to "<|eot_id|>",
            "<start_of_turn>system\n" to "<end_of_turn>",
            "<|system|>\n" to "<|end|>",
        )
        for ((open, close) in markers) {
            val start = prompt.indexOf(open)
            if (start < 0) continue
            val from = start + open.length
            val end = prompt.indexOf(close, from)
            if (end > from) return prompt.substring(from, end).trim()
        }
        return ""
    }

    private companion object {
        const val TAG = "LiteRtLmBackend"
    }
}
