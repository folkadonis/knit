package com.privateai.gallery.gmail

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Modal consent point for "send draft" calls from the model.
 *
 * The gmail.send_draft tool calls [requestApproval], which suspends until the
 * UI (observing [pending]) calls [approve] or [deny]. This guarantees nothing
 * ever lands in someone's outbox without a deliberate human tap, even if the
 * model decides to chain-call tools.
 */
@Singleton
class SendConsentGate @Inject constructor() {

    data class Pending(
        val draftId: String,
        val to: String,
        val subject: String,
        val body: String,
        internal val deferred: CompletableDeferred<Boolean>,
    )

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()

    /** Suspends until the user taps Send (true) or Cancel (false). If a prior
     *  request is somehow still open we deny it before posting the new one —
     *  the UI is single-modal. */
    suspend fun requestApproval(
        draftId: String,
        to: String,
        subject: String,
        body: String,
    ): Boolean {
        _pending.value?.deferred?.complete(false)
        val deferred = CompletableDeferred<Boolean>()
        _pending.value = Pending(draftId, to, subject, body, deferred)
        return try {
            deferred.await()
        } finally {
            // Only clear if it's still the same Pending (a newer request
            // would have already replaced it).
            _pending.value?.takeIf { it.deferred === deferred }?.let { _pending.value = null }
        }
    }

    fun approve() {
        _pending.value?.deferred?.complete(true)
    }

    fun deny() {
        _pending.value?.deferred?.complete(false)
    }
}
