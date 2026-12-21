package com.meterpulse.app.domain.report

import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildAnnualReportUseCaseTest {

    private fun sampleMeters(): List<MeterWithRegisters> = listOf(
        MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 10L,
                name = "Gas / Heizung: Keller?",
                meterType = MeterType.GAS,
                meterNumber = "GAS-01",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        ),
        MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 20L,
                name = "Hausstrom HT/NT",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "EL-HTNT-02",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.HIGH_TARIFF_HT, sortOrder = 0),
                MeterRegister(id = 202L, meterId = 2L, role = RegisterRole.LOW_TARIFF_NT, sortOrder = 1),
            ),
        ),
        MeterWithRegisters(
            meter = Meter(
                id = 3L,
                supplyPointId = 30L,
                name = "PV Zweirichtung",
                meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                meterNumber = "PV-03",
                createdAtEpochMillis = 3L,
            ),
            registers = listOf(
                MeterRegister(id = 301L, meterId = 3L, role = RegisterRole.GRID_IMPORT, sortOrder = 0),
                MeterRegister(id = 302L, meterId = 3L, role = RegisterRole.PV_FEED_IN, sortOrder = 1),
            ),
        ),
    )

    private fun sampleContracts(): List<ContractWithPeriods> = listOf(
        ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 10L,
                providerName = "Stadtwerke",
                tariffName = "Gas Fix",
                contractNumber = "G-900",
                billingCycleStartMonth = 7,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("100.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.2"),
                ),
            ),
        ),
        ContractWithPeriods(
            contract = Contract(
                id = 2L,
                supplyPointId = 20L,
                providerName = "EWR",
                tariffName = "Dual Strom",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 2L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 21L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    workPriceHtCtPerKwh = BigDecimal("35.00"),
                    workPriceNtCtPerKwh = BigDecimal("25.00"),
                ),
            ),
        ),
        ContractWithPeriods(
            contract = Contract(
                id = 3L,
                supplyPointId = 30L,
                providerName = "SolarNetz",
                tariffName = "PV Kombi",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 3L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 31L,
                    contractId = 3L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("40.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    feedInTariffCtPerKwh = BigDecimal("8.00"),
                ),
            ),
        ),
    )

    private fun sampleReadings(): List<Reading> = listOf(
        // Gas: 2025 full year 1000 m3 -> 10640 kWh
        Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("2000")),
        Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("3000"), reportedToProvider = true),
        // HT/NT: 2025 full year 1000 HT + 500 NT
        Reading(3L, 201L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("5000")),
        Reading(4L, 201L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("6000")),
        Reading(5L, 202L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("2000")),
        Reading(6L, 202L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("2500")),
        // PV: 2025 full year 1000 import + 2000 feed-in
        Reading(7L, 301L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("100")),
        Reading(8L, 301L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("1100")),
        Reading(9L, 302L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("500")),
        Reading(10L, 302L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("2500")),
    )

    private fun singleElectricityMeter(id: Long = 1L, supplyPointId: Long = 10L): MeterWithRegisters =
        MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = supplyPointId,
                name = "Hausstrom",
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "EL-100",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = id * 100L + 1L, meterId = id, role = RegisterRole.SINGLE_TARIFF, sortOrder = 0),
            ),
        )

    private fun singleElectricityContract(
        contractId: Long = 1L,
        supplyPointId: Long = 10L,
        anchorMonth: Int = 1,
        anchorDay: Int = 1,
        baseEur: String = "10.00",
        workCt: String = "30.00",
        prepaymentEur: String = "100.00",
        validFrom: LocalDate = LocalDate.of(2022, 1, 1),
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = contractId,
            supplyPointId = supplyPointId,
            providerName = "Stadtwerke",
            tariffName = "Strom Basis",
            billingCycleStartMonth = anchorMonth,
            billingCycleStartDay = anchorDay,
            prepaymentMonthsPerYear = 12,
            createdAtEpochMillis = 1L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = contractId * 10L + 1L,
                contractId = contractId,
                validFrom = validFrom,
                basePriceEurPerMonth = BigDecimal(baseEur),
                monthlyPrepaymentEur = BigDecimal(prepaymentEur),
                workPriceCtPerKwh = BigDecimal(workCt),
            ),
        ),
    )

    @Test
    fun `calendar year report aggregates gas m3+kWh, HT+NT, PV feed-in, and overall summary`() {
        val report = BuildAnnualReportUseCase.build(
            allMeters = sampleMeters(),
            allReadings = sampleReadings(),
            allContracts = sampleContracts(),
            periodSpec = ReportPeriodSpec.CalendarYear(2025),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 6, 15),
        )

        assertEquals(listOf(2026, 2025), report.availableYears)
        assertEquals("MeterPulse-Report-2025.pdf", report.suggestedFileName)
        assertFalse(report.hasMultiYearComparison)
        assertNull(report.householdComparison)
        assertEquals(3, report.meterSections.size)
        assertNotNull(report.totalNetCostEur)
        assertNotNull(report.totalPrepaymentsEur)
        assertNotNull(report.totalBalanceEur)
        assertTrue(report.mediumShares.isNotEmpty())

        val gas = report.meterSections.first { it.medium == UtilityMedium.GAS }
        assertEquals(BigDecimal("1000.000"), gas.totalConsumptionRaw)
        assertEquals(BigDecimal("10640.000"), gas.gasThermalKwh)
        assertEquals(BigDecimal("120.00"), gas.baseCostEur)
        assertEquals(BigDecimal("1064.00"), gas.energyCostEur)
        assertEquals(BigDecimal("1184.00"), gas.netCostEur)
        assertEquals(BigDecimal("1200.00"), gas.prepaymentsEur)
        assertEquals(BigDecimal("16.00"), gas.balanceEur)
        assertEquals(EffectiveUnitPrice(BigDecimal("11.13"), EffectivePriceUnit.CT_PER_KWH), gas.effectiveUnitPrice)
        assertNull(gas.multiYearComparison)

        val htNt = report.meterSections.first { it.meterType == MeterType.ELECTRICITY_DUAL_HT_NT }
        assertEquals(2, htNt.registerSummaries.size)
        assertEquals(BigDecimal("1500.000"), htNt.totalConsumptionRaw)

        val pv = report.meterSections.first { it.meterType == MeterType.ELECTRICITY_BIDIRECTIONAL_PV }
        assertEquals(BigDecimal("160.00"), pv.feedInCreditEur)
    }

    @Test
    fun `billing cycle report preserves distinct per-contract ranges and sanitizes single-meter filename`() {
        val allCycle = BuildAnnualReportUseCase.build(
            allMeters = sampleMeters(),
            allReadings = sampleReadings(),
            allContracts = sampleContracts(),
            periodSpec = ReportPeriodSpec.CurrentBillingCycle,
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 3, 15),
        )
        assertTrue(allCycle.hasDistinctMeterPeriods)
        val gasCycle = allCycle.meterSections.first { it.meterId == 1L }.effectivePeriodRange
        val elCycle = allCycle.meterSections.first { it.meterId == 2L }.effectivePeriodRange
        assertEquals(LocalDate.of(2025, 7, 1), gasCycle.startInclusive)
        assertEquals(LocalDate.of(2026, 1, 1), elCycle.startInclusive)

        // Single meter export sanitizes forbidden filename characters (`/`, `:`, `?`)
        val single = BuildAnnualReportUseCase.build(
            allMeters = sampleMeters(),
            allReadings = sampleReadings(),
            allContracts = sampleContracts(),
            periodSpec = ReportPeriodSpec.CalendarYear(2025),
            scope = ReportScope.SingleMeter(meterId = 1L),
            asOfDate = LocalDate.of(2026, 3, 15),
        )
        assertEquals(1, single.meterSections.size)
        assertEquals("MeterPulse-Report-2025-Gas_Heizung_Keller.pdf", single.suggestedFileName)
    }

    @Test
    fun `empty period without readings produces safe zeros without division by zero`() {
        val empty = BuildAnnualReportUseCase.build(
            allMeters = sampleMeters(),
            allReadings = emptyList(),
            allContracts = emptyList(),
            periodSpec = ReportPeriodSpec.CalendarYear(2024),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 6, 15),
        )
        assertEquals(3, empty.meterSections.size)
        assertNull(empty.totalNetCostEur)
        empty.meterSections.forEach { sec ->
            assertEquals(BigDecimal("0.000"), sec.totalConsumptionRaw)
            assertNull(sec.averagePerDay)
            assertNull(sec.averagePerMonth)
            assertNull(sec.effectiveUnitPrice)
            assertTrue(sec.readingRows.isEmpty())
        }
    }

    @Test
    fun `zero comparison years or self-only selection stays in single-year layout`() {
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract()
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("4000")),
        )

        val selfOnly = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2025),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )

        assertEquals(ReportComparisonSpec.None, selfOnly.comparisonSpec)
        assertFalse(selfOnly.hasMultiYearComparison)
        assertNull(selfOnly.householdComparison)
        assertNull(selfOnly.meterSections.first().multiYearComparison)
        assertEquals("MeterPulse-Report-2025.pdf", selfOnly.suggestedFileName)
    }

    @Test
    fun `two full non-leap years produce chronological series, exact deltas, no total trend, and vs filename`() {
        // 2025 (365 d): 2000 kWh -> 120 + 600 = 720 EUR
        // 2026 (365 d): 2500 kWh -> 120 + 750 = 870 EUR (+25.0% consumption, +150.00 EUR / +20.8% cost)
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract(baseEur = "10.00", workCt = "30.00", prepaymentEur = "80.00")
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("3000")),
            Reading(3L, 101L, LocalDate.of(2027, 1, 1), 3L, BigDecimal("5500")),
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )

        assertTrue(report.hasMultiYearComparison)
        assertEquals("MeterPulse-Report-2026-vs-2025.pdf", report.suggestedFileName)

        val hh = report.householdComparison!!
        assertEquals(2, hh.rows.size)
        assertNull(hh.totalTrendCostDelta)
        assertEquals(ReportPeriodKey.CalendarYear(2025), hh.rows[0].periodKey)
        assertFalse(hh.rows[0].isPrimary)
        assertNull(hh.rows[0].costDelta)
        assertEquals(BigDecimal("720.00"), hh.rows[0].totalNetCostEur)

        assertEquals(ReportPeriodKey.CalendarYear(2026), hh.rows[1].periodKey)
        assertTrue(hh.rows[1].isPrimary)
        assertEquals(BigDecimal("870.00"), hh.rows[1].totalNetCostEur)
        val costDelta = hh.rows[1].costDelta!!
        assertEquals(BigDecimal("150.00"), costDelta.absoluteDelta)
        assertEquals(BigDecimal("20.8"), costDelta.percentDelta)
        assertFalse(costDelta.isDayNormalized)
        assertFalse(costDelta.isPartialPeriodExcluded)
        assertTrue(costDelta.showAbsoluteAlongsidePercent)

        val meterComp = report.meterSections.first().multiYearComparison!!
        assertEquals(2, meterComp.rows.size)
        assertNull(meterComp.totalTrendConsumptionDelta)
        assertNull(meterComp.rows[0].consumptionDelta)
        val consDelta = meterComp.rows[1].consumptionDelta!!
        assertEquals(BigDecimal("500.000"), consDelta.absoluteDelta)
        assertEquals(BigDecimal("25.0"), consDelta.percentDelta)
        assertFalse(consDelta.isDayNormalized)
        assertEquals(EffectiveUnitPrice(BigDecimal("36.00"), EffectivePriceUnit.CT_PER_KWH), meterComp.rows[0].effectiveUnitPrice)
        assertEquals(EffectiveUnitPrice(BigDecimal("34.80"), EffectivePriceUnit.CT_PER_KWH), meterComp.rows[1].effectiveUnitPrice)
    }

    @Test
    fun `three plus years add total trend row oldest to newest, range filename, and medium share prior delta`() {
        // 2023 (365 d): 3000 kWh -> 120 + 900 = 1020 EUR
        // 2025 (365 d): 2400 kWh -> 120 + 720 = 840 EUR
        // 2026 (365 d): 2100 kWh -> 120 + 630 = 750 EUR
        // Total trend 2023 -> 2026: -900 kWh (-30.0%), -270 EUR (-26.5%)
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract(baseEur = "10.00", workCt = "30.00")
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2023, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2024, 1, 1), 2L, BigDecimal("4000")),
            Reading(3L, 101L, LocalDate.of(2025, 1, 1), 3L, BigDecimal("6600")),
            Reading(4L, 101L, LocalDate.of(2026, 1, 1), 4L, BigDecimal("9000")),
            Reading(5L, 101L, LocalDate.of(2027, 1, 1), 5L, BigDecimal("11100")),
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2023, 2025)),
        )

        assertEquals("MeterPulse-Report-2023-2026.pdf", report.suggestedFileName)
        val hh = report.householdComparison!!
        assertEquals(listOf(2023, 2025, 2026), hh.rows.map { (it.periodKey as ReportPeriodKey.CalendarYear).year })

        // 2025 compared against directly preceding selected row 2023
        assertEquals(BigDecimal("-180.00"), hh.rows[1].costDelta?.absoluteDelta)
        assertEquals(BigDecimal("-17.6"), hh.rows[1].costDelta?.percentDelta)
        // 2026 compared against 2025
        assertEquals(BigDecimal("-90.00"), hh.rows[2].costDelta?.absoluteDelta)
        assertEquals(BigDecimal("-10.7"), hh.rows[2].costDelta?.percentDelta)
        // Total trend: 2023 -> 2026
        val totalCostTrend = hh.totalTrendCostDelta!!
        assertEquals(BigDecimal("-270.00"), totalCostTrend.absoluteDelta)
        assertEquals(BigDecimal("-26.5"), totalCostTrend.percentDelta)

        val meterTrend = report.meterSections.first().multiYearComparison!!.totalTrendConsumptionDelta!!
        assertEquals(BigDecimal("-900.000"), meterTrend.absoluteDelta)
        assertEquals(BigDecimal("-30.0"), meterTrend.percentDelta)

        // Medium share carries prior-period delta (2026 vs 2025)
        val elecShare = report.mediumShares.first { it.medium == UtilityMedium.ELECTRICITY }
        assertEquals(BigDecimal("-10.7"), elecShare.priorPeriodDelta?.percentDelta)
    }

    @Test
    fun `skipped year compares directly against preceding selected year`() {
        // Selected: 2023 & 2026 (2024 and 2025 skipped)
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract(baseEur = "10.00", workCt = "30.00")
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2023, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2024, 1, 1), 2L, BigDecimal("3000")), // 2023: 2000 kWh
            Reading(3L, 101L, LocalDate.of(2026, 1, 1), 3L, BigDecimal("7000")),
            Reading(4L, 101L, LocalDate.of(2027, 1, 1), 4L, BigDecimal("9400")), // 2026: 2400 kWh (+20.0% vs 2023)
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2023)),
        )

        assertEquals("MeterPulse-Report-2026-vs-2023.pdf", report.suggestedFileName)
        val meterComp = report.meterSections.first().multiYearComparison!!
        assertEquals(2, meterComp.rows.size)
        assertNull(meterComp.totalTrendConsumptionDelta)
        assertEquals(BigDecimal("400.000"), meterComp.rows[1].consumptionDelta?.absoluteDelta)
        assertEquals(BigDecimal("20.0"), meterComp.rows[1].consumptionDelta?.percentDelta)
    }

    @Test
    fun `current billing cycle with previous cycle shifts each contract anchor back by one year`() {
        val gasMeter = sampleMeters().first { it.meter.id == 1L }
        val gasContract = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 10L,
                providerName = "Stadtwerke",
                tariffName = "Gas Fix",
                billingCycleStartMonth = 7,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2024, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("100.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.2"),
                ),
            ),
        )
        // Previous cycle: 2024-07-01..2025-06-30 (365 d, 10 m3/day -> 3650 m3? Let's use 1 m3/day -> 365 m3)
        // Current cycle up to 2026-03-15: 2025-07-01..2026-03-15 (258 d, 1.2 m3/day -> 309.6 m3 -> +20.0% day-normalized)
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2024, 7, 1), 1L, BigDecimal("1000.000")),
            Reading(2L, 101L, LocalDate.of(2025, 7, 1), 2L, BigDecimal("1365.000")),
            Reading(3L, 101L, LocalDate.of(2026, 3, 16), 3L, BigDecimal("1674.600")),
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(gasMeter),
            allReadings = readings,
            allContracts = listOf(gasContract),
            periodSpec = ReportPeriodSpec.CurrentBillingCycle,
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 3, 15),
            comparisonSpec = ReportComparisonSpec.PreviousBillingCycle,
        )

        assertTrue(report.hasMultiYearComparison)
        assertEquals("MeterPulse-Report-Cycle-2026-vs-2025.pdf", report.suggestedFileName)
        val rows = report.meterSections.first().multiYearComparison!!.rows
        assertEquals(2, rows.size)
        assertEquals(LocalDate.of(2024, 7, 1), rows[0].effectivePeriodRange.startInclusive)
        assertEquals(LocalDate.of(2025, 6, 30), rows[0].effectivePeriodRange.endInclusive)
        assertEquals(ReportPeriodKey.BillingCycle(isCurrent = false, startYear = 2024, endYear = 2025), rows[0].periodKey)
        assertEquals(365L, rows[0].coveredDays)

        assertEquals(LocalDate.of(2025, 7, 1), rows[1].effectivePeriodRange.startInclusive)
        assertEquals(LocalDate.of(2026, 3, 15), rows[1].effectivePeriodRange.endInclusive)
        assertEquals(ReportPeriodKey.BillingCycle(isCurrent = true, startYear = 2025, endYear = 2026), rows[1].periodKey)
        assertEquals(258L, rows[1].coveredDays)

        val delta = rows[1].consumptionDelta!!
        assertTrue(delta.isDayNormalized)
        assertFalse(delta.isPartialPeriodExcluded)
        assertFalse(delta.showAbsoluteAlongsidePercent)
        assertEquals(BigDecimal("20.0"), delta.percentDelta)
    }

    @Test
    fun `partial period under 60 days suppresses percentage delta and sets exclusion flag`() {
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract()
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("4650")), // 2025: 365 d
            Reading(3L, 101L, LocalDate.of(2026, 2, 15), 3L, BigDecimal("5100")), // 2026: 45 d (< 60 d)
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 2, 15),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )

        val meterDelta = report.meterSections.first().multiYearComparison!!.rows[1].consumptionDelta!!
        assertNull(meterDelta.percentDelta)
        assertTrue(meterDelta.isPartialPeriodExcluded)
        assertFalse(meterDelta.isDayNormalized)

        val hhDelta = report.householdComparison!!.rows[1].costDelta!!
        assertNull(hhDelta.percentDelta)
        assertTrue(hhDelta.isPartialPeriodExcluded)
    }

    @Test
    fun `ongoing partial year normalizes percent while leap year retains absolute alongside percent`() {
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract(baseEur = "0.00", workCt = "30.00")
        // Constant 10 kWh/day across leap year 2024 (366 d -> 3660 kWh), 2025 (365 d -> 3650 kWh),
        // and 180 d in 2026 at 11 kWh/day (1980 kWh -> +10.0% day-normalized).
        val readings = listOf(
            Reading(1L, 101L, LocalDate.of(2024, 1, 1), 1L, BigDecimal("0")),
            Reading(2L, 101L, LocalDate.of(2025, 1, 1), 2L, BigDecimal("3660")),
            Reading(3L, 101L, LocalDate.of(2026, 1, 1), 3L, BigDecimal("7310")),
            Reading(4L, 101L, LocalDate.of(2026, 6, 30), 4L, BigDecimal("9290")), // 180 days: Jan 1..Jun 29
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = listOf(contract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 6, 30),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2024, 2025)),
        )

        val rows = report.meterSections.first().multiYearComparison!!.rows
        assertEquals(366L, rows[0].coveredDays)
        assertEquals(365L, rows[1].coveredDays)
        assertEquals(180L, rows[2].coveredDays)

        // 2024 (366 d) -> 2025 (365 d): leap year 1-day difference -> day-normalized 0.0%, keeps absolute visible
        val leapDelta = rows[1].consumptionDelta!!
        assertTrue(leapDelta.isDayNormalized)
        assertEquals(1L, leapDelta.dayCountDifference)
        assertTrue(leapDelta.showAbsoluteAlongsidePercent)
        assertEquals(BigDecimal("-10.000"), leapDelta.absoluteDelta)
        assertEquals(BigDecimal("0.0"), leapDelta.percentDelta)

        // 2025 (365 d) -> 2026 (180 d): true partial year -> day-normalized +10.0%, suppresses raw abs alongside %
        val ytdDelta = rows[2].consumptionDelta!!
        assertTrue(ytdDelta.isDayNormalized)
        assertEquals(185L, ytdDelta.dayCountDifference)
        assertFalse(ytdDelta.showAbsoluteAlongsidePercent)
        assertEquals(BigDecimal("10.0"), ytdDelta.percentDelta)
    }

    @Test
    fun `newly added priced household meter in second year protects household delta while individual meter still compares`() {
        val elec = singleElectricityMeter(id = 1L, supplyPointId = 10L)
        val water = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 20L,
                name = "Kaltwasser",
                meterType = MeterType.WATER_COLD,
                meterNumber = "W-01",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.WATER_VOLUME, sortOrder = 0),
            ),
        )
        val elecContract = singleElectricityContract(contractId = 1L, supplyPointId = 10L, baseEur = "10.00", workCt = "30.00")
        val waterContract = ContractWithPeriods(
            contract = Contract(
                id = 2L,
                supplyPointId = 20L,
                providerName = "Wasserwerk",
                tariffName = "Standard",
                createdAtEpochMillis = 2L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 21L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("5.00"),
                    waterPriceEurPerM3 = BigDecimal("2.50"),
                    wastewaterPriceEurPerM3 = BigDecimal("2.50"),
                ),
            ),
        )
        val readings = listOf(
            // Electricity present in both 2025 and 2026 (unchanged 2000 kWh)
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("3000")),
            Reading(3L, 101L, LocalDate.of(2027, 1, 1), 3L, BigDecimal("5000")),
            // Water newly added in 2026 only (100 m3 -> 60 + 500 = 560 EUR -> 5.60 EUR/m3)
            Reading(4L, 201L, LocalDate.of(2026, 1, 1), 4L, BigDecimal("0")),
            Reading(5L, 201L, LocalDate.of(2027, 1, 1), 5L, BigDecimal("100")),
        )

        val report = BuildAnnualReportUseCase.build(
            allMeters = listOf(elec, water),
            allReadings = readings,
            allContracts = listOf(elecContract, waterContract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )

        // Household total cost jumps from 720 -> 1280 because water is new: protected via isPartialPeriodExcluded!
        val hhDelta = report.householdComparison!!.rows[1].costDelta!!
        assertNull(hhDelta.percentDelta)
        assertTrue(hhDelta.isPartialPeriodExcluded)

        // Electricity's own meter table still calculates independently: 0.0%
        val elecComp = report.meterSections.first { it.meterId == 1L }.multiYearComparison!!
        assertEquals(BigDecimal("0.0"), elecComp.rows[1].consumptionDelta?.percentDelta)
        assertFalse(elecComp.rows[1].consumptionDelta!!.isPartialPeriodExcluded)

        // Water effective price is in EUR/m3
        val waterSection = report.meterSections.first { it.meterId == 2L }
        assertEquals(EffectiveUnitPrice(BigDecimal("5.60"), EffectivePriceUnit.EUR_PER_M3), waterSection.effectiveUnitPrice)
    }

    @Test
    fun `balcony solar stays excluded from household totals and has dedicated positive polarity multi-year series`() {
        val elec = singleElectricityMeter(id = 1L, supplyPointId = 10L)
        val bkw = MeterWithRegisters(
            meter = Meter(
                id = 9L,
                supplyPointId = 90L,
                name = "Balkonkraftwerk Süd",
                meterType = MeterType.BALCONY_SOLAR,
                meterNumber = "BKW-09",
                createdAtEpochMillis = 9L,
            ),
            registers = listOf(
                MeterRegister(id = 901L, meterId = 9L, role = RegisterRole.SOLAR_GENERATION, sortOrder = 0),
            ),
        )
        val elecContract = singleElectricityContract(contractId = 1L, supplyPointId = 10L, baseEur = "10.00", workCt = "30.00")
        val readings = listOf(
            // Electricity: 2025 & 2026 -> 2000 kWh each (720 EUR each)
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("3000")),
            Reading(3L, 101L, LocalDate.of(2027, 1, 1), 3L, BigDecimal("5000")),
            // BKW: 2025 = 500 kWh (150 EUR @ 30 ct auto fallback), 2026 = 600 kWh (180 EUR, +20.0%)
            Reading(4L, 901L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("0")),
            Reading(5L, 901L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("500")),
            Reading(6L, 901L, LocalDate.of(2027, 1, 1), 3L, BigDecimal("1100")),
        )

        val reportWithoutBkw = BuildAnnualReportUseCase.build(
            allMeters = listOf(elec),
            allReadings = readings.filter { it.registerId != 901L },
            allContracts = listOf(elecContract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )
        val reportWithBkw = BuildAnnualReportUseCase.build(
            allMeters = listOf(elec, bkw),
            allReadings = readings,
            allContracts = listOf(elecContract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = LocalDate.of(2026, 12, 31),
            comparisonSpec = ReportComparisonSpec.CalendarYears(setOf(2025)),
        )

        // Household multi-year totals remain 100% identical with or without BKW
        val hhWithBkw = requireNotNull(reportWithBkw.householdComparison)
        assertEquals(
            requireNotNull(reportWithoutBkw.householdComparison).rows.map { it.totalNetCostEur },
            hhWithBkw.rows.map { it.totalNetCostEur },
        )
        assertEquals(BigDecimal("150.00"), hhWithBkw.rows[0].totalSolarSavingsEur)
        assertEquals(BigDecimal("180.00"), hhWithBkw.rows[1].totalSolarSavingsEur)
        assertEquals(BigDecimal("20.0"), hhWithBkw.rows[1].solarSavingsDelta?.percentDelta)

        // BKW section carries its own positive-polarity comparison series
        val bkwSection = reportWithBkw.meterSections.first { it.meterType == MeterType.BALCONY_SOLAR }
        assertNull(bkwSection.effectiveUnitPrice)
        val bkwComp = bkwSection.multiYearComparison!!
        assertTrue(bkwComp.isPositivePolarity)
        assertEquals(2, bkwComp.rows.size)
        assertEquals(BigDecimal("500.000"), bkwComp.rows[0].totalConsumptionRaw)
        assertEquals(BigDecimal("150.00"), bkwComp.rows[0].solarSavingsEur)
        assertEquals(BigDecimal("600.000"), bkwComp.rows[1].totalConsumptionRaw)
        assertEquals(BigDecimal("180.00"), bkwComp.rows[1].solarSavingsEur)
        assertEquals(BigDecimal("100.000"), bkwComp.rows[1].consumptionDelta?.absoluteDelta)
        assertEquals(BigDecimal("20.0"), bkwComp.rows[1].consumptionDelta?.percentDelta)
        assertEquals(BigDecimal("30.00"), bkwComp.rows[1].solarSavingsDelta?.absoluteDelta)
        assertEquals(BigDecimal("20.0"), bkwComp.rows[1].solarSavingsDelta?.percentDelta)
    }

    @Test
    fun `smart default helpers preselect primaryYear minus one only when measured data exists`() {
        val meter = singleElectricityMeter()
        val contract = singleElectricityContract(anchorMonth = 1, anchorDay = 1)
        val asOf = LocalDate.of(2026, 6, 15)

        val readingsWith2025Data = listOf(
            Reading(1L, 101L, LocalDate.of(2025, 1, 1), 1L, BigDecimal("1000")),
            Reading(2L, 101L, LocalDate.of(2026, 1, 1), 2L, BigDecimal("3000")),
            Reading(3L, 101L, LocalDate.of(2026, 6, 1), 3L, BigDecimal("4000")),
        )
        val yearsWith2025 = BuildAnnualReportUseCase.discoverAvailableYears(readingsWith2025Data, asOf)
        assertEquals(
            setOf(2025),
            BuildAnnualReportUseCase.resolveDefaultComparisonYears(
                allMeters = listOf(meter),
                allReadings = readingsWith2025Data,
                scope = ReportScope.AllActiveMeters,
                primaryYear = 2026,
                availableYears = yearsWith2025,
                asOfDate = asOf,
            ),
        )
        assertTrue(
            BuildAnnualReportUseCase.hasMeasuredDataForPreviousCycle(
                allMeters = listOf(meter),
                allReadings = readingsWith2025Data,
                allContracts = listOf(contract),
                scope = ReportScope.AllActiveMeters,
                asOfDate = asOf,
            ),
        )

        // Only 2026 readings -> no 2025 measured data
        val readings2026Only = listOf(
            Reading(1L, 101L, LocalDate.of(2026, 1, 1), 1L, BigDecimal("3000")),
            Reading(2L, 101L, LocalDate.of(2026, 6, 1), 2L, BigDecimal("4000")),
        )
        val years2026Only = BuildAnnualReportUseCase.discoverAvailableYears(readings2026Only, asOf)
        assertEquals(
            emptySet<Int>(),
            BuildAnnualReportUseCase.resolveDefaultComparisonYears(
                allMeters = listOf(meter),
                allReadings = readings2026Only,
                scope = ReportScope.AllActiveMeters,
                primaryYear = 2026,
                availableYears = years2026Only,
                asOfDate = asOf,
            ),
        )
        assertFalse(
            BuildAnnualReportUseCase.hasMeasuredDataForPreviousCycle(
                allMeters = listOf(meter),
                allReadings = readings2026Only,
                allContracts = listOf(contract),
                scope = ReportScope.AllActiveMeters,
                asOfDate = asOf,
            ),
        )
    }
}
