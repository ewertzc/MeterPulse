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
            assertTrue(sec.readingRows.isEmpty())
        }
    }
}
