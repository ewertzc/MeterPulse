package com.meterpulse.app.ui.analytics

import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.BuildAnalyticsSnapshotUseCase
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.ui.common.GermanNumberFormat
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsAxisFormatterTest {

    private val asOf = LocalDate.of(2026, 12, 12)

    private fun meter(id: Long = 1L): MeterWithRegisters {
        val type = MeterType.ELECTRICITY_SINGLE
        return MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = 100L,
                name = "Strom",
                meterType = type,
                meterNumber = "M-$id",
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            registers = type.defaultRegisterRoles.mapIndexed { idx, role ->
                MeterRegister(id = 10L + idx, meterId = id, role = role, sortOrder = idx)
            },
        )
    }

    private fun reading(id: Long, date: LocalDate, value: String) = Reading(
        id = id,
        registerId = 10L,
        readingDate = date,
        recordedAtEpochMillis = id * 1_000L,
        value = BigDecimal(value),
    )

    @Test
    fun `resolveBottomAxisLabel never returns blank for empty, null, blank, NaN, or out-of-bounds inputs`() {
        val probes = listOf(-10.0, -1.0, -0.4, 0.0, 0.5, 1.0, 2.7, 3.0, 11.0, 99.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)

        for (x in probes) {
            assertEquals(ANALYTICS_AXIS_LABEL_FALLBACK, resolveBottomAxisLabel(null, x))
            assertEquals(ANALYTICS_AXIS_LABEL_FALLBACK, resolveBottomAxisLabel(emptyList(), x))
            assertEquals(ANALYTICS_AXIS_LABEL_FALLBACK, resolveBottomAxisLabel(listOf("", "   "), x))
        }

        val single = listOf("2026")
        for (x in probes) {
            val label = resolveBottomAxisLabel(single, x)
            assertTrue("Expected non-blank label for x=$x, got '$label'", label.isNotBlank())
        }
        assertEquals("2026", resolveBottomAxisLabel(single, 0.0))
        assertEquals("2026", resolveBottomAxisLabel(single, 5.0))
        assertEquals("2026", resolveBottomAxisLabel(single, -3.0))
    }

    @Test
    fun `snapshot buckets for 12 months, 4 quarters, 1 year, and 2 years always resolve non-blank axis labels in EN and DE`() {
        val m = meter()
        val singleYearReadings = listOf(
            reading(1L, LocalDate.of(2026, 2, 1), "1000"),
            reading(2L, LocalDate.of(2026, 12, 1), "2200"),
        )
        val twoYearReadings = listOf(
            reading(1L, LocalDate.of(2025, 3, 1), "500"),
            reading(2L, LocalDate.of(2026, 12, 1), "2200"),
        )

        val monthly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(m),
            allReadings = singleYearReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(12, monthly.buckets.size)

        val quarterly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(m),
            allReadings = singleYearReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.QUARTERLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(4, quarterly.buckets.size)

        val yearlyOne = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(m),
            allReadings = singleYearReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(1, yearlyOne.buckets.size)

        val yearlyTwo = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(m),
            allReadings = twoYearReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(2, yearlyTwo.buckets.size)

        val testXs = listOf(-2.0, -0.5, 0.0, 0.4, 1.0, 2.0, 3.0, 4.0, 11.0, 12.0, 25.0, Double.NaN)
        val snapshots = listOf(monthly, quarterly, yearlyOne, yearlyTwo)
        val locales = listOf(Locale.GERMANY, Locale.ENGLISH)

        for (locale in locales) {
            for (snapshot in snapshots) {
                val labels = snapshot.buckets.map { GermanNumberFormat.formatBucketAxisLabel(it.key, locale) }
                assertTrue(labels.all { it.isNotBlank() })
                for (x in testXs) {
                    val resolved = resolveBottomAxisLabel(labels, x)
                    assertTrue(
                        "Blank label for granularity=${snapshot.granularity} size=${labels.size} locale=$locale x=$x",
                        resolved.isNotBlank(),
                    )
                }
            }
        }

        // Verify EN vs DE month labels explicitly on the 12-month snapshot
        val deMonthLabels = monthly.buckets.map { GermanNumberFormat.formatBucketAxisLabel(it.key, Locale.GERMANY) }
        val enMonthLabels = monthly.buckets.map { GermanNumberFormat.formatBucketAxisLabel(it.key, Locale.ENGLISH) }
        assertTrue(deMonthLabels.contains("Mär"))
        assertTrue(deMonthLabels.contains("Mai"))
        assertTrue(enMonthLabels.contains("Mar"))
        assertTrue(enMonthLabels.contains("May"))
    }
}
