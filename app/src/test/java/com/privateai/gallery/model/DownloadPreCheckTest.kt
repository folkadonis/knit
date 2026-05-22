package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class DownloadPreCheckTest {
    @Test fun `blocks when free space below size times 1_2`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 1_100_000_000,
            onWifi = true, wifiOnly = true,
        )
        assertThat(r).isInstanceOf(DownloadPreCheck.Result.InsufficientStorage::class.java)
    }

    @Test fun `allows when free space at least size times 1_2`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 1_300_000_000,
            onWifi = true, wifiOnly = true,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.Allowed)
    }

    @Test fun `allows at exact boundary where free equals needed`() {
        // needed = 1_000_000_000 * 1.2 = 1_200_000_000; free == needed must be allowed (pins < not <=)
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 1_200_000_000,
            onWifi = true, wifiOnly = true,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.Allowed)
    }

    @Test fun `blocks on mobile data when wifi-only enabled`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 5_000_000_000,
            onWifi = false, wifiOnly = true,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.WaitingForWifi)
    }

    @Test fun `allows on mobile data when wifi-only disabled`() {
        val r = DownloadPreCheck.evaluate(
            fileSizeBytes = 1_000_000_000, freeBytes = 5_000_000_000,
            onWifi = false, wifiOnly = false,
        )
        assertThat(r).isEqualTo(DownloadPreCheck.Result.Allowed)
    }
}
