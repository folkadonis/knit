package com.privateai.gallery.inference

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Thin process-wide holder for the currently loaded model's family. Lets
 * [com.privateai.gallery.ui.chat.ChatViewModel] pick the right [ChatTemplate]
 * without needing a direct dependency on whoever owns the model.
 *
 * Written by [com.privateai.gallery.ui.MainViewModel] on successful load,
 * read on every send. Defaulted to "qwen" so the first-load path is safe
 * even if the writer hasn't run yet.
 */
@Singleton
class LoadedModelState @Inject constructor() {
    @Volatile
    var family: String = "qwen"

    /** The loaded model's effective context window in tokens. Used by the
     *  ContextBudgeter to trim prompts. Set by MainViewModel on load. */
    @Volatile
    var contextTokens: Int = 4096
}
