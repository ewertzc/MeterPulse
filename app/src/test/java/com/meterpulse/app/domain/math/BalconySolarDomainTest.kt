package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.analytics.AnalyticsEmptyState
import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.AnalyticsScope
import com.meterpulse.app.domain.analytics.BuildAnalyticsSnapshotUseCase
import com.meterpulse.app.domain.backup.BackupDecodeResult
import com.meterpulse.app.domain.backup.BackupLimits
import com.meterpulse.app.domain.backup.BackupMeter
import com.meterpulse.app.domain.backup.BackupMeterRegister
import com.meterpulse.app.domain.backup.BackupReading
import com.meterpulse.app.domain.backup.BackupSerializer
import com.meterpulse.app.domain.backup.BackupSupplyPoint
import com.meterpulse.app.domain.backup.BackupValidationResult
import com.meterpulse.app.domain.backup.BackupValidator
import com.meterpulse.app.domain.backup.MeterPulseBackupV1
import com.meterpulse.app.domain.csv.CsvColumnMapping
import com.meterpulse.app.domain.csv.CsvExportRow
import com.meterpulse.app.domain.csv.CsvExporter
import com.meterpulse.app.domain.csv.CsvImportPlanner
import com.meterpulse.app.domain.csv.CsvStreamParser
import com.meterpulse.app.domain.csv.CsvTargetMode
import com.meterpulse.app.domain.homeassistant.HaSensorCandidate
import com.meterpulse.app.domain.homeassistant.HaSensorStateValue
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncPlanner
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.report.BuildAnnualReportUseCase
import com.meterpulse.app.domain.report.ReportPeriodSpec
import com.meterpulse.app.domain.report.ReportScope
import com.meterpulse.app.domain.usecase.BuildDashboardSnapshotUseCase
import com.meterpulse.app.domain.usecase.BuildProviderReportChecklistUseCase
import com.meterpulse.app.domain.widget.BuildWidgetSnapshotUseCase
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BalconySolarDomainTest {

    private val asOf = LocalDate.of(2026, 7, 1)

    private fun balconySolarMeter(
        id: Long = 10L,
        supplyPointId: Long = 100L,
        registerId: Long = 1000L,
        isActive: Boolean = true,
    ): MeterWithRegisters = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = supplyPointId,
            name = "Balkonkraftwerk Süd",
            meterType = MeterType.BALCONY_SOLAR,
            meterNumber = "BKW-01",
            isActive = isActive,
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(
                id = registerId,
                meterId = id,
                role = RegisterRole.SOLAR_GENERATION,
                obisCode = null,
                unit = MeasurementUnit.KWH,
                sortOrder = 0,
            ),
        ),
    )

    private fun electricityMeter(
        id: Long = 1L,
        supplyPointId: Long = 10L,
        meterType: MeterType = MeterType.ELECTRICITY_SINGLE,
        isActive: Boolean = true,
        name: String = "Strom",
    ): MeterWithRegisters {
        val registers = meterType.defaultRegisterRoles.mapIndexed { idx, role ->
            MeterRegister(
                id = id * 100L + idx,
                meterId = id,
                role = role,
                obisCode = role.defaultObisCode,
                unit = role.unit,
                sortOrder = idx,
            )
        }
        return MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = supplyPointId,
                name = name,
                meterType = meterType,
                meterNumber = "STROM-$id",
                isActive = isActive,
                createdAtEpochMillis = 1L,
            ),
            registers = registers,
        )
    }

    private fun gasMeter(
        id: Long = 2L,
        supplyPointId: Long = 20L,
    ): MeterWithRegisters = MeterWithRegisters(
        meter = Meter(
            id = id,
            supplyPointId = supplyPointId,
            name = "Gas",
            meterType = MeterType.GAS,
            meterNumber = "GAS-1",
            isActive = true,
            createdAtEpochMillis = 1L,
        ),
        registers = listOf(
            MeterRegister(
                id = 200L,
                meterId = id,
                role = RegisterRole.GAS_VOLUME,
                obisCode = null,
                unit = MeasurementUnit.CUBIC_METER,
                sortOrder = 0,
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
        recordedAtEpochMillis = id * 1000L,
        value = BigDecimal(value),
        kind = ReadingKind.REGULAR,
    )

    private fun contractWithPeriods(
        contractId: Long,
        supplyPointId: Long,
        periods: List<TariffPeriod>,
        isActive: Boolean = true,
        providerName: String = "Stadtwerke",
        tariffName: String = "Basis",
    ): ContractWithPeriods = ContractWithPeriods(
        contract = Contract(
            id = contractId,
            supplyPointId = supplyPointId,
            providerName = providerName,
            tariffName = tariffName,
            billingCycleStartMonth = 1,
            billingCycleStartDay = 1,
            prepaymentMonthsPerYear = 12,
            isActive = isActive,
            createdAtEpochMillis = 1L,
        ),
        tariffPeriods = periods,
    )

    @Test
    fun `enum metadata matches Balcony Solar specification`() {
        assertEquals(UtilityMedium.PV_FEED_IN, MeterType.BALCONY_SOLAR.primaryMedium)
        assertEquals(listOf(RegisterRole.SOLAR_GENERATION), MeterType.BALCONY_SOLAR.defaultRegisterRoles)
        assertTrue(MeterType.BALCONY_SOLAR.isBalconySolar)
        assertEquals(MeasurementUnit.KWH, RegisterRole.SOLAR_GENERATION.unit)
        assertEquals(UtilityMedium.PV_FEED_IN, RegisterRole.SOLAR_GENERATION.medium)
        assertNull(RegisterRole.SOLAR_GENERATION.defaultObisCode)
    }

    @Test
    fun `custom savings rate splits day-accurately and ignores base fee, prepayment and bonus`() {
        val bkw = balconySolarMeter()
        val regId = bkw.registers.first().id
        // 100 kWh over 10 days (10 kWh/day): 5 days at 20 ct/kWh (= 10 EUR) + 5 days at 30 ct/kWh (= 15 EUR) = 25.00 EUR
        val readings = listOf(
            reading(1, regId, LocalDate.of(2026, 6, 1), "0"),
            reading(2, regId, LocalDate.of(2026, 6, 11), "100"),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(regId, RegisterRole.SOLAR_GENERATION, MeasurementUnit.KWH, null, readings),
        )
        val customContract = contractWithPeriods(
            contractId = 50L,
            supplyPointId = bkw.meter.supplyPointId,
            periods = listOf(
                TariffPeriod(
                    id = 501L,
                    contractId = 50L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 5),
                    basePriceEurPerMonth = BigDecimal("19.90"), // must be ignored
                    monthlyPrepaymentEur = BigDecimal("100.00"), // must be ignored
                    annualBonusEur = BigDecimal("50.00"), // must be ignored
                    workPriceCtPerKwh = BigDecimal("20.00"),
                ),
                TariffPeriod(
                    id = 502L,
                    contractId = 50L,
                    validFrom = LocalDate.of(2026, 6, 6),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("25.00"),
                    monthlyPrepaymentEur = BigDecimal("120.00"),
                    annualBonusEur = BigDecimal("80.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        val rateContext = BalconySolarSavingsCalculator.resolveRateContext(
            balconySolarContracts = listOf(customContract),
            allMeters = listOf(bkw),
            allContracts = listOf(customContract),
            asOfDate = LocalDate.of(2026, 6, 11),
        )
        assertEquals(SavingsRateSource.CUSTOM_RATE, rateContext.source)
        assertEquals(BigDecimal("30.00"), rateContext.effectiveRateAtAsOfDateCtPerKwh)

        val period = BalconySolarSavingsCalculator.calculatePeriodSavings(
            range = DateRange(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 10)),
            timeline = timeline,
            rateContext = rateContext,
        )
        assertEquals(BigDecimal("100.000"), period.generationKwh)
        assertEquals(BigDecimal("25.00"), period.savingsEur)
    }

    @Test
    fun `auto fallback uses active household electricity tariff day-accurately including historical periods`() {
        val elec = electricityMeter(id = 1L, supplyPointId = 10L)
        val bkw = balconySolarMeter(id = 10L, supplyPointId = 100L)
        val bkwRegId = bkw.registers.first().id

        // 200 kWh over 20 days in June: Jun 1..10 at 30 ct (= 30 EUR) + Jun 11..20 at 40 ct (= 40 EUR) = 70.00 EUR
        val readings = listOf(
            reading(1, bkwRegId, LocalDate.of(2026, 6, 1), "100"),
            reading(2, bkwRegId, LocalDate.of(2026, 6, 21), "300"),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(bkwRegId, RegisterRole.SOLAR_GENERATION, MeasurementUnit.KWH, null, readings),
        )
        val oldElecContract = contractWithPeriods(
            contractId = 1L,
            supplyPointId = 10L,
            isActive = false,
            periods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = LocalDate.of(2026, 6, 10),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("90.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        val currentElecContract = contractWithPeriods(
            contractId = 2L,
            supplyPointId = 10L,
            isActive = true,
            periods = listOf(
                TariffPeriod(
                    id = 12L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 6, 11),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("95.00"),
                    workPriceCtPerKwh = BigDecimal("40.00"),
                ),
            ),
        )

        val summary = BalconySolarSavingsCalculator.buildSummary(
            timeline = timeline,
            balconySolarContracts = emptyList(),
            allMeters = listOf(elec, bkw),
            allContracts = listOf(oldElecContract, currentElecContract),
            asOfDate = LocalDate.of(2026, 6, 21),
        )
        assertEquals(SavingsRateSource.AUTO_ELECTRICITY_RATE, summary.rateSource)
        assertTrue(summary.isEstimatedViaElectricityTariff)
        assertEquals(BigDecimal("200.000"), summary.periodGenerationKwh)
        assertEquals(BigDecimal("70.00"), summary.periodSavingsEur)
        assertEquals(BigDecimal("40.00"), summary.effectiveRateCtPerKwh)
    }

    @Test
    fun `auto fallback averages HT and NT rates for dual-tariff electricity and ignores archived electricity meters`() {
        val archivedSingle = electricityMeter(id = 1L, supplyPointId = 10L, meterType = MeterType.ELECTRICITY_SINGLE, isActive = false)
        val activeDual = electricityMeter(id = 2L, supplyPointId = 20L, meterType = MeterType.ELECTRICITY_DUAL_HT_NT, isActive = true)
        val bkw = balconySolarMeter(id = 10L, supplyPointId = 100L)
        val bkwRegId = bkw.registers.first().id

        val archivedContract = contractWithPeriods(
            contractId = 1L,
            supplyPointId = 10L,
            periods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceCtPerKwh = BigDecimal("99.00"),
                ),
            ),
        )
        val dualContract = contractWithPeriods(
            contractId = 2L,
            supplyPointId = 20L,
            periods = listOf(
                TariffPeriod(
                    id = 21L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceHtCtPerKwh = BigDecimal("34.00"),
                    workPriceNtCtPerKwh = BigDecimal("26.00"),
                ),
            ),
        )
        val readings = listOf(
            reading(1, bkwRegId, LocalDate.of(2026, 6, 1), "0"),
            reading(2, bkwRegId, LocalDate.of(2026, 6, 11), "100"),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(bkwRegId, RegisterRole.SOLAR_GENERATION, MeasurementUnit.KWH, null, readings),
        )

        val summary = BalconySolarSavingsCalculator.buildSummary(
            timeline = timeline,
            balconySolarContracts = emptyList(),
            allMeters = listOf(archivedSingle, activeDual, bkw),
            allContracts = listOf(archivedContract, dualContract),
            asOfDate = LocalDate.of(2026, 6, 11),
        )
        assertEquals(SavingsRateSource.AUTO_ELECTRICITY_RATE, summary.rateSource)
        // Average of 34 ct and 26 ct = 30.00 ct/kWh -> 100 kWh * 0.30 = 30.00 EUR
        assertEquals(BigDecimal("30.00"), summary.periodSavingsEur)
    }

    @Test
    fun `balcony solar without custom rate or electricity contract returns generation kWh and null savings`() {
        val bkw = balconySolarMeter()
        val regId = bkw.registers.first().id
        val readings = listOf(
            reading(1, regId, LocalDate.of(2026, 5, 1), "10"),
            reading(2, regId, LocalDate.of(2026, 5, 11), "60"),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(regId, RegisterRole.SOLAR_GENERATION, MeasurementUnit.KWH, null, readings),
        )

        val summary = BalconySolarSavingsCalculator.buildSummary(
            timeline = timeline,
            balconySolarContracts = emptyList(),
            allMeters = listOf(bkw),
            allContracts = emptyList(),
            asOfDate = LocalDate.of(2026, 5, 11),
        )
        assertEquals(SavingsRateSource.NONE, summary.rateSource)
        assertEquals(BigDecimal("50.000"), summary.periodGenerationKwh)
        assertEquals(BigDecimal("5.000"), summary.dailyAverageKwh)
        assertNotNull(summary.projectedAnnualGenerationKwh)
        assertNull(summary.periodSavingsEur)
        assertNull(summary.projectedAnnualSavingsEur)
    }

    @Test
    fun `dashboard, widget, analytics Total EUR, annual report and provider checklist exclude Balcony Solar from utility costs`() {
        val elec = electricityMeter(id = 1L, supplyPointId = 10L)
        val gas = gasMeter(id = 2L, supplyPointId = 20L)
        val bkw = balconySolarMeter(id = 10L, supplyPointId = 100L)

        val elecRegId = elec.registers.first().id
        val gasRegId = gas.registers.first().id
        val bkwRegId = bkw.registers.first().id

        val readings = listOf(
            reading(1, elecRegId, LocalDate.of(2026, 1, 1), "1000"),
            reading(2, elecRegId, LocalDate.of(2026, 7, 1), "2000"),
            reading(3, gasRegId, LocalDate.of(2026, 1, 1), "500"),
            reading(4, gasRegId, LocalDate.of(2026, 7, 1), "700"),
            reading(5, bkwRegId, LocalDate.of(2026, 1, 1), "0"),
            reading(6, bkwRegId, LocalDate.of(2026, 7, 1), "362"),
        )
        val elecContract = contractWithPeriods(
            contractId = 1L,
            supplyPointId = 10L,
            periods = listOf(
                TariffPeriod(
                    id = 11L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("80.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )
        val gasContract = contractWithPeriods(
            contractId = 2L,
            supplyPointId = 20L,
            periods = listOf(
                TariffPeriod(
                    id = 21L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("10.00"),
                    monthlyPrepaymentEur = BigDecimal("60.00"),
                    workPriceCtPerKwh = BigDecimal("10.00"),
                    gasZFactor = BigDecimal("0.95"),
                    gasCalorificValueHs = BigDecimal("11.0"),
                ),
            ),
        )
        val bkwCustomContract = contractWithPeriods(
            contractId = 3L,
            supplyPointId = 100L,
            periods = listOf(
                TariffPeriod(
                    id = 31L,
                    contractId = 3L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceCtPerKwh = BigDecimal("25.00"),
                ),
            ),
        )

        val meters = listOf(elec, gas, bkw)
        val contracts = listOf(elecContract, gasContract, bkwCustomContract)

        // 1. Dashboard: BKW has balconySolarSummary = 100.00 EUR saved, zero projection, excluded from ampelSummary
        val dashboardWithoutBkw = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(elec, gas),
            allReadings = readings.filterNot { it.registerId == bkwRegId },
            allContracts = listOf(elecContract, gasContract),
            asOfDate = asOf,
        )
        val dashboardWithBkw = BuildDashboardSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            asOfDate = asOf,
        )
        assertEquals(dashboardWithoutBkw.ampelSummary.projectedNetCostEur, dashboardWithBkw.ampelSummary.projectedNetCostEur)
        assertEquals(dashboardWithoutBkw.ampelSummary.projectedBalanceEur, dashboardWithBkw.ampelSummary.projectedBalanceEur)
        assertEquals(2, dashboardWithBkw.ampelSummary.activeContractCount)
        assertTrue(dashboardWithBkw.ampelSummary.contractItems.none { it.supplyPointId == bkw.meter.supplyPointId })

        val bkwCard = dashboardWithBkw.activeMeters.first { it.meterWithRegisters.meter.id == bkw.meter.id }
        assertNull(bkwCard.projection)
        assertNotNull(bkwCard.balconySolarSummary)
        assertEquals(BigDecimal("90.50"), bkwCard.balconySolarSummary!!.periodSavingsEur)

        // 2. Widget: budget ring untouched, BKW row shows solarSavingsEur
        val widget = BuildWidgetSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            asOfDate = asOf,
            maxMeterRows = 4,
        )
        assertEquals(dashboardWithoutBkw.ampelSummary.projectedNetCostEur, widget.projectedNetCostEur)
        val bkwRow = widget.meterRows.first { it.meterId == bkw.meter.id }
        assertTrue(bkwRow.isBalconySolar)
        assertEquals(BigDecimal("90.50"), bkwRow.solarSavingsEur)
        assertNull(bkwRow.projectedBalanceEur)

        // 3. Analytics Total (€): strictly identical with or without BKW
        val totalWithoutBkw = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(elec, gas),
            allReadings = readings.filterNot { it.registerId == bkwRegId },
            allContracts = listOf(elecContract, gasContract),
            selectedScope = AnalyticsScope.AllTotalCosts,
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        val totalWithBkw = BuildAnalyticsSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            selectedScope = AnalyticsScope.AllTotalCosts,
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertEquals(totalWithoutBkw.kpis?.totalValue, totalWithBkw.kpis?.totalValue)
        assertEquals(2, totalWithBkw.includedSupplyPointsInTotalCosts)
        assertTrue(totalWithBkw.missingContractSupplyPointNames.isEmpty())

        // 4. Analytics single BKW scope: Generation & Savings
        val bkwGen = BuildAnalyticsSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            selectedScope = AnalyticsScope.SupplyPoint(bkw.meter.supplyPointId),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertTrue(bkwGen.isBalconySolarScope)
        assertEquals(MeasurementUnit.KWH, bkwGen.primaryUnit)
        assertEquals(BigDecimal("362.000"), bkwGen.kpis?.totalValue)
        assertNull(bkwGen.kpis?.prepaymentStatus)

        val bkwSavings = BuildAnalyticsSnapshotUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            selectedScope = AnalyticsScope.SupplyPoint(bkw.meter.supplyPointId),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertTrue(bkwSavings.usesCurrencyPrimary)
        assertEquals(SavingsRateSource.CUSTOM_RATE, bkwSavings.savingsRateSource)
        assertEquals(BigDecimal("90.50"), bkwSavings.kpis?.totalValue)
        assertNotNull(bkwSavings.kpis?.projectedAnnualValue)

        // 5. Annual Report PDF data: BKW excluded from totalNetCostEur, carries separate totalSolarSavingsEur
        val reportWithoutBkw = BuildAnnualReportUseCase.build(
            allMeters = listOf(elec, gas),
            allReadings = readings.filterNot { it.registerId == bkwRegId },
            allContracts = listOf(elecContract, gasContract),
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = asOf,
        )
        val reportWithBkw = BuildAnnualReportUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            periodSpec = ReportPeriodSpec.CalendarYear(2026),
            scope = ReportScope.AllActiveMeters,
            asOfDate = asOf,
        )
        assertEquals(reportWithoutBkw.totalNetCostEur, reportWithBkw.totalNetCostEur)
        assertEquals(BigDecimal("90.50"), reportWithBkw.totalSolarSavingsEur)
        val bkwSection = reportWithBkw.meterSections.first { it.meterId == bkw.meter.id }
        assertNull(bkwSection.netCostEur)
        assertEquals(BigDecimal("90.50"), bkwSection.solarSavingsEur)

        // 6. Provider reporting checklist excludes BKW
        val checklist = BuildProviderReportChecklistUseCase.build(
            allMeters = meters,
            allReadings = readings,
            allContracts = contracts,
            asOfDate = asOf,
        )
        assertEquals(2, checklist.totalCount)
        assertTrue(checklist.items.none { it.meterType.isBalconySolar })
    }

    @Test
    fun `analytics hides Total EUR chip when only one utility meter plus balcony solar exist`() {
        val elec = electricityMeter(id = 1L, supplyPointId = 10L)
        val bkw = balconySolarMeter(id = 10L, supplyPointId = 100L)
        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(elec, bkw),
            allReadings = emptyList(),
            allContracts = emptyList(),
            selectedScope = AnalyticsScope.AllTotalCosts,
            asOfDate = asOf,
        )
        assertTrue(snapshot.filterOptions.none { it.scope == AnalyticsScope.AllTotalCosts })
        assertTrue(snapshot.selectedScope is AnalyticsScope.SupplyPoint)
    }

    @Test
    fun `analytics BKW savings returns NO_CONTRACTS_FOR_COSTS when neither custom rate nor electricity contract exists`() {
        val bkw = balconySolarMeter()
        val regId = bkw.registers.first().id
        val readings = listOf(
            reading(1, regId, LocalDate.of(2026, 5, 1), "10"),
            reading(2, regId, LocalDate.of(2026, 6, 1), "90"),
        )
        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(bkw),
            allReadings = readings,
            allContracts = emptyList(),
            selectedScope = AnalyticsScope.SupplyPoint(bkw.meter.supplyPointId),
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertEquals(AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS, snapshot.emptyState)
        assertEquals(SavingsRateSource.NONE, snapshot.savingsRateSource)
    }

    @Test
    fun `sunny day after rainy week triggers zero plausibility or outlier false alarms while typo is caught`() {
        val regId = 1000L
        // Rainy week baseline: ~0.4 kWh/day over 3 intervals
        val rainyHistory = listOf(
            reading(1, regId, LocalDate.of(2026, 5, 1), "100.0"),
            reading(2, regId, LocalDate.of(2026, 5, 4), "101.2"), // 0.4 kWh/d
            reading(3, regId, LocalDate.of(2026, 5, 7), "102.4"), // 0.4 kWh/d
            reading(4, regId, LocalDate.of(2026, 5, 10), "103.6"), // 0.4 kWh/d
        )

        // Sunny day: +8.5 kWh in 1 day (21x rainy baseline, still completely normal for 2 kWp balcony solar)
        val sunnyPlausibility = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("112.1"),
            isRolloverMarked = false,
            existingReadings = rainyHistory,
            registerRole = RegisterRole.SOLAR_GENERATION,
            rolloverDigits = null,
            asOfDate = LocalDate.of(2026, 5, 11),
        )
        assertTrue("Expected sunny day to be clean: ${sunnyPlausibility.findings}", sunnyPlausibility.isClean)

        val sunnyOutlier = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("112.1"),
            isRolloverMarked = false,
            existingRegisterReadings = rainyHistory,
            registerRole = RegisterRole.SOLAR_GENERATION,
            rolloverDigits = null,
        )
        assertNull("Expected zero false outlier on sunny day", sunnyOutlier)

        // Real typo: +35 kWh in 1 day -> exceeds 30 kWh/day hard cap and 20 kWh excess buffer
        val typoPlausibility = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("138.6"),
            isRolloverMarked = false,
            existingReadings = rainyHistory,
            registerRole = RegisterRole.SOLAR_GENERATION,
            rolloverDigits = null,
            asOfDate = LocalDate.of(2026, 5, 11),
        )
        assertTrue(typoPlausibility.findings.any { it is PlausibilityFinding.ImplausibleJump })

        val typoOutlier = ConsumptionOutlierDetector.evaluateCandidate(
            candidateDate = LocalDate.of(2026, 5, 11),
            candidateValue = BigDecimal("138.6"),
            isRolloverMarked = false,
            existingRegisterReadings = rainyHistory,
            registerRole = RegisterRole.SOLAR_GENERATION,
            rolloverDigits = null,
        )
        assertNotNull(typoOutlier)
        assertEquals(OutlierLevel.EXTREME_JUMP, typoOutlier!!.level)
    }

    @Test
    fun `backup v1 serializer and validator roundtrip Balcony Solar cleanly`() {
        val backup = MeterPulseBackupV1(
            schemaVersion = BackupLimits.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMillis = 1_780_000_000_000L,
            appVersionName = "1.2.0",
            supplyPoints = listOf(
                BackupSupplyPoint(
                    id = 1L,
                    name = "Balkonkraftwerk",
                    primaryMedium = UtilityMedium.PV_FEED_IN.name,
                    createdAtEpochMillis = 1L,
                ),
            ),
            meters = listOf(
                BackupMeter(
                    id = 1L,
                    supplyPointId = 1L,
                    name = "Balkonkraftwerk",
                    meterType = MeterType.BALCONY_SOLAR.name,
                    meterNumber = "BKW-01",
                    isActive = true,
                    createdAtEpochMillis = 1L,
                ),
            ),
            meterRegisters = listOf(
                BackupMeterRegister(
                    id = 1L,
                    meterId = 1L,
                    role = RegisterRole.SOLAR_GENERATION.name,
                    obisCode = null,
                    medium = UtilityMedium.PV_FEED_IN.name,
                    unit = MeasurementUnit.KWH.name,
                    sortOrder = 0,
                ),
            ),
            readings = listOf(
                BackupReading(
                    id = 1L,
                    registerId = 1L,
                    readingDate = "2026-06-15",
                    recordedAtEpochMillis = 2L,
                    value = "245.5",
                    readingKind = ReadingKind.REGULAR.name,
                    isRollover = false,
                    reportedToProvider = false,
                ),
            ),
        )

        val encoded = BackupSerializer.encode(backup)
        val decoded = BackupSerializer.decode(encoded)
        assertTrue(decoded is BackupDecodeResult.Success)
        val validation = BackupValidator.validate((decoded as BackupDecodeResult.Success).backup)
        assertTrue("Expected valid backup, got $validation", validation is BackupValidationResult.Valid)
    }

    @Test
    fun `CSV export and auto-match import roundtrip Balcony Solar without OBIS code`() {
        val bkw = balconySolarMeter()
        val csv = CsvExporter.exportToString(
            rows = listOf(
                CsvExportRow(
                    readingDate = LocalDate.of(2026, 6, 15),
                    meterName = bkw.meter.name,
                    meterNumber = bkw.meter.meterNumber,
                    obisCode = null,
                    registerRole = RegisterRole.SOLAR_GENERATION,
                    value = BigDecimal("123.4"),
                    unit = MeasurementUnit.KWH,
                    note = "Sunny week",
                    reportedToProvider = false,
                ),
            ),
        )

        val parsed = CsvStreamParser.parse(csv)
        val preview = CsvImportPlanner.buildPreview(
            document = parsed,
            mapping = CsvColumnMapping(
                dateColumn = 0,
                meterNameColumn = 1,
                meterNumberColumn = 2,
                obisOrRoleColumn = 4,
                valueColumn = 5,
                noteColumn = 7,
                reportedColumn = 8,
            ),
            targetMode = CsvTargetMode.AutoMatchFromColumns,
            metersWithRegisters = listOf(bkw),
            existingReadings = emptyList(),
            asOfDate = asOf,
        )
        assertEquals(1, preview.validReadings.size)
        assertEquals(0, preview.invalidCount)
        assertEquals(RegisterRole.SOLAR_GENERATION, preview.validReadings.first().registerRole)
        assertEquals(BigDecimal("123.4"), preview.validReadings.first().value)
    }

    @Test
    fun `Home Assistant Sync maps kWh energy sensor to Balcony Solar and syncs sunny day reading`() {
        val bkw = balconySolarMeter()
        val reg = bkw.registers.first()
        val sensor = HaSensorCandidate(
            entityId = "sensor.balkonkraftwerk_yield_total",
            friendlyName = "Balkonkraftwerk Gesamtertrag",
            unit = MeasurementUnit.KWH,
            rawUnit = "kWh",
            stateClass = "total_increasing",
            deviceClass = "energy",
            stateValue = HaSensorStateValue.Valid(BigDecimal("112.5")),
        )
        val compatible = HomeAssistantSyncPlanner.compatibleSensorsFor(reg, listOf(sensor))
        assertEquals(listOf(sensor), compatible)

        val existing = listOf(
            reading(1, reg.id, LocalDate.of(2026, 5, 1), "100.0"),
            reading(2, reg.id, LocalDate.of(2026, 5, 10), "104.0"),
        )
        val plan = HomeAssistantSyncPlanner.planSync(
            activeMeters = listOf(bkw),
            sensorMappings = mapOf(reg.id to sensor.entityId),
            fetchedSensors = listOf(sensor),
            existingReadingsByRegister = mapOf(reg.id to existing),
            syncDate = LocalDate.of(2026, 5, 11),
            syncTimestampEpochMillis = 123456L,
        )
        assertEquals(1, plan.readingsToInsert.size)
        assertTrue(plan.skipped.isEmpty())
        assertEquals(BigDecimal("112.5"), plan.readingsToInsert.first().value)
    }
}
