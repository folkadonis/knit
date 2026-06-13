package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlin.test.assertFailsWith

class CalculatorTest {
    @Test fun `evaluates basic arithmetic`() {
        assertThat(Calculator.evaluate("2 + 3")).isEqualTo(5.0)
        assertThat(Calculator.evaluate("10 - 4 * 2")).isEqualTo(2.0)
        assertThat(Calculator.evaluate("(10 - 4) * 2")).isEqualTo(12.0)
    }

    @Test fun `handles division and decimals`() {
        assertThat(Calculator.evaluate("7.5 / 2.5")).isEqualTo(3.0)
        assertThat(Calculator.evaluate("1 / 3")).isWithin(1e-9).of(0.3333333333333333)
    }

    @Test fun `supports exponent and unary minus`() {
        assertThat(Calculator.evaluate("2 ^ 10")).isEqualTo(1024.0)
        assertThat(Calculator.evaluate("-5 + 3")).isEqualTo(-2.0)
        assertThat(Calculator.evaluate("3 * -2")).isEqualTo(-6.0)
    }

    @Test fun `knows pi and e`() {
        assertThat(Calculator.evaluate("pi")).isWithin(1e-9).of(Math.PI)
        assertThat(Calculator.evaluate("e * 2")).isWithin(1e-9).of(Math.E * 2)
    }

    @Test fun `rejects malformed expressions`() {
        assertFailsWith<IllegalArgumentException> { Calculator.evaluate("2 + foo") }
        assertFailsWith<IllegalArgumentException> { Calculator.evaluate("(1 + 2") }
    }
}
