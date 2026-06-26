package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.ReliabilityTelemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/**
 * Backs Settings → Debug: surfaces the reliability layer's intervention
 * counters so you can see how often each safeguard actually fires. The counters
 * are process-wide atomics ([ReliabilityTelemetry]); this VM reads snapshots on
 * demand (cheap, pull-based — no observers needed).
 */
@HiltViewModel
class DebugViewModel @Inject constructor(
    private val telemetry: ReliabilityTelemetry,
    private val backend: InferenceBackend,
) : ViewModel() {

    private val _counters = MutableStateFlow(telemetry.snapshot())
    val counters: StateFlow<Map<String, Int>> = _counters.asStateFlow()

    private val _accelerator = MutableStateFlow(backend.activeAccelerator())
    /** Accelerator the loaded model runs on (GPU / CPU / …); "" when none. */
    val accelerator: StateFlow<String> = _accelerator.asStateFlow()

    /** Re-reads the live counters and active accelerator. */
    fun refresh() {
        _counters.value = telemetry.snapshot()
        _accelerator.value = backend.activeAccelerator()
    }

    /** Zeroes all counters (e.g. before a measured test run). */
    fun reset() {
        telemetry.reset()
        refresh()
    }

    /** Human-readable label + one-line meaning for each counter key. */
    companion object {
        val LABELS: List<Triple<String, String, String>> = listOf(
            Triple("playbookRuns", "Playbook runs", "Turns executed as a deterministic playbook"),
            Triple("guardedRuns", "Guarded runs", "Turns executed as guarded autonomy"),
            Triple("contextTrims", "Context trims", "Prompt trimmed to fit the context window"),
            Triple("llmRetries", "Tool-JSON retries", "Malformed tool-call JSON corrected via retry"),
            Triple("dedupBreaks", "Dedup breaks", "Repeated identical tool call caught, loop broken"),
            Triple("groundingRegens", "Grounding regens", "Fabricated number caught, reply regenerated"),
        )
    }
}
