package com.meterpulse.app.ui.common

import com.meterpulse.app.domain.analytics.AnalyticsBucketKey
import com.meterpulse.app.domain.math.YearQuarter
import com.meterpulse.app.domain.model.MeasurementUnit
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GermanNumberFormatTest {

    @Test
    fun `parseDecimal treats last separator as decimal when dot and comma both appear`() {
        assertEquals(0, BigDecimal("1234.56").compareTo(GermanNumberFormat.parseDecimal("1.234,56")))
        assertEquals(0, BigDecimal("1234567.89").compareTo(GermanNumberFormat.parseDecimal("1.234.567,89")))
        assertEquals(0, BigDecimal("1234.56").compareTo(GermanNumberFormat.parseDecimal("1,234.56")))
        assertEquals(0, BigDecimal("1234567.89").compareTo(GermanNumberFormat.parseDecimal("1,234,567.89")))
    }

    @Test
    fun `parseDecimal always treats a single comma or single dot as decimal separator`() {
        assertEquals(0, BigDecimal("123.456").compareTo(GermanNumberFormat.parseDecimal("123.456")))
        assertEquals(0, BigDecimal("123.456").compareTo(GermanNumberFormat.parseDecimal("123,456")))
        assertEquals(0, BigDecimal("42.5").compareTo(GermanNumberFormat.parseDecimal("42,5")))
        assertEquals(0, BigDecimal("42.5").compareTo(GermanNumberFormat.parseDecimal("42.5")))
        assertEquals(0, BigDecimal("0.75").compareTo(GermanNumberFormat.parseDecimal(",75")))
        assertEquals(0, BigDecimal("0.75").compareTo(GermanNumberFormat.parseDecimal(".75")))
    }

    @Test
    fun `parseDecimal treats multiple dots or multiple commas as thousand separators`() {
        assertEquals(0, BigDecimal("1234567").compareTo(GermanNumberFormat.parseDecimal("1.234.567")))
        assertEquals(0, BigDecimal("1234567").compareTo(GermanNumberFormat.parseDecimal("1,234,567")))
    }

    @Test
    fun `parseDecimal handles spaces signs and rejects malformed inputs`() {
        assertEquals(0, BigDecimal("1234.5").compareTo(GermanNumberFormat.parseDecimal(" 1.234,5 ")))
        assertEquals(0, BigDecimal("-12.3").compareTo(GermanNumberFormat.parseDecimal("-12,3")))
        assertEquals(0, BigDecimal("500").compareTo(GermanNumberFormat.parseDecimal("+500")))

        assertNull(GermanNumberFormat.parseDecimal(""))
        assertNull(GermanNumberFormat.parseDecimal("   "))
        assertNull(GermanNumberFormat.parseDecimal("12,34,5"))
        assertNull(GermanNumberFormat.parseDecimal("1.23.45"))
        assertNull(GermanNumberFormat.parseDecimal("12.34,56"))
        assertNull(GermanNumberFormat.parseDecimal("12,"))
        assertNull(GermanNumberFormat.parseDecimal("12."))
        assertNull(GermanNumberFormat.parseDecimal("abc"))
        assertNull(GermanNumberFormat.parseDecimal("12-3"))
    }

    @Test
    fun `formatting outputs German tabular friendly strings`() {
        assertEquals("1.234,56 kWh", GermanNumberFormat.formatReading(BigDecimal("1234.56"), MeasurementUnit.KWH))
        assertEquals("+45,2 m³", GermanNumberFormat.formatDelta(BigDecimal("45.2"), MeasurementUnit.CUBIC_METER))
        assertEquals("Ø 8,45 kWh/Tag", GermanNumberFormat.formatDailyAverage(BigDecimal("8.45"), MeasurementUnit.KWH, "/Tag"))
        assertEquals("Ø 8,45 kWh/d", GermanNumberFormat.formatDailyAverage(BigDecimal("8.45"), MeasurementUnit.KWH, "/d"))
        assertEquals("/Tag", GermanNumberFormat.defaultPerDaySuffix(Locale.GERMANY))
        assertEquals("/d", GermanNumberFormat.defaultPerDaySuffix(Locale.ENGLISH))
        assertEquals("124,50 €", GermanNumberFormat.formatCurrency(BigDecimal("124.5")))
        assertEquals("+124,50 €", GermanNumberFormat.formatCurrency(BigDecimal("124.5"), signed = true))
        assertEquals("−42,10 €", GermanNumberFormat.formatCurrency(BigDecimal("-42.1"), signed = true))
        assertEquals("09.12.2026", GermanNumberFormat.formatDate(LocalDate.of(2026, 12, 9)))
        assertEquals("1234,5", GermanNumberFormat.formatInputDecimal(BigDecimal("1234.50")))
    }

    @Test
    fun `analytics formatting outputs localized buckets, signed percent, and compact axis labels`() {
        assertEquals("Mär", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.GERMANY))
        assertEquals("Mai", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 5)), Locale.GERMANY))
        assertEquals("Mär 26", GermanNumberFormat.formatBucketShortLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.GERMANY))
        assertEquals("März 2026", GermanNumberFormat.formatBucketFullLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.GERMANY))

        assertEquals("Mar", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.ENGLISH))
        assertEquals("May", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 5)), Locale.ENGLISH))
        assertEquals("Mar 26", GermanNumberFormat.formatBucketShortLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.ENGLISH))
        assertEquals("March 2026", GermanNumberFormat.formatBucketFullLabel(AnalyticsBucketKey.Month(YearMonth.of(2026, 3)), Locale.ENGLISH))

        assertEquals("Q2 26", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Quarter(YearQuarter(2026, 2)), Locale.ENGLISH))
        assertEquals("2026", GermanNumberFormat.formatBucketAxisLabel(AnalyticsBucketKey.Year(2026), Locale.ENGLISH))
        assertEquals("+12,4 %", GermanNumberFormat.formatSignedPercent(BigDecimal("12.4")))
        assertEquals("−5,8 %", GermanNumberFormat.formatSignedPercent(BigDecimal("-5.8")))
        assertEquals("1,2k", GermanNumberFormat.formatCompactAxisValue(1200.0))
        assertEquals("85 €", GermanNumberFormat.formatCompactAxisValue(85.0, isCurrency = true))
    }
}
