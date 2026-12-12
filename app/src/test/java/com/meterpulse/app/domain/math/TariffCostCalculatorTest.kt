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
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TariffCostCalculatorTest {

    @Test
    fun `tariff price change splits reading day-accurately without altering historical periods`() {
        // 10 kWh/day across June 16..July 16 (30 days): 15 days in June @ 30ct, 15 days in July @ 40ct
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 6, 16) to "2660.000", // 166d * 10
            LocalDate.of(2026, 7, 16) to "2960.000", // 30d * 10
        )

        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 10L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 30),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 7, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("15.50"),
                    workPriceCtPerKwh = BigDecimal("40.00"),
                ),
            ),
        )

        // Historical period (March 2026) remains strictly at 30 ct + 12.00 EUR
        val march = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 3)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
        )
        assertEquals(CostCalculationStatus.COMPLETE, march.status)
        assertEquals(BigDecimal("310.000"), march.totalRawConsumption)
        assertEquals(BigDecimal("93.00"), march.energyCostEur)
        assertEquals(BigDecimal("12.00"), march.baseCostEur)
        assertEquals(BigDecimal("105.00"), march.netCostEur)

        // Cross-boundary window June 16..July 15 (15 days June + 15 days July)
        val cross = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2026, 6, 16), LocalDate.of(2026, 7, 15)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
        )
        assertEquals(CostCalculationStatus.COMPLETE, cross.status)
        assertEquals(2, cross.slices.size)
        // Energy: 150 * 0.30 (45.00) + 150 * 0.40 (60.00) = 105.00
        assertEquals(BigDecimal("105.00"), cross.energyCostEur)
        // Base: 15/30 * 12.00 (6.00) + 15/31 * 15.50 (7.50) = 13.50
        assertEquals(BigDecimal("13.50"), cross.baseCostEur)
        assertEquals(BigDecimal("118.50"), cross.netCostEur)
    }

    @Test
    fun `provider switch resolves across multiple contracts on the same supply point and rejects overlaps`() {
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2025, 12, 16) to "1000.000",
            LocalDate.of(2026, 1, 16) to "1310.000", // 31 days @ 10 kWh/day
        )

        val providerA = ContractWithPeriods(
            contract = baseContract(id = 1L, provider = "Alter Versorger"),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 100L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("15.50"),
                    workPriceCtPerKwh = BigDecimal("35.00"),
                ),
            ),
        )
        val providerB = ContractWithPeriods(
            contract = baseContract(id = 2L, provider = "Neuer Versorger"),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 200L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("12.40"),
                    workPriceCtPerKwh = BigDecimal("28.00"),
                ),
            ),
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2025, 12, 16), LocalDate.of(2026, 1, 15)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(providerA, providerB),
        )
        assertEquals(CostCalculationStatus.COMPLETE, result.status)
        assertEquals(2, result.slices.size)
        // Dec 16..31 = 16d * 10 * 0.35 = 56.00; Jan 1..15 = 15d * 10 * 0.28 = 42.00 -> 98.00
        assertEquals(BigDecimal("98.00"), result.energyCostEur)
        // Base: 16/31 * 15.50 (8.00) + 15/31 * 12.40 (6.00) = 14.00
        assertEquals(BigDecimal("14.00"), result.baseCostEur)
        assertEquals(BigDecimal("112.00"), result.netCostEur)

        // Overlapping contracts across provider switch -> typed overlap error without exception
        val overlappingB = providerB.copy(
            tariffPeriods = listOf(
                providerB.tariffPeriods.single().copy(validFrom = LocalDate.of(2025, 12, 31)),
            ),
        )
        val overlapResult = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2025, 12, 16), LocalDate.of(2026, 1, 15)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(providerA, overlappingB),
        )
        assertEquals(CostCalculationStatus.OVERLAPPING_TARIFF_PERIODS, overlapResult.status)
        assertEquals(1, overlapResult.overlapIssues.size)
        assertNull(overlapResult.netCostEur)
        assertEquals(BigDecimal("310.000"), overlapResult.totalRawConsumption)
    }

    @Test
    fun `annual bonus is credited at most once per billing year across multiple tariff periods`() {
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2027, 1, 1) to "4650.000", // 3650 kWh @ 10/day
        )

        // Two tariff periods within the SAME billing year 2026, BOTH carrying annualBonusEur = 120.00
        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L, startMonth = 1, startDay = 1),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 30),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    annualBonusEur = BigDecimal("120.00"),
                ),
                TariffPeriod(
                    id = 2L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 7, 1),
                    validUntil = LocalDate.of(2026, 12, 31),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    annualBonusEur = BigDecimal("120.00"),
                ),
            ),
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofYear(2026),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
        )

        assertEquals(CostCalculationStatus.COMPLETE, result.status)
        // Bonus MUST be 120.00 EUR, NEVER 240.00 EUR!
        assertEquals(BigDecimal("120.00"), result.bonusCreditEur)
        // Energy: 3650 * 0.30 = 1095.00; Base: 12 * 10 = 120.00; Gross = 1095 + 120 - 120 = 1095.00
        assertEquals(BigDecimal("1095.00"), result.grossCostEur)
        assertEquals(BigDecimal("1095.00"), result.netCostEur)

        // Two separate billing years (2025 + 2026) -> 1x per billing year = 240.00 EUR
        val twoYearTimeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2025, 1, 1) to "1000.000",
            LocalDate.of(2027, 1, 1) to "8300.000",
        )
        val twoYearContract = ContractWithPeriods(
            contract = baseContract(id = 1L, startMonth = 1, startDay = 1),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    annualBonusEur = BigDecimal("120.00"),
                ),
            ),
        )
        val twoYearResult = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 31)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to twoYearTimeline),
            contracts = listOf(twoYearContract),
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
        )
        assertEquals(BigDecimal("240.00"), twoYearResult.bonusCreditEur)
    }

    @Test
    fun `monthly, quarterly, and yearly cost series aggregate consistently across replacement upgrade to PV`() {
        // Jan 1..Jun 30: old single-tariff meter (1.8.0) -> 181d * 10 = 1810 kWh
        // Jul 1..Dec 31: upgraded bidirectional PV meter (1.8.0 import + 2.8.0 feed-in) -> 184d * 10 import, 184d * 5 feed-in
        val oldImport = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "1000.000",
            LocalDate.of(2026, 7, 1) to "2810.000",
        )
        val newImport = singleSeries(
            RegisterRole.GRID_IMPORT,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 7, 1) to "0.000",
            LocalDate.of(2027, 1, 1) to "1840.000",
        )
        val newFeedIn = singleSeries(
            RegisterRole.PV_FEED_IN,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 7, 1) to "0.000",
            LocalDate.of(2027, 1, 1) to "920.000",
        )
        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    feedInTariffCtPerKwh = BigDecimal("10.00"),
                ),
            ),
        )
        val timelines = mapOf(
            RegisterRole.SINGLE_TARIFF to oldImport,
            RegisterRole.GRID_IMPORT to newImport,
            RegisterRole.PV_FEED_IN to newFeedIn,
        )

        val quarters = TariffCostCalculator.quarterlyCosts(
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            timelinesByRole = timelines,
            contracts = listOf(contract),
            fromQuarter = YearQuarter(2026, 1),
            toQuarter = YearQuarter(2026, 4),
        )
        assertEquals(4, quarters.size)
        // Q1 (90d): 900*0.30 + 30 = 300.00; Q3 (92d): 920*0.30 + 30 - 460*0.10 = 260.00
        assertEquals(BigDecimal("300.00"), quarters[0].netCostEur)
        assertEquals(BigDecimal("260.00"), quarters[2].netCostEur)

        val year = TariffCostCalculator.yearlyCosts(
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            timelinesByRole = timelines,
            contracts = listOf(contract),
            fromYear = 2026,
            toYear = 2026,
        ).single()
        // Total import = 3650 * 0.30 = 1095.00; Base = 120.00; Feed-in = 920 * 0.10 = 92.00 -> Net = 1123.00
        assertEquals(BigDecimal("3650.000"), year.totalRawConsumption)
        assertEquals(BigDecimal("1123.00"), year.netCostEur)
    }

    @Test
    fun `missing contracts return raw consumption cleanly without throwing`() {
        val timeline = singleSeries(
            RegisterRole.GAS_VOLUME,
            MeasurementUnit.CUBIC_METER,
            LocalDate.of(2026, 1, 1) to "500.000",
            LocalDate.of(2026, 2, 1) to "655.000",
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 1)),
            meterType = MeterType.GAS,
            timelinesByRole = mapOf(RegisterRole.GAS_VOLUME to timeline),
            contracts = emptyList(),
        )

        assertEquals(CostCalculationStatus.NO_TARIFF_DATA, result.status)
        assertFalse(result.hasCosts)
        assertEquals(MeasurementUnit.CUBIC_METER, result.nativeUnit)
        assertEquals(BigDecimal("155.000"), result.totalRawConsumption)
        assertEquals(BigDecimal("5.000"), result.dailyAverageRaw)
        assertNull(result.gasThermalKwh)
        assertNull(result.netCostEur)
    }

    @Test
    fun `gas tariff without z or Hs returns raw m3 cleanly and typed missing-factor status`() {
        val timeline = singleSeries(
            RegisterRole.GAS_VOLUME,
            MeasurementUnit.CUBIC_METER,
            LocalDate.of(2026, 1, 1) to "500.000",
            LocalDate.of(2026, 2, 1) to "600.000",
        )
        val contractWithoutFactors = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("14.00"),
                    workPriceCtPerKwh = BigDecimal("10.50"),
                    gasZFactor = null,
                    gasCalorificValueHs = null,
                ),
            ),
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 1)),
            meterType = MeterType.GAS,
            timelinesByRole = mapOf(RegisterRole.GAS_VOLUME to timeline),
            contracts = listOf(contractWithoutFactors),
        )

        assertEquals(CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS, result.status)
        assertEquals(BigDecimal("100.000"), result.totalRawConsumption)
        assertNull(result.gasThermalKwh)
        assertNull(result.netCostEur)
    }

    @Test
    fun `gas z and Hs change mid-interval splits m3 before thermal conversion`() {
        // 10 m3/day across Jan 22..Feb 11 (20 days): 10 days Jan (100 m3), 10 days Feb (100 m3)
        val timeline = singleSeries(
            RegisterRole.GAS_VOLUME,
            MeasurementUnit.CUBIC_METER,
            LocalDate.of(2026, 1, 22) to "1000.000",
            LocalDate.of(2026, 2, 11) to "1200.000",
        )
        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 1, 31),
                    basePriceEurPerMonth = BigDecimal.ZERO,
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.9500"),
                    gasCalorificValueHs = BigDecimal("11.000"), // 100 * 0.95 * 11 = 1045 kWh -> 104.50 EUR
                ),
                TariffPeriod(
                    id = 2L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 2, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal.ZERO,
                    workPriceCtPerKwh = BigDecimal("12.00"),
                    gasZFactor = BigDecimal("0.9600"),
                    gasCalorificValueHs = BigDecimal("11.500"), // 100 * 0.96 * 11.5 = 1104 kWh -> 132.48 EUR
                ),
            ),
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2026, 1, 22), LocalDate.of(2026, 2, 10)),
            meterType = MeterType.GAS,
            timelinesByRole = mapOf(RegisterRole.GAS_VOLUME to timeline),
            contracts = listOf(contract),
        )
        assertEquals(CostCalculationStatus.COMPLETE, result.status)
        assertEquals(BigDecimal("200.000"), result.totalRawConsumption)
        assertEquals(BigDecimal("2149.000"), result.gasThermalKwh)
        assertEquals(BigDecimal("236.98"), result.energyCostEur)
        assertEquals(BigDecimal("236.98"), result.netCostEur)
    }

    @Test
    fun `dual tariff HT and NT applies independent reading dates and charges shared base fee once`() {
        val htTimeline = singleSeries(
            RegisterRole.HIGH_TARIFF_HT,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 1, 1) to "5000.000",
            LocalDate.of(2026, 2, 1) to "5200.000", // 200 kWh HT
        )
        val ntTimeline = singleSeries(
            RegisterRole.LOW_TARIFF_NT,
            MeasurementUnit.KWH,
            LocalDate.of(2025, 12, 16) to "3000.000",
            LocalDate.of(2026, 2, 16) to "3620.000", // 62d * 10 kWh/day -> Jan = 310 kWh NT
        )

        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    workPriceHtCtPerKwh = BigDecimal("35.00"), // 200 * 0.35 = 70.00
                    workPriceNtCtPerKwh = BigDecimal("22.00"), // 310 * 0.22 = 68.20
                ),
            ),
        )

        val jan = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 1)),
            meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
            timelinesByRole = mapOf(
                RegisterRole.HIGH_TARIFF_HT to htTimeline,
                RegisterRole.LOW_TARIFF_NT to ntTimeline,
            ),
            contracts = listOf(contract),
        )

        assertEquals(CostCalculationStatus.COMPLETE, jan.status)
        assertEquals(BigDecimal("510.000"), jan.totalRawConsumption)
        assertEquals(BigDecimal("70.00"), jan.htCostEur)
        assertEquals(BigDecimal("68.20"), jan.ntCostEur)
        assertEquals(BigDecimal("138.20"), jan.energyCostEur)
        // Shared Grundpreis counted strictly ONCE
        assertEquals(BigDecimal("15.00"), jan.baseCostEur)
        assertEquals(BigDecimal("153.20"), jan.netCostEur)
    }

    @Test
    fun `bidirectional PV credits feed-in EEG tariff against import cost and supports net surplus`() {
        val importTimeline = singleSeries(
            RegisterRole.GRID_IMPORT,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 6, 1) to "1000.000",
            LocalDate.of(2026, 7, 1) to "1100.000", // 100 kWh import @ 30ct = 30.00
        )
        val feedInTimeline = singleSeries(
            RegisterRole.PV_FEED_IN,
            MeasurementUnit.KWH,
            LocalDate.of(2026, 6, 1) to "2000.000",
            LocalDate.of(2026, 7, 1) to "2800.000", // 800 kWh feed-in @ 8.11ct = 64.88
        )

        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                    feedInTariffCtPerKwh = BigDecimal("8.11"),
                ),
            ),
        )

        val june = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 6)),
            meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            timelinesByRole = mapOf(
                RegisterRole.GRID_IMPORT to importTimeline,
                RegisterRole.PV_FEED_IN to feedInTimeline,
            ),
            contracts = listOf(contract),
        )

        assertEquals(CostCalculationStatus.COMPLETE, june.status)
        assertEquals(BigDecimal("30.00"), june.energyCostEur)
        assertEquals(BigDecimal("12.00"), june.baseCostEur)
        assertEquals(BigDecimal("42.00"), june.grossCostEur)
        assertEquals(BigDecimal("64.88"), june.feedInCreditEur)
        // Net cost is negative (-22.88 EUR surplus!)
        assertEquals(BigDecimal("-22.88"), june.netCostEur)
    }

    @Test
    fun `water charges wastewater for cold water but always excludes wastewater for garden water`() {
        val timeline = singleSeries(
            RegisterRole.WATER_VOLUME,
            MeasurementUnit.CUBIC_METER,
            LocalDate.of(2026, 5, 1) to "100.000",
            LocalDate.of(2026, 6, 1) to "110.000", // 10 m3
        )
        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("5.00"),
                    waterPriceEurPerM3 = BigDecimal("2.40"),
                    wastewaterPriceEurPerM3 = BigDecimal("3.10"),
                    excludeWastewater = false, // Left false intentionally to test WATER_GARDEN default enforcement!
                ),
            ),
        )

        val cold = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 5)),
            meterType = MeterType.WATER_COLD,
            timelinesByRole = mapOf(RegisterRole.WATER_VOLUME to timeline),
            contracts = listOf(contract),
        )
        assertEquals(BigDecimal("24.00"), cold.freshWaterCostEur)
        assertEquals(BigDecimal("31.00"), cold.wastewaterCostEur)
        assertEquals(BigDecimal("60.00"), cold.netCostEur) // 24 + 31 + 5

        val garden = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2026, 5)),
            meterType = MeterType.WATER_GARDEN,
            timelinesByRole = mapOf(RegisterRole.WATER_VOLUME to timeline),
            contracts = listOf(contract),
        )
        assertEquals(BigDecimal("24.00"), garden.freshWaterCostEur)
        assertEquals(BigDecimal("0.00"), garden.wastewaterCostEur)
        assertEquals(BigDecimal("29.00"), garden.netCostEur) // 24 + 0 + 5
    }

    @Test
    fun `leap year base fee equals exactly 12 monthly base fees and February equals exactly 1`() {
        val timeline = singleSeries(
            RegisterRole.SINGLE_TARIFF,
            MeasurementUnit.KWH,
            LocalDate.of(2024, 1, 1) to "1000.000",
            LocalDate.of(2025, 1, 1) to "1000.000",
        )
        val contract = ContractWithPeriods(
            contract = baseContract(id = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2024, 1, 1),
                    basePriceEurPerMonth = BigDecimal("14.90"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        val fullLeapYear = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofYear(2024),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
        )
        assertEquals(BigDecimal("178.80"), fullLeapYear.baseCostEur) // 12 * 14.90

        val feb2024 = TariffCostCalculator.calculatePeriodCost(
            range = DateRange.ofMonth(YearMonth.of(2024, 2)),
            meterType = MeterType.ELECTRICITY_SINGLE,
            timelinesByRole = mapOf(RegisterRole.SINGLE_TARIFF to timeline),
            contracts = listOf(contract),
        )
        assertEquals(BigDecimal("14.90"), feb2024.baseCostEur)
        assertTrue(feb2024.hasCosts)
    }

    private fun baseContract(
        id: Long,
        provider: String = "Stadtwerke",
        startMonth: Int = 1,
        startDay: Int = 1,
    ): Contract = Contract(
        id = id,
        supplyPointId = 1L,
        providerName = provider,
        tariffName = "Standard",
        billingCycleStartMonth = startMonth,
        billingCycleStartDay = startDay,
        createdAtEpochMillis = 1L,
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
