package com.privateai.gallery.ui

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.inference.GenerationParams
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.ReliabilityTelemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test

class DebugViewModelTest {

    /** Backend stub reporting a fixed accelerator. */
    private fun backend(accel: String = "GPU") = object : InferenceBackend {
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(prompt: String, params: GenerationParams, stopMarkers: List<String>): Flow<String> = emptyFlow()
        override suspend fun unload() {}
        override fun activeAccelerator() = accel
    }

    @Test
    fun `refresh reflects live counter changes`() {
        val telemetry = ReliabilityTelemetry()
        val vm = DebugViewModel(telemetry, backend())
        assertThat(vm.counters.value["playbookRuns"]).isEqualTo(0)

        telemetry.playbookRuns.incrementAndGet()
        telemetry.groundingRegens.incrementAndGet()
        vm.refresh()

        assertThat(vm.counters.value["playbookRuns"]).isEqualTo(1)
        assertThat(vm.counters.value["groundingRegens"]).isEqualTo(1)
    }

    @Test
    fun `accelerator is exposed from the backend`() {
        val vm = DebugViewModel(ReliabilityTelemetry(), backend("CPU"))
        assertThat(vm.accelerator.value).isEqualTo("CPU")
    }

    @Test
    fun `reset zeroes the counters`() {
        val telemetry = ReliabilityTelemetry()
        telemetry.dedupBreaks.incrementAndGet()
        val vm = DebugViewModel(telemetry, backend())
        vm.reset()
        assertThat(vm.counters.value.values.all { it == 0 }).isTrue()
    }

    @Test
    fun `every labeled key exists in the snapshot`() {
        val snapshot = ReliabilityTelemetry().snapshot()
        DebugViewModel.LABELS.forEach { (key, _, _) ->
            assertThat(snapshot).containsKey(key)
        }
    }
}
