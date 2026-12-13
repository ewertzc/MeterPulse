package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TariffSwitchSimulatorTest {

    @Test
    fun `single-tariff electricity compares Year 1 with switching bonus and Year 2+ ongoing fairly`() {
        // Current: 12 EUR/mo base (144/yr), 35 ct/kWh, expired 200 EUR bonus (ignored for ongoing comparison!)
        // At 3000 kWh: current ongoing = 144 + 1050 = 1194.00 EUR/yr
        val current = TariffPeriod(
            id = 1L,
            contractId = 1L,
            validFrom = LocalDate.of(2025, 1, 1),
            basePriceEurPerMonth = BigDecimal("12.00"),
            workPriceCtPerKwh = BigDecimal("35.00"),
            annualBonusEur = BigDecimal("200.00"),
        )
        // Alternative: 15 EUR/mo base (180/yr), 30 ct/kWh, 120 EUR switching bonus
        // Year 2+ ongoing = 180 + 900 = 1080.00 EUR/yr (savings = +114.00 EUR)
        // Year 1 incl. bonus = 1080 - 120 = 960.00 EUR/yr (savings = +234.00 EUR)
        val alt = AlternativeTariffInput(
            basePriceEurPerMonth = BigDecimal("15.00"),
            workPriceCtPerKwh = BigDecimal("30.00"),
            switchingBonusEur = BigDecimal("120.00"),
        )

        val result = TariffSwitchSimulator.simulate(
            meterType = MeterType.ELECTRICITY_SINGLE,
            annualConsumptionByRole = mapOf(RegisterRole.SINGLE_TARIFF to BigDecimal("3000")),
            currentPeriod = current,
            alternative = alt,
            prepaymentMonthsPerYear = 12,
        )

        assertNotNull(result)
        assertEquals(BigDecimal("1194.00"), result!!.currentAnnualNetCostEur)
        assertEquals(BigDecimal("99.50"), result.currentEffectiveMonthlyEur)
        assertEquals(BigDecimal("960.00"), result.alternativeYear1AnnualNetCostEur)
        assertEquals(BigDecimal("80.00"), result.alternativeYear1MonthlyEur)
        assertEquals(BigDecimal("1080.00"), result.alternativeYear2PlusAnnualNetCostEur)
        assertEquals(BigDecimal("90.00"), result.alternativeYear2PlusMonthlyEur)
        assertEquals(BigDecimal("234.00"), result.year1SavingsEur)
        assertEquals(BigDecimal("114.00"), result.year2PlusSavingsEur)
        assertTrue(result.hasSwitchingBonus)
    }

    @Test
    fun `gas simulation converts m3 to thermal kWh using z and Hs and detects extra cost`() {
        // 1000 m3 * 0.95 * 11.2 = 10640 kWh
        val current = TariffPeriod(
            id = 2L,
            contractId = 2L,
            validFrom = LocalDate.of(2025, 1, 1),
            basePriceEurPerMonth = BigDecimal("14.00"), // 168/yr
            workPriceCtPerKwh = BigDecimal("10.00"), // 1064.00/yr -> total 1232.00
            gasZFactor = BigDecimal("0.95"),
            gasCalorificValueHs = BigDecimal("11.2"),
        )
        val moreExpensiveAlt = AlternativeTariffInput(
            basePriceEurPerMonth = BigDecimal("14.00"),
            workPriceCtPerKwh = BigDecimal("12.00"), // 1276.80/yr -> total 1444.80
        )

        val result = TariffSwitchSimulator.simulate(
            meterType = MeterType.GAS,
            annualConsumptionByRole = mapOf(RegisterRole.GAS_VOLUME to BigDecimal("1000")),
            currentPeriod = current,
            alternative = moreExpensiveAlt,
        )

        assertNotNull(result)
        assertEquals(BigDecimal("10640.000"), result!!.gasThermalKwh)
        assertEquals(BigDecimal("1232.00"), result.currentAnnualNetCostEur)
        assertEquals(BigDecimal("1444.80"), result.alternativeYear1AnnualNetCostEur)
        assertEquals(BigDecimal("-212.80"), result.year1SavingsEur)
        assertFalse(result.hasSwitchingBonus)
    }

    @Test
    fun `dual tariff HT and NT, PV feed-in, and garden water wastewater exclusion calculate accurately`() {
        // 1) HT/NT
        val htNtCurrent = TariffPeriod(
            id = 3L,
            contractId = 3L,
            validFrom = LocalDate.of(2025, 1, 1),
            basePriceEurPerMonth = BigDecimal("10.00"), // 120
            workPriceHtCtPerKwh = BigDecimal("35.00"), // 2000 * 0.35 = 700
            workPriceNtCtPerKwh = BigDecimal("25.00"), // 1000 * 0.25 = 250 -> 1070
        )
        val htNtAlt = AlternativeTariffInput(
            basePriceEurPerMonth = BigDecimal("10.00"),
            workPriceHtCtPerKwh = BigDecimal("30.00"), // 600
            workPriceNtCtPerKwh = BigDecimal("22.00"), // 220 -> 940
        )
        val htNtRes = TariffSwitchSimulator.simulate(
            meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
            annualConsumptionByRole = mapOf(
                RegisterRole.HIGH_TARIFF_HT to BigDecimal("2000"),
                RegisterRole.LOW_TARIFF_NT to BigDecimal("1000"),
            ),
            currentPeriod = htNtCurrent,
            alternative = htNtAlt,
        )!!
        assertEquals(BigDecimal("1070.00"), htNtRes.currentAnnualNetCostEur)
        assertEquals(BigDecimal("940.00"), htNtRes.alternativeYear1AnnualNetCostEur)
        assertEquals(BigDecimal("130.00"), htNtRes.year1SavingsEur)

        // 2) PV bidirectional
        val pvCurrent = TariffPeriod(
            id = 4L,
            contractId = 4L,
            validFrom = LocalDate.of(2025, 1, 1),
            basePriceEurPerMonth = BigDecimal("12.00"), // 144
            workPriceCtPerKwh = BigDecimal("35.00"), // 2000 * 0.35 = 700
            feedInTariffCtPerKwh = BigDecimal("8.00"), // 4000 * 0.08 = -320 -> 524
        )
        val pvAlt = AlternativeTariffInput(
            basePriceEurPerMonth = BigDecimal("12.00"),
            workPriceCtPerKwh = BigDecimal("30.00"), // 600
            feedInTariffCtPerKwh = BigDecimal("8.00"), // -320 -> 424
        )
        val pvRes = TariffSwitchSimulator.simulate(
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            annualConsumptionByRole = mapOf(
                RegisterRole.GRID_IMPORT to BigDecimal("2000"),
                RegisterRole.PV_FEED_IN to BigDecimal("4000"),
            ),
            currentPeriod = pvCurrent,
            alternative = pvAlt,
        )!!
        assertEquals(BigDecimal("524.00"), pvRes.currentAnnualNetCostEur)
        assertEquals(BigDecimal("424.00"), pvRes.alternativeYear1AnnualNetCostEur)

        // 3) Garden water with excludeWastewater = true
        val waterCurrent = TariffPeriod(
            id = 5L,
            contractId = 5L,
            validFrom = LocalDate.of(2025, 1, 1),
            basePriceEurPerMonth = BigDecimal("5.00"), // 60
            waterPriceEurPerM3 = BigDecimal("2.50"), // 100 * 2.50 = 250
            wastewaterPriceEurPerM3 = BigDecimal("3.00"), // ignored!
            excludeWastewater = true,
        )
        val waterAlt = AlternativeTariffInput(
            basePriceEurPerMonth = BigDecimal("5.00"),
            waterPriceEurPerM3 = BigDecimal("2.00"),
            wastewaterPriceEurPerM3 = BigDecimal("3.00"),
            excludeWastewater = true,
        )
        val waterRes = TariffSwitchSimulator.simulate(
            meterType = MeterType.WATER_GARDEN,
            annualConsumptionByRole = mapOf(RegisterRole.WATER_VOLUME to BigDecimal("100")),
            currentPeriod = waterCurrent,
            alternative = waterAlt,
        )!!
        assertEquals(BigDecimal("310.00"), waterRes.currentAnnualNetCostEur)
        assertEquals(BigDecimal("260.00"), waterRes.alternativeYear1AnnualNetCostEur)
    }

    @Test
    fun `deriveAnnualConsumptionBaseline handles empty history, short extrapolation, and full 12 months`() {
        val asOf = LocalDate.of(2026, 12, 13)

        // 0 readings -> zero baseline, hasHistoricalData = false, no Div/0
        val empty = TariffSwitchSimulator.deriveAnnualConsumptionBaseline(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = emptyMap(),
            asOfDate = asOf,
        )
        assertFalse(empty.hasHistoricalData)
        assertFalse(empty.isExtrapolated)
        assertEquals(0L, empty.coveredDays)
        assertEquals(BigDecimal("0.000"), empty.annualConsumptionByRole[RegisterRole.SINGLE_TARIFF])

        // 73 days covered (730 kWh -> 10 kWh/d -> extrapolated to 3650 kWh/yr)
        val shortTimeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(
                registerId = 1L,
                role = RegisterRole.SINGLE_TARIFF,
                unit = MeasurementUnit.KWH,
                rolloverDigits = null,
                readings = listOf(
                    Reading(1L, 1L, asOf.minusDays(73), 1L, BigDecimal("1000")),
                    Reading(2L, 1L, asOf, 2L, BigDecimal("1730")),
                ),
            ),
        )
        val extrapolated = TariffSwitchSimulator.deriveAnnualConsumptionBaseline(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to shortTimeline),
            asOfDate = asOf,
        )
        assertTrue(extrapolated.hasHistoricalData)
        assertTrue(extrapolated.isExtrapolated)
        assertEquals(73L, extrapolated.coveredDays)
        assertEquals(BigDecimal("3650.000"), extrapolated.annualConsumptionByRole[RegisterRole.SINGLE_TARIFF])

        // 365 days covered -> NOT extrapolated
        val fullTimeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(
                registerId = 1L,
                role = RegisterRole.SINGLE_TARIFF,
                unit = MeasurementUnit.KWH,
                rolloverDigits = null,
                readings = listOf(
                    Reading(1L, 1L, asOf.minusYears(1), 1L, BigDecimal("1000")),
                    Reading(2L, 1L, asOf, 2L, BigDecimal("4200")),
                ),
            ),
        )
        val full = TariffSwitchSimulator.deriveAnnualConsumptionBaseline(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to fullTimeline),
            asOfDate = asOf,
        )
        assertTrue(full.hasHistoricalData)
        assertFalse(full.isExtrapolated)
        assertEquals(BigDecimal("3200.000"), full.annualConsumptionByRole[RegisterRole.SINGLE_TARIFF])
    }
}
