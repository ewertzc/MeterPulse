package com.meterpulse.app.domain.billing

import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvaluateUtilityBillUseCaseTest {

    private val year2025 = DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31))

    @Test
    fun `exact electricity bill returns MATCH with zero deviations and accurate balance`() {
        val meter = singleElectricityMeter()
        // 3000 kWh over full 2025 (reading on 2025-01-01 to 2026-01-01 = exact 365 days, zero interpolation)
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 1), "13000"),
        )
        // Expected cost: 3000 * 0.30 = 900.00 + 12 * 15.00 = 180.00 -> 1080.00 €
        // Expected prepayments: 12 * 100.00 = 1200.00 € -> expected balance +120.00 € (Guthaben)
        val cwp = electricityContract(
            workPriceCt = "30.00",
            baseEurPerMonth = "15.00",
            monthlyPrepayEur = "100.00",
        )

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3015"), // +0.5% <= 2%
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1083.50"), // +3.50 € <= 5 €
                billedPrepaymentsEur = BigDecimal("1200.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.MATCH, result.verdict)
        assertEquals(365L, result.totalDays)
        assertEquals(365L, result.coveredDays)
        assertFalse(result.isInterpolated)
        assertEquals(BigDecimal("3000.000"), result.consumption.expected)
        assertEquals(BigDecimal("1080.00"), result.grossCost.expected)
        assertEquals(BigDecimal("1200.00"), result.prepayments.expected)
        assertEquals(BigDecimal("120.00"), result.balance.expected)
        assertEquals(BigDecimal("116.50"), result.balance.billed)
        assertEquals(BigDecimal("-3.50"), result.balance.delta)
        assertTrue(result.findings.isEmpty())
    }

    @Test
    fun `consumption deviation triggers CHECK_REQUIRED without false tariff finding when cost tracks usage`() {
        val meter = singleElectricityMeter()
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 1), "13000"), // 3000 kWh expected
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "15.00", monthlyPrepayEur = "100.00")

        // Bill claims 3600 kWh (+20%) and 1260.00 € (+16.7%, exact 3600*0.30 + 180)
        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3600"),
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1260.00"),
                billedPrepaymentsEur = BigDecimal("1200.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.CHECK_REQUIRED, result.verdict)
        assertTrue(result.findings.any { it is BillCheckFinding.ConsumptionDeviation })
        assertFalse(
            "Should not emit TariffOrPriceDeviation when cost scales proportionally with usage",
            result.findings.any { it is BillCheckFinding.TariffOrPriceDeviation },
        )
    }

    @Test
    fun `matching consumption with higher cost triggers TariffOrPriceDeviation with consumptionMatched true`() {
        val meter = singleElectricityMeter()
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 1), "13000"), // 3000 kWh -> 1080 €
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "15.00", monthlyPrepayEur = "100.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3000"),
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1210.00"), // +130 € (+12%) despite identical kWh!
                billedPrepaymentsEur = BigDecimal("1200.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.CHECK_REQUIRED, result.verdict)
        val tariffFinding = result.findings.filterIsInstance<BillCheckFinding.TariffOrPriceDeviation>().single()
        assertTrue(tariffFinding.consumptionMatched)
        assertEquals(BigDecimal("130.00"), tariffFinding.costDeltaEur)
        assertEquals(DeviationDirection.HIGHER_ON_BILL, tariffFinding.direction)
        assertEquals(BillCheckFindingSeverity.CRITICAL, tariffFinding.severity)
    }

    @Test
    fun `prepayment deviation over 5 EUR triggers CHECK_REQUIRED and PrepaymentDeviation`() {
        val meter = singleElectricityMeter()
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 1), "13000"),
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "15.00", monthlyPrepayEur = "100.00")

        // 11 installments credited instead of 12 (-100 €)
        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3000"),
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1080.00"),
                billedPrepaymentsEur = BigDecimal("1100.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.CHECK_REQUIRED, result.verdict)
        val prepayFinding = result.findings.filterIsInstance<BillCheckFinding.PrepaymentDeviation>().single()
        assertEquals(BigDecimal("-100.00"), prepayFinding.deltaEur)
        assertEquals(DeviationDirection.LOWER_ON_BILL, prepayFinding.direction)
        assertEquals(BillCheckFindingSeverity.CRITICAL, prepayFinding.severity)
    }

    @Test
    fun `minor cost and prepayment deviations return MINOR_DEVIATION`() {
        val meter = singleElectricityMeter()
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 1), "13000"), // 1080.00 €
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "15.00", monthlyPrepayEur = "100.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3000"),
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1100.00"), // +20 € (1.9%, <= 25 € and <= 5%)
                billedPrepaymentsEur = BigDecimal("1197.00"), // -3 € (<= 5 €)
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.MINOR_DEVIATION, result.verdict)
        assertEquals(BillCheckDimensionVerdict.MINOR_DEVIATION, result.grossCost.verdict)
        assertEquals(BillCheckDimensionVerdict.MINOR_DEVIATION, result.prepayments.verdict)
    }

    @Test
    fun `gas evaluation supports both thermal kWh and raw m3 and defaults cleanly`() {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 2,
                supplyPointId = 200,
                name = "Gas",
                meterType = MeterType.GAS,
                meterNumber = "GAS-200",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 20, meterId = 2, role = RegisterRole.GAS_VOLUME, unit = MeasurementUnit.CUBIC_METER),
            ),
        )
        // 1000 m³ * z=0.95 * Hs=11.2 = 10640 kWh
        // Cost: 10640 * 0.10 = 1064.00 + 12 * 15.00 = 180.00 -> 1244.00 €
        val readings = listOf(
            reading(1, 20, LocalDate.of(2025, 1, 1), "5000"),
            reading(2, 20, LocalDate.of(2026, 1, 1), "6000"),
        )
        val cwpWithFactors = ContractWithPeriods(
            contract = Contract(
                id = 20,
                supplyPointId = 200,
                providerName = "GasCo",
                tariffName = "Gas 12",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 201,
                    contractId = 20,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("110.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.20"),
                ),
            ),
        )

        assertEquals(
            MeasurementUnit.KWH,
            EvaluateUtilityBillUseCase.resolveDefaultConsumptionUnit(MeterType.GAS, cwpWithFactors, year2025),
        )

        // Compare in kWh
        val kwhResult = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 20,
                supplyPointId = 200,
                range = year2025,
                billedConsumptionTotal = BigDecimal("10640"),
                billedConsumptionUnit = MeasurementUnit.KWH,
                billedGrossCostEur = BigDecimal("1244.00"),
            ),
            meterType = MeterType.GAS,
            targetContract = cwpWithFactors,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )
        assertEquals(BillCheckVerdict.MATCH, kwhResult.verdict)
        assertEquals(MeasurementUnit.KWH, kwhResult.consumptionUnit)
        assertEquals(BigDecimal("1000.000"), kwhResult.expectedGasRawM3)
        assertEquals(BigDecimal("10640.000"), kwhResult.expectedGasThermalKwh)

        // Compare in m³
        val m3Result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 20,
                supplyPointId = 200,
                range = year2025,
                billedConsumptionTotal = BigDecimal("1000"),
                billedConsumptionUnit = MeasurementUnit.CUBIC_METER,
            ),
            meterType = MeterType.GAS,
            targetContract = cwpWithFactors,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )
        assertEquals(BillCheckVerdict.MATCH, m3Result.verdict)
        assertEquals(MeasurementUnit.CUBIC_METER, m3Result.consumptionUnit)
        assertEquals(BigDecimal("1000.000"), m3Result.consumption.expected)

        // Missing z/Hs falls back to m³ as default unit and flags missing factors if kWh is queried
        val cwpNoFactors = cwpWithFactors.copy(
            tariffPeriods = listOf(
                cwpWithFactors.tariffPeriods.first().copy(gasZFactor = null, gasCalorificValueHs = null),
            ),
        )
        assertEquals(
            MeasurementUnit.CUBIC_METER,
            EvaluateUtilityBillUseCase.resolveDefaultConsumptionUnit(MeterType.GAS, cwpNoFactors, year2025),
        )
        val missingFactorsKwh = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 20,
                supplyPointId = 200,
                range = year2025,
                billedConsumptionTotal = BigDecimal("10640"),
                billedConsumptionUnit = MeasurementUnit.KWH,
            ),
            meterType = MeterType.GAS,
            targetContract = cwpNoFactors,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )
        assertEquals(BillCheckVerdict.INSUFFICIENT_DATA, missingFactorsKwh.verdict)
        assertTrue(
            missingFactorsKwh.findings.any {
                it is BillCheckFinding.IncompleteTariffCoverage &&
                    it.costStatus == CostCalculationStatus.MISSING_GAS_CONVERSION_FACTORS
            },
        )
    }

    @Test
    fun `swapped HT and NT registers with zero total deviation MUST NOT return MATCH`() {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 3,
                supplyPointId = 300,
                name = "HT/NT Strom",
                meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
                meterNumber = "DUAL-300",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 31, meterId = 3, role = RegisterRole.HIGH_TARIFF_HT, unit = MeasurementUnit.KWH),
                MeterRegister(id = 32, meterId = 3, role = RegisterRole.LOW_TARIFF_NT, unit = MeasurementUnit.KWH),
            ),
        )
        // Expected: HT = 2500 kWh, NT = 1000 kWh (Total = 3500 kWh)
        val readings = listOf(
            reading(1, 31, LocalDate.of(2025, 1, 1), "10000"),
            reading(2, 31, LocalDate.of(2026, 1, 1), "12500"),
            reading(3, 32, LocalDate.of(2025, 1, 1), "5000"),
            reading(4, 32, LocalDate.of(2026, 1, 1), "6000"),
        )
        val cwp = ContractWithPeriods(
            contract = Contract(
                id = 30,
                supplyPointId = 300,
                providerName = "DualPower",
                tariffName = "Tag/Nacht",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 301,
                    contractId = 30,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 12, 31),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("100.00"),
                    workPriceHtCtPerKwh = BigDecimal("35.00"),
                    workPriceNtCtPerKwh = BigDecimal("25.00"),
                ),
            ),
        )

        // Swapped on bill: HT = 1000, NT = 2500 -> total is 3500 (0.0% total delta!)
        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 30,
                supplyPointId = 300,
                range = year2025,
                billedConsumptionHtKwh = BigDecimal("1000"),
                billedConsumptionNtKwh = BigDecimal("2500"),
            ),
            meterType = MeterType.ELECTRICITY_DUAL_HT_NT,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckDimensionVerdict.MATCH, result.consumption.verdict)
        assertEquals(BillCheckDimensionVerdict.CHECK_REQUIRED, result.htConsumption?.verdict)
        assertEquals(BillCheckDimensionVerdict.CHECK_REQUIRED, result.ntConsumption?.verdict)
        assertEquals(BillCheckVerdict.CHECK_REQUIRED, result.verdict)
        val splitFinding = result.findings.filterIsInstance<BillCheckFinding.HtNtRegisterDeviation>().single()
        assertTrue(splitFinding.totalMatchedDespiteSplit)
        assertEquals(BillCheckFindingSeverity.CRITICAL, splitFinding.severity)
    }

    @Test
    fun `partial coverage and boundary interpolation are accurately flagged`() {
        val meter = singleElectricityMeter()
        // Interval spans 2024-12-15 -> 2025-07-15 (interpolated at start, partial coverage in 2025)
        val readings = listOf(
            reading(1, 10, LocalDate.of(2024, 12, 15), "1000"),
            reading(2, 10, LocalDate.of(2025, 7, 15), "3120"),
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "10.00", monthlyPrepayEur = "80.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("2000"),
                billedConsumptionUnit = MeasurementUnit.KWH,
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertTrue(result.coveredDays < result.totalDays)
        assertEquals(195L, result.coveredDays) // Jan 1 .. Jul 14 inclusive
        assertTrue(result.isInterpolated)
        assertTrue(result.findings.any { it is BillCheckFinding.PartialReadingCoverage })
        assertTrue(result.findings.any { it is BillCheckFinding.BoundaryInterpolated })
    }

    @Test
    fun `zero readings in range returns INSUFFICIENT_DATA instead of false consumption mismatch`() {
        val meter = singleElectricityMeter()
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "10.00", monthlyPrepayEur = "80.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = cwp.contract.supplyPointId,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3000"),
                billedGrossCostEur = BigDecimal("1020.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = emptyList(),
        )

        assertEquals(BillCheckVerdict.INSUFFICIENT_DATA, result.verdict)
        assertNull(result.consumption.expected)
        assertNull(result.grossCost.expected)
        assertTrue(result.findings.any { it is BillCheckFinding.NoReadingsInPeriod })
    }

    @Test
    fun `annual bonus is deduplicated ONCE_PER_BILLING_YEAR even across mid-year price change and slight anchor drift`() {
        val meter = singleElectricityMeter()
        // Slightly shifted billing window: 2025-01-05 .. 2026-01-04 (365 days across anchor Jan 1)
        val shiftedRange = DateRange(LocalDate.of(2025, 1, 5), LocalDate.of(2026, 1, 4))
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 5), "10000"),
            reading(2, 10, LocalDate.of(2026, 1, 5), "13000"), // 3000 kWh
        )
        val cwp = ContractWithPeriods(
            contract = Contract(
                id = 40,
                supplyPointId = 100,
                providerName = "BonusPower",
                tariffName = "Fix 12",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 401,
                    contractId = 40,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = LocalDate.of(2025, 6, 30),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    annualBonusEur = BigDecimal("120.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
                TariffPeriod(
                    id = 402,
                    contractId = 40,
                    validFrom = LocalDate.of(2025, 7, 1),
                    validUntil = LocalDate.of(2026, 6, 30),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    annualBonusEur = BigDecimal("120.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 40,
                supplyPointId = 100,
                range = shiftedRange,
                billedGrossCostEur = BigDecimal("900.00"), // 3000*0.30=900 + 120 base - 120 bonus = 900.00 €
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BigDecimal("120.00"), result.breakdown.bonusCreditEur)
        assertEquals(BigDecimal("900.00"), result.grossCost.expected)
        assertEquals(BillCheckVerdict.MATCH, result.verdict)
    }

    @Test
    fun `ended contract defaults to exact contract duration and evaluates final bill`() {
        val meter = singleElectricityMeter()
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 3, 1), "5000"),
            reading(2, 10, LocalDate.of(2025, 10, 1), "6500"), // 1500 kWh over Mar 1..Sep 30 (7 full months)
        )
        val endedContract = ContractWithPeriods(
            contract = Contract(
                id = 50,
                supplyPointId = 100,
                providerName = "OldProvider",
                tariffName = "Alt-Tarif",
                isActive = false,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 501,
                    contractId = 50,
                    validFrom = LocalDate.of(2025, 3, 1),
                    validUntil = LocalDate.of(2025, 9, 30),
                    basePriceEurPerMonth = BigDecimal("10.00"), // 7 months = 70 €
                    monthlyPrepaymentEur = BigDecimal("80.00"), // 7 months = 560 €
                    workPriceCtPerKwh = BigDecimal("30.00"), // 1500 * 0.30 = 450 € -> total 520 €
                ),
            ),
        )

        val defaultPeriod = EvaluateUtilityBillUseCase.resolveDefaultPeriod(
            contractWithPeriods = endedContract,
            meterType = MeterType.ELECTRICITY_SINGLE,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
            asOfDate = LocalDate.of(2026, 2, 1),
        )

        assertEquals(BillCheckPeriodPresetKind.CONTRACT_DURATION, defaultPeriod.defaultPresetKind)
        assertEquals(DateRange(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 9, 30)), defaultPeriod.defaultRange)

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 50,
                supplyPointId = 100,
                range = defaultPeriod.defaultRange,
                billedConsumptionTotal = BigDecimal("1500"),
                billedGrossCostEur = BigDecimal("520.00"),
                billedPrepaymentsEur = BigDecimal("560.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = endedContract,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.MATCH, result.verdict)
        assertEquals(BigDecimal("40.00"), result.balance.expected)
    }

    @Test
    fun `active contract smart default prefers last completed cycle when readings and tariff overlap`() {
        val meter = singleElectricityMeter()
        val cwp = ContractWithPeriods(
            contract = Contract(
                id = 60,
                supplyPointId = 100,
                providerName = "ActiveCo",
                tariffName = "Aktiv 24",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 601,
                    contractId = 60,
                    validFrom = LocalDate.of(2025, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    workPriceCtPerKwh = BigDecimal("31.00"),
                ),
            ),
        )
        val readingsWith2025 = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "1000"),
            reading(2, 10, LocalDate.of(2025, 12, 31), "4000"),
        )

        val selectionWithHistory = EvaluateUtilityBillUseCase.resolveDefaultPeriod(
            contractWithPeriods = cwp,
            meterType = MeterType.ELECTRICITY_SINGLE,
            supplyPointMeters = listOf(meter),
            allReadings = readingsWith2025,
            asOfDate = LocalDate.of(2026, 2, 15),
        )
        assertEquals(BillCheckPeriodPresetKind.LAST_COMPLETED_CYCLE, selectionWithHistory.defaultPresetKind)
        assertEquals(year2025, selectionWithHistory.defaultRange)

        val selectionNoHistory = EvaluateUtilityBillUseCase.resolveDefaultPeriod(
            contractWithPeriods = cwp,
            meterType = MeterType.ELECTRICITY_SINGLE,
            supplyPointMeters = listOf(meter),
            allReadings = emptyList(),
            asOfDate = LocalDate.of(2026, 2, 15),
        )
        assertEquals(BillCheckPeriodPresetKind.CURRENT_CYCLE, selectionNoHistory.defaultPresetKind)
        assertEquals(DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 15)), selectionNoHistory.defaultRange)
    }

    @Test
    fun `current cycle preset caps end date at asOfDate so expected prepayments and balance match elapsed period`() {
        val meter = singleElectricityMeter()
        val asOfDate = LocalDate.of(2026, 6, 30) // exact first 6 months of 2026
        val cwp = ContractWithPeriods(
            contract = Contract(
                id = 61,
                supplyPointId = 100,
                providerName = "ActiveCo",
                tariffName = "Basisstrom",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 611,
                    contractId = 61,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("10.00"), // 6 months = 60.00 €
                    monthlyPrepaymentEur = BigDecimal("100.00"), // 6 months = 600.00 € (NOT 1200.00 €!)
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        // 2000 kWh over Jan 1 .. Jul 1 -> 2000 * 0.30 = 600.00 € + 60.00 € base = 660.00 € cost
        // Expected prepayments up to Jun 30 = 600.00 € -> Expected balance = -60.00 € (deficit, NOT +540.00 € credit!)
        val readings = listOf(
            reading(1, 10, LocalDate.of(2026, 1, 1), "10000"),
            reading(2, 10, LocalDate.of(2026, 7, 1), "12000"),
        )

        val selection = EvaluateUtilityBillUseCase.resolveDefaultPeriod(
            contractWithPeriods = cwp,
            meterType = MeterType.ELECTRICITY_SINGLE,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
            asOfDate = asOfDate,
        )

        val currentPreset = selection.presets.first { it.kind == BillCheckPeriodPresetKind.CURRENT_CYCLE }
        assertEquals(BillCheckPeriodPresetKind.CURRENT_CYCLE, selection.defaultPresetKind)
        assertEquals(asOfDate, selection.defaultRange.endInclusive)
        assertEquals(DateRange(LocalDate.of(2026, 1, 1), asOfDate), currentPreset.range)

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = 61,
                supplyPointId = 100,
                range = selection.defaultRange,
                billedConsumptionTotal = BigDecimal("2000"),
                billedGrossCostEur = BigDecimal("660.00"),
                billedPrepaymentsEur = BigDecimal("600.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(meter),
            allReadings = readings,
        )

        assertEquals(181L, result.totalDays)
        assertEquals(BigDecimal("660.00"), result.grossCost.expected)
        assertEquals(BigDecimal("600.00"), result.prepayments.expected)
        assertEquals(BigDecimal("-60.00"), result.balance.expected)
        assertEquals(BillCheckVerdict.MATCH, result.verdict)
    }

    @Test
    fun `balcony solar is strictly excluded`() {
        val bkwMeter = MeterWithRegisters(
            meter = Meter(
                id = 9,
                supplyPointId = 900,
                name = "BKW",
                meterType = MeterType.BALCONY_SOLAR,
                meterNumber = "BKW-900",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 90, meterId = 9, role = RegisterRole.SOLAR_GENERATION, unit = MeasurementUnit.KWH),
            ),
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "0.00", monthlyPrepayEur = "0.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = 900,
                range = year2025,
                billedConsumptionTotal = BigDecimal("600"),
            ),
            meterType = MeterType.BALCONY_SOLAR,
            targetContract = cwp,
            supplyPointMeters = listOf(bkwMeter),
            allReadings = emptyList(),
        )

        assertTrue(result.isExcludedBalconySolar)
        assertEquals(BillCheckVerdict.INSUFFICIENT_DATA, result.verdict)
    }

    @Test
    fun `meter replacement on same supply point preserves seamless consumption`() {
        val oldMeter = MeterWithRegisters(
            meter = Meter(id = 1, supplyPointId = 100, name = "Strom Alt", meterType = MeterType.ELECTRICITY_SINGLE, meterNumber = "EL-OLD", isActive = false, createdAtEpochMillis = 1L),
            registers = listOf(MeterRegister(id = 10, meterId = 1, role = RegisterRole.SINGLE_TARIFF, unit = MeasurementUnit.KWH)),
        )
        val newMeter = MeterWithRegisters(
            meter = Meter(id = 2, supplyPointId = 100, name = "Strom Neu", meterType = MeterType.ELECTRICITY_SINGLE, meterNumber = "EL-NEW", isActive = true, createdAtEpochMillis = 2L),
            registers = listOf(MeterRegister(id = 11, meterId = 2, role = RegisterRole.SINGLE_TARIFF, unit = MeasurementUnit.KWH)),
        )
        // Old meter: 1000 kWh (Jan 1 -> Jul 1); New meter: 2000 kWh (Jul 1 -> Jan 1 next year) = 3000 kWh total
        val readings = listOf(
            reading(1, 10, LocalDate.of(2025, 1, 1), "9000"),
            reading(2, 10, LocalDate.of(2025, 7, 1), "10000"),
            reading(3, 11, LocalDate.of(2025, 7, 1), "0"),
            reading(4, 11, LocalDate.of(2026, 1, 1), "2000"),
        )
        val cwp = electricityContract(workPriceCt = "30.00", baseEurPerMonth = "15.00", monthlyPrepayEur = "100.00")

        val result = EvaluateUtilityBillUseCase.evaluate(
            input = BillCheckInput(
                contractId = cwp.contract.id,
                supplyPointId = 100,
                range = year2025,
                billedConsumptionTotal = BigDecimal("3000"),
                billedGrossCostEur = BigDecimal("1080.00"),
            ),
            meterType = MeterType.ELECTRICITY_SINGLE,
            targetContract = cwp,
            supplyPointMeters = listOf(oldMeter, newMeter),
            allReadings = readings,
        )

        assertEquals(BillCheckVerdict.MATCH, result.verdict)
        assertEquals(BigDecimal("3000.000"), result.consumption.expected)
        assertNotNull(result.breakdown.grossSupplyCostEur)
    }

    private fun singleElectricityMeter(): MeterWithRegisters = MeterWithRegisters(
        meter = Meter(
            id = 1,
            supplyPointId = 100,
            name = "Strom",
            meterType = MeterType.ELECTRICITY_SINGLE,
            meterNumber = "EL-100",
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(id = 10, meterId = 1, role = RegisterRole.SINGLE_TARIFF, unit = MeasurementUnit.KWH),
        ),
    )

    private fun electricityContract(
        workPriceCt: String,
        baseEurPerMonth: String,
        monthlyPrepayEur: String,
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = 10,
            supplyPointId = 100,
            providerName = "Stadtwerke",
            tariffName = "ÖkoStrom Fix",
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            prepaymentMonthsPerYear = 12,
            createdAtEpochMillis = 1L,
        ),
        tariffPeriods = listOf(
            TariffPeriod(
                id = 101,
                contractId = 10,
                validFrom = LocalDate.of(2025, 1, 1),
                validUntil = LocalDate.of(2025, 12, 31),
                basePriceEurPerMonth = BigDecimal(baseEurPerMonth),
                monthlyPrepaymentEur = BigDecimal(monthlyPrepayEur),
                workPriceCtPerKwh = BigDecimal(workPriceCt),
            ),
        ),
    )

    private fun reading(
        id: Long,
        registerId: Long,
        date: LocalDate,
        value: String,
    ): Reading = Reading(
        id = id,
        registerId = registerId,
        readingDate = date,
        value = BigDecimal(value),
        recordedAtEpochMillis = id * 1000L,
    )
}
