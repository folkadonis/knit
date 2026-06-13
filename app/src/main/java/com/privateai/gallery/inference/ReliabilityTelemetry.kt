package com.privateai.gallery.inference

import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide counters for the reliability layer's interventions. Lets us
 * measure how often each safeguard actually fires (and surface it in a debug
 * panel). Cheap atomics; read via [snapshot].
 */
@Singleton
class ReliabilityTelemetry @Inject constructor() {
    /** Prompt was trimmed to fit the model's context window. */
    val contextTrims = AtomicInteger(0)
    /** A malformed tool-call JSON triggered a corrective retry. */
    val llmRetries = AtomicInteger(0)
    /** A repeated identical tool call was caught and the loop broken. */
    val dedupBreaks = AtomicInteger(0)
    /** A fabricated number was caught and the reply regenerated. */
    val groundingRegens = AtomicInteger(0)
    /** Turns executed as a deterministic playbook vs guarded autonomy. */
    val playbookRuns = AtomicInteger(0)
    val guardedRuns = AtomicInteger(0)

    fun snapshot(): Map<String, Int> = mapOf(
        "contextTrims" to contextTrims.get(),
        "llmRetries" to llmRetries.get(),
        "dedupBreaks" to dedupBreaks.get(),
        "groundingRegens" to groundingRegens.get(),
        "playbookRuns" to playbookRuns.get(),
        "guardedRuns" to guardedRuns.get(),
    )

    fun reset() {
        listOf(contextTrims, llmRetries, dedupBreaks, groundingRegens, playbookRuns, guardedRuns)
            .forEach { it.set(0) }
    }
}
