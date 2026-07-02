package android.llama.cpp

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class LLamaAndroid {
    private val tag: String? = this::class.simpleName

    private val threadLocalState: ThreadLocal<State> = ThreadLocal.withInitial { State.Idle }

    private val runLoop: CoroutineDispatcher = Executors.newSingleThreadExecutor {
        thread(start = false, name = "Llm-RunLoop") {
            Log.d(tag, "Dedicated thread for native code: ${Thread.currentThread().name}")

            // No-op if called more than once.
            System.loadLibrary("llama-android")

            // Set llama log handler to Android
            log_to_android()
            backend_init(false)

            Log.d(tag, system_info())

            it.run()
        }.apply {
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, exception: Throwable ->
                Log.e(tag, "Unhandled exception", exception)
            }
        }
    }.asCoroutineDispatcher()

    // Actual context window used for the loaded model. Set by load().
    @Volatile private var nCtx: Int = 4096

    private external fun log_to_android()
    private external fun load_model(filename: String): Long
    private external fun free_model(model: Long)
    private external fun new_context(model: Long, nCtx: Int): Long
    private external fun free_context(context: Long)
    private external fun backend_init(numa: Boolean)
    private external fun backend_free()
    private external fun new_batch(nTokens: Int, embd: Int, nSeqMax: Int): Long
    private external fun free_batch(batch: Long)
    private external fun new_sampler(model: Long, temperature: Float, topK: Int, topP: Float, repeatPenalty: Float, grammar: String): Long
    private external fun free_sampler(sampler: Long)
    private external fun bench_model(
        context: Long,
        model: Long,
        batch: Long,
        pp: Int,
        tg: Int,
        pl: Int,
        nr: Int
    ): String

    private external fun system_info(): String

    private external fun completion_init(
        context: Long,
        batch: Long,
        text: String,
        nLen: Int
    ): Int

    private external fun completion_loop(
        context: Long,
        batch: Long,
        sampler: Long,
        nLen: Int,
        ncur: IntVar
    ): String?

    private external fun kv_cache_clear(context: Long)

    suspend fun bench(pp: Int, tg: Int, pl: Int, nr: Int = 1): String {
        return withContext(runLoop) {
            when (val state = threadLocalState.get()) {
                is State.Loaded -> {
                    Log.d(tag, "bench(): $state")
                    bench_model(state.context, state.model, state.batch, pp, tg, pl, nr)
                }

                else -> throw IllegalStateException("No model loaded")
            }
        }
    }

    suspend fun load(pathToModel: String, contextLength: Int = 4096) {
        withContext(runLoop) {
            when (threadLocalState.get()) {
                is State.Idle -> {
                    // Cap at 8192: larger values balloon KV-cache RAM on mobile devices.
                    val effectiveCtx = contextLength.coerceIn(512, 8192)
                    nCtx = effectiveCtx

                    val model = load_model(pathToModel)
                    if (model == 0L)  throw IllegalStateException("load_model() failed")

                    val context = new_context(model, effectiveCtx)
                    if (context == 0L) throw IllegalStateException("new_context() failed")

                    val batch = new_batch(effectiveCtx, 0, 1)
                    if (batch == 0L) throw IllegalStateException("new_batch() failed")

                    // Sampler is created per-turn in send() from the user's
                    // generation params, so it isn't part of the loaded state.
                    Log.i(tag, "Loaded model $pathToModel")
                    threadLocalState.set(State.Loaded(model, context, batch))
                }
                else -> throw IllegalStateException("Model already loaded")
            }
        }
    }

    fun send(
        message: String,
        temperature: Float = 0.7f,
        topK: Int = 40,
        topP: Float = 0.95f,
        repeatPenalty: Float = 1.1f,
        maxTokens: Int = 2048,
        // Optional GBNF grammar to constrain output (e.g. force valid JSON). Empty
        // = unconstrained (the default). Live callers don't pass one yet; enabling
        // it needs on-device validation.
        grammar: String = "",
    ): Flow<String> = flow {
        when (val state = threadLocalState.get()) {
            is State.Loaded -> {
                // Build a fresh sampler from this turn's params (cheap; also
                // resets the repeat-penalty window per turn, which is correct).
                val sampler = new_sampler(state.model, temperature, topK, topP, repeatPenalty, grammar)
                if (sampler == 0L) throw IllegalStateException("new_sampler() failed")
                try {
                    // completion_init evaluates the prompt and returns its token count.
                    val nPrompt = completion_init(state.context, state.batch, message, maxTokens)
                    // Generate up to maxTokens NEW tokens beyond the prompt, clamped to
                    // the context so we never overrun the KV cache.
                    val nEnd = minOf(nPrompt + maxTokens, nCtx - 1)
                    val ncur = IntVar(nPrompt)
                    while (ncur.value < nEnd) {
                        val str = completion_loop(state.context, state.batch, sampler, nEnd, ncur)
                        if (str == null) break
                        emit(str)
                    }
                    // Deliberately NOT clearing the KV cache here: it holds this
                    // turn's prompt+reply, and the next completion_init reuses the
                    // common prefix — multi-turn chat and tool-loop iterations
                    // only decode their new suffix instead of the whole prompt.
                    // clearKv() wipes it when a chat session actually changes.
                } finally {
                    free_sampler(sampler)
                }
            }
            else -> {}
        }
    }.flowOn(runLoop)

    /**
     * Clears the KV cache (and the native prefix tracker) so the next
     * completion starts from an empty context. Call when the chat session
     * changes; within a session the cache is kept for prefix reuse.
     */
    suspend fun clearKv() {
        withContext(runLoop) {
            when (val state = threadLocalState.get()) {
                is State.Loaded -> kv_cache_clear(state.context)
                else -> {}
            }
        }
    }

    /**
     * Unloads the model and frees resources.
     *
     * This is a no-op if there's no model loaded.
     */
    suspend fun unload() {
        withContext(runLoop) {
            when (val state = threadLocalState.get()) {
                is State.Loaded -> {
                    free_context(state.context)
                    free_model(state.model)
                    free_batch(state.batch)

                    threadLocalState.set(State.Idle)
                }
                else -> {}
            }
        }
    }

    companion object {
        private class IntVar(value: Int) {
            @Volatile
            var value: Int = value
                private set

            fun inc() {
                synchronized(this) {
                    value += 1
                }
            }
        }

        private sealed interface State {
            data object Idle: State
            data class Loaded(val model: Long, val context: Long, val batch: Long): State
        }

        // Enforce only one instance of Llm.
        private val _instance: LLamaAndroid = LLamaAndroid()

        fun instance(): LLamaAndroid = _instance
    }
}
