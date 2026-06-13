package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlin.test.assertFailsWith

class UnitConverterTest {
    @Test fun `converts volume`() {
        val r = UnitConverter.convert(240.0, "ml", "cup")
        assertThat(r.value).isWithin(1e-6).of(1.0)
    }

    @Test fun `accepts plural and full unit names`() {
        val r = UnitConverter.convert(2.0, "cups", "milliliters")
        assertThat(r.value).isWithin(1e-3).of(480.0)
    }

    @Test fun `converts weight`() {
        val r = UnitConverter.convert(1.0, "kg", "lb")
        assertThat(r.value).isWithin(1e-3).of(2.20462)
    }

    @Test fun `converts distance`() {
        val r = UnitConverter.convert(5.0, "km", "mi")
        assertThat(r.value).isWithin(1e-3).of(3.10686)
    }

    @Test fun `converts temperature special case`() {
        assertThat(UnitConverter.convert(0.0, "c", "f").value).isWithin(1e-6).of(32.0)
        assertThat(UnitConverter.convert(212.0, "f", "c").value).isWithin(1e-6).of(100.0)
        assertThat(UnitConverter.convert(0.0, "c", "k").value).isWithin(1e-6).of(273.15)
    }

    @Test fun `same unit returns same value`() {
        assertThat(UnitConverter.convert(7.0, "cup", "cup").value).isEqualTo(7.0)
    }

    @Test fun `rejects incompatible units`() {
        assertFailsWith<IllegalArgumentException> {
            UnitConverter.convert(1.0, "kg", "ml")
        }
    }
}
