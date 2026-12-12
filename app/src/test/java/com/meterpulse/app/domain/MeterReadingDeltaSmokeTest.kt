package com.meterpulse.app.domain

import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class MeterReadingDeltaSmokeTest {

    @Test
    fun `computes delta with exact BigDecimal scale 3`() {
        val delta = MeterReadingDeltaSmoke.computeNonNegativeDelta(
            previousReading = BigDecimal("12450.125"),
            currentReading = BigDecimal("12583.500"),
        )
        assertEquals(BigDecimal("133.375"), delta)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects decreasing reading without explicit rollover`() {
        MeterReadingDeltaSmoke.computeNonNegativeDelta(
            previousReading = BigDecimal("500.000"),
            currentReading = BigDecimal("499.900"),
        )
    }

    @Test
    fun `exposes all five utility media with expected units`() {
        assertEquals(5, UtilityMedium.entries.size)
        assertEquals("kWh", UtilityMedium.ELECTRICITY.defaultUnit)
        assertEquals("2.8.0", UtilityMedium.PV_FEED_IN.defaultObisCode)
        assertEquals("m³", UtilityMedium.GAS.defaultUnit)
        assertEquals("kWh", UtilityMedium.HEAT.defaultUnit)
        assertEquals("m³", UtilityMedium.WATER.defaultUnit)
    }
}
