package com.privateai.gallery.ui

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.inference.ReliabilityTelemetry
import kotlin.test.Test

class DebugViewModelTest {

    @Test
    fun `refresh reflects live counter changes`() {
        val telemetry = ReliabilityTelemetry()
        val vm = DebugViewModel(telemetry)
        assertThat(vm.counters.value["playbookRuns"]).isEqualTo(0)

        telemetry.playbookRuns.incrementAndGet()
        telemetry.groundingRegens.incrementAndGet()
        vm.refresh()

        assertThat(vm.counters.value["playbookRuns"]).isEqualTo(1)
        assertThat(vm.counters.value["groundingRegens"]).isEqualTo(1)
    }

    @Test
    fun `reset zeroes the counters`() {
        val telemetry = ReliabilityTelemetry()
        telemetry.dedupBreaks.incrementAndGet()
        val vm = DebugViewModel(telemetry)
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
