package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaymentProjectionEngineTest {

    @Test
    fun `classifies exact traffic light thresholds at 95 percent and 105 percent boundaries`() {
        // 365 days @ 10 kWh/day = 3650 kWh; 30 ct/kWh = 1095.00 + 105.00 base (8.75/mo) = 1200.00 EUR/yr
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 4, 1) to "1900.000", // 90 days @ 10 kWh/day
        )

        // Exact 95.00% -> projectedNetCost = 1140.00, prepayments = 1200.00 (100/mo) -> CREDIT (+60.00)
        // Energy = 3650 * 0.30 = 1095.00; Base = 12 * 3.75 = 45.00 -> Total 1140.00 (ratio = 0.9500)
        val exactCredit = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(
                contractWithSinglePeriod(
                    baseMonthly = "3.75",
                    workPriceCt = "30.00",
                    prepaymentMonthly = "100.00",
                ),
            ),
            asOfDate = LocalDate.of(2026, 4, 15),
        )
        assertEquals(PrepaymentTrafficLight.CREDIT, exactCredit.status)
        assertEquals(BigDecimal("1140.00"), exactCredit.projectedNetCostEur)
        assertEquals(BigDecimal("1200.00"), exactCredit.projectedPrepaymentTotalEur)
        assertEquals(BigDecimal("60.00"), exactCredit.projectedBalanceEur)
        assertEquals(BigDecimal("0.9500"), exactCredit.projectedCoverageRatio)
        assertTrue(exactCredit.isExpectedCredit)

        // Exact 105.00% -> projectedNetCost = 1260.00, prepayments = 1200.00 -> ON_TRACK (-60.00)
        // Energy = 1095.00; Base = 12 * 13.75 = 165.00 -> Total 1260.00 (ratio = 1.0500)
        val exactOnTrack = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(
                contractWithSinglePeriod(
                    baseMonthly = "13.75",
                    workPriceCt = "30.00",
                    prepaymentMonthly = "100.00",
                ),
            ),
            asOfDate = LocalDate.of(2026, 4, 15),
        )
        assertEquals(PrepaymentTrafficLight.ON_TRACK, exactOnTrack.status)
        assertEquals(BigDecimal("1260.00"), exactOnTrack.projectedNetCostEur)
        assertEquals(BigDecimal("-60.00"), exactOnTrack.projectedBalanceEur)
        assertEquals(BigDecimal("1.0500"), exactOnTrack.projectedCoverageRatio)

        // > 105% -> projectedNetCost = 1335.00, prepayments = 1200.00 -> DEFICIT (-135.00)
        // Energy = 1095.00; Base = 12 * 20.00 = 240.00 -> Total 1335.00 (ratio = 1.1125)
        val deficit = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(
                contractWithSinglePeriod(
                    baseMonthly = "20.00",
                    workPriceCt = "30.00",
                    prepaymentMonthly = "100.00",
                ),
            ),
            asOfDate = LocalDate.of(2026, 4, 15),
        )
        assertEquals(PrepaymentTrafficLight.DEFICIT, deficit.status)
        assertEquals(BigDecimal("1335.00"), deficit.projectedNetCostEur)
        assertEquals(BigDecimal("-135.00"), deficit.projectedBalanceEur)
        assertTrue(deficit.isExpectedDeficit)
        assertEquals(BigDecimal("111.25"), deficit.recommendedMonthlyPrepaymentEur)
    }

    @Test
    fun `PV feed-in credit offsets grid import deficit into overall credit`() {
        // Import: 10 kWh/day -> 3650 kWh @ 30ct = 1095.00 + 180.00 base = 1275.00 gross (> 1000 prepayments)
        // Feed-in: 20 kWh/day -> 7300 kWh @ 8.00ct = 584.00 EEG credit -> net = 691.00 EUR -> CREDIT (+309.00)
        val importTimeline = singleSeries(
            RegisterRole.GRID_IMPORT,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 7, 1) to "2810.000", // 181d * 10
        )
        val feedInTimeline = singleSeries(
            RegisterRole.PV_FEED_IN,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "500.000",
            LocalDate.of(2026, 7, 1) to "4120.000", // 181d * 20
        )

        val contract = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 1L,
                providerName = "SolarStrom",
                tariffName = "PV Kombivertrag",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("83.333333"), // ~1000.00/year
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    feedInTariffCtPerKwh = BigDecimal("8.00"),
                ),
            ),
        )

        val projection = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            timelinesByRole = mapOf(
                RegisterRole.GRID_IMPORT to importTimeline,
                RegisterRole.PV_FEED_IN to feedInTimeline,
            ),
            contracts = listOf(contract),
            asOfDate = LocalDate.of(2026, 7, 1),
        )

        assertEquals(PrepaymentTrafficLight.CREDIT, projection.status)
        assertEquals(BigDecimal("1275.00"), projection.projectedGrossCostEur)
        assertEquals(BigDecimal("584.00"), projection.projectedFeedInCreditEur)
        assertEquals(BigDecimal("691.00"), projection.projectedNetCostEur)
        assertEquals(BigDecimal("1000.00"), projection.projectedPrepaymentTotalEur)
        assertEquals(BigDecimal("309.00"), projection.projectedBalanceEur)
    }

    @Test
    fun `scheduled future tariff change and deduplicated bonus are reflected accurately in projection`() {
        // 10 kWh/day measured Jan 1..Jul 1 (181 days).
        // Period 1 (Jan 1..Sep 30 = 273 days): 30 ct/kWh, 10 EUR/mo, 100 EUR bonus, 100 EUR Abschlag
        // Period 2 (Oct 1..Dec 31 = 92 days):  40 ct/kWh, 10 EUR/mo, 100 EUR bonus (must NOT double count!), 100 EUR Abschlag
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 7, 1) to "2810.000",
        )
        val contract = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 1L,
                providerName = "Stadtwerke",
                tariffName = "Fix",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 9, 30),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("100.00"),
                    annualBonusEur = BigDecimal("100.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
                TariffPeriod(
                    id = 2L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 10, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("100.00"),
                    annualBonusEur = BigDecimal("100.00"),
                    workPriceCtPerKwh = BigDecimal("40.00"),
                ),
            ),
        )

        val projection = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
            asOfDate = LocalDate.of(2026, 7, 1),
        )

        // Energy: 2730 * 0.30 (819.00) + 920 * 0.40 (368.00) = 1187.00
        // Base: 12 * 10.00 = 120.00; Bonus credited ONCE: -100.00 -> Net = 1207.00
        assertEquals(BigDecimal("100.00"), projection.projectedBonusCreditEur)
        assertEquals(BigDecimal("1207.00"), projection.projectedNetCostEur)
        assertEquals(BigDecimal("1200.00"), projection.projectedPrepaymentTotalEur)
        assertEquals(BigDecimal("-7.00"), projection.projectedBalanceEur)
        assertEquals(PrepaymentTrafficLight.ON_TRACK, projection.status)
    }

    @Test
    fun `supports 11 prepayment months per year and Feb 29 billing cycle clamping`() {
        val cycle2025 = BillingCycleResolver.resolveBillingCycle(
            anchorMonth = 2,
            anchorDay = 29,
            asOfDate = LocalDate.of(2025, 6, 1),
        )
        assertEquals(DateRange(LocalDate.of(2025, 2, 28), LocalDate.of(2026, 2, 27)), cycle2025)

        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 5, 1) to "2200.000", // 120d * 10
        )
        val contract11 = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 1L,
                providerName = "Versorger11",
                tariffName = "11-Abschläge",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 11,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"), // 120.00/yr
                    monthlyPrepaymentEur = BigDecimal("100.00"), // 11 * 100 = 1100.00/yr
                    workPriceCtPerKwh = BigDecimal("30.00"), // 1095.00/yr -> Net = 1215.00
                ),
            ),
        )

        val projection = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract11),
            asOfDate = LocalDate.of(2026, 5, 1),
        )
        assertEquals(BigDecimal("1100.00"), projection.projectedPrepaymentTotalEur)
        assertEquals(BigDecimal("1215.00"), projection.projectedNetCostEur)
        assertEquals(BigDecimal("-115.00"), projection.projectedBalanceEur)
        assertEquals(PrepaymentTrafficLight.DEFICIT, projection.status) // 1215/1100 = 1.1045 > 1.05
        assertEquals(BigDecimal("110.45"), projection.recommendedMonthlyPrepaymentEur) // 1215 / 11
    }

    @Test
    fun `returns typed non-crashing states for insufficient readings, no contract, and missing gas factors`() {
        val emptyTimeline = ConsumptionTimeline(MeasurementUnit.KWH, emptyList())
        val insufficient = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to emptyTimeline),
            contracts = listOf(contractWithSinglePeriod("10.00", "30.00", "100.00")),
            asOfDate = LocalDate.of(2026, 6, 1),
        )
        assertEquals(PrepaymentTrafficLight.INSUFFICIENT_DATA, insufficient.status)
        assertNull(insufficient.projectedNetCostEur)

        val gasTimeline = singleSeries(
            RegisterRole.GAS_VOLUME,
            MeasurementUnit.CUBIC_METER,
            LocalDate.of(2026, 1, 1) to "100.000",
            LocalDate.of(2026, 2, 1) to "255.000",
        )
        val noContract = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.GAS,
            timelinesByRole = mapOf(RegisterRole.GAS_VOLUME to gasTimeline),
            contracts = emptyList(),
            asOfDate = LocalDate.of(2026, 2, 1),
        )
        assertEquals(PrepaymentTrafficLight.NO_CONTRACT_DATA, noContract.status)
        assertEquals(BigDecimal("155.000"), noContract.observedConsumptionByRole[RegisterRole.GAS_VOLUME])
        assertEquals(BigDecimal("5.000"), noContract.observedDailyAverageByRole[RegisterRole.GAS_VOLUME])
        assertFalse(noContract.isExpectedDeficit)

        val gasMissingFactors = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 1L,
                providerName = "GasAG",
                tariffName = "Ohne Faktoren",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = null,
                    gasCalorificValueHs = null,
                ),
            ),
        )
        val incompleteGas = PrepaymentProjectionEngine.projectBillingCycle(
            meterType = MeterType.GAS,
            timelinesByRole = mapOf(RegisterRole.GAS_VOLUME to gasTimeline),
            contracts = listOf(gasMissingFactors),
            asOfDate = LocalDate.of(2026, 2, 1),
        )
        assertEquals(PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA, incompleteGas.status)
        assertEquals(CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS, incompleteGas.costStatus)
        assertEquals(BigDecimal("155.000"), incompleteGas.observedConsumptionByRole[RegisterRole.GAS_VOLUME])
    }

    private fun contractWithSinglePeriod(
        baseMonthly: String,
        workPriceCt: String,
        prepaymentMonthly: String,
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = 1L,
            supplyPointId = 1L,
            providerName = "Stadtwerke",
            tariffName = "Standard",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            prepaymentMonthsPerYear = 12,
            createdAtEpochMillis = 1L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = 1L,
                contractId = 1L,
                validFrom = LocalDate.of(2026, 1, 1),
                basePriceEurPerMonth = BigDecimal(baseMonthly),
                monthlyPrepaymentEur = BigDecimal(prepaymentMonthly),
                workPriceCtPerKwh = BigDecimal(workPriceCt),
            ),
        ),
    )

    private fun singleSeries(
        role: RegisterRole,
        unit: MeasurementUnit,
        vararg points: Pair<LocalDate, String>,
    ): ConsumptionTimeline {
        val readings = points.mapIndexed { idx, (date, value) ->
            Reading(
                id = idx + 1L,
                registerId = 1L,
                readingDate = date,
                recordedAtEpochMillis = (idx + 1L) * 1000L,
                value = BigDecimal(value),
            )
        }
        return ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(
                registerId = 1L,
                role = role,
                unit = unit,
                readings = readings,
            ),
        )
    }
}
