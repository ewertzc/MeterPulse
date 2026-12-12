package com.meterpulse.app.domain.math

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GasConversionCalculatorTest {

    @Test
    fun `converts cubic meters to kWh using exact z and Hs formula`() {
        val kwh = GasConversionCalculator.convertM3ToKwh(
            volumeM3 = BigDecimal("100.000"),
            zFactor = BigDecimal("0.9500"),
            calorificValueHs = BigDecimal("11.200"),
        )
        assertEquals(BigDecimal("1064.000"), kwh)
    }

    @Test
    fun `applies HALF_UP rounding to scale 3 on high-precision gas conversion`() {
        // 12.345 * 0.9612 * 11.234 = 133.302801276 -> 133.303
        val kwh = GasConversionCalculator.convertM3ToKwh(
            volumeM3 = BigDecimal("12.345"),
            zFactor = BigDecimal("0.9612"),
            calorificValueHs = BigDecimal("11.234"),
        )
        assertEquals(BigDecimal("133.303"), kwh)

        // Exact .xxx5 midpoint: 0.500 * 0.5000 * 0.010 = 0.0025 -> HALF_UP rounds to 0.003 (not HALF_EVEN 0.002)
        val midpoint = GasConversionCalculator.convertM3ToKwh(
            volumeM3 = BigDecimal("0.500"),
            zFactor = BigDecimal("0.5000"),
            calorificValueHs = BigDecimal("0.010"),
        )
        assertEquals(BigDecimal("0.003"), midpoint)
    }

    @Test
    fun `zero gas volume converts to zero kWh`() {
        val kwh = GasConversionCalculator.convertM3ToKwh(
            volumeM3 = BigDecimal("0.000"),
            zFactor = BigDecimal("0.9500"),
            calorificValueHs = BigDecimal("11.200"),
        )
        assertEquals(BigDecimal("0.000"), kwh)
    }

    @Test
    fun `tryConvert returns null without exception when z or Hs is missing or non-positive`() {
        assertNull(
            GasConversionCalculator.tryConvertM3ToKwh(
                volumeM3 = BigDecimal("50.000"),
                zFactor = null,
                calorificValueHs = BigDecimal("11.200"),
            ),
        )
        assertNull(
            GasConversionCalculator.tryConvertM3ToKwh(
                volumeM3 = BigDecimal("50.000"),
                zFactor = BigDecimal("0.9500"),
                calorificValueHs = null,
            ),
        )
        assertNull(
            GasConversionCalculator.tryConvertM3ToKwh(
                volumeM3 = BigDecimal("50.000"),
                zFactor = BigDecimal.ZERO,
                calorificValueHs = BigDecimal("11.200"),
            ),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `strict convert rejects negative gas volume`() {
        GasConversionCalculator.convertM3ToKwh(
            volumeM3 = BigDecimal("-1.000"),
            zFactor = BigDecimal("0.9500"),
            calorificValueHs = BigDecimal("11.200"),
        )
    }
}
