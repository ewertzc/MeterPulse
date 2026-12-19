package com.meterpulse.app.domain.analytics

import com.meterpulse.app.domain.math.YearQuarter
import com.meterpulse.app.domain.model.Contract
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterRegister
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.TariffPeriod
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildAnalyticsSnapshotUseCaseTest {

    private val asOf = LocalDate.of(2026, 12, 9)

    private fun meter(
        id: Long,
        supplyPointId: Long,
        name: String,
        type: MeterType,
        isActive: Boolean = true,
        regStartId: Long = id * 10,
    ): MeterWithRegisters {
        val m = Meter(
            id = id,
            supplyPointId = supplyPointId,
            name = name,
            meterType = type,
            meterNumber = "M-$id",
            isActive = isActive,
            createdAtEpochMillis = 1L,
        )
        val regs = type.defaultRegisterRoles.mapIndexed { idx, role ->
            MeterRegister(
                id = regStartId + idx,
                meterId = id,
                role = role,
                sortOrder = idx,
            )
        }
        return MeterWithRegisters(m, regs)
    }

    private fun reading(
        id: Long,
        registerId: Long,
        date: LocalDate,
        value: String,
        note: String? = null,
    ) = Reading(
        id = id,
        registerId = registerId,
        readingDate = date,
        recordedAtEpochMillis = id * 1_000L,
        value = BigDecimal(value),
        note = note,
    )

    @Test
    fun `partial 12-month window computes KPI avg, min, and max strictly over buckets with measured data`() {
        // Only Oct and Nov 2026 have readings (Jan..Sep & Dec have coveredDays = 0).
        // Oct: 31 days @ 10 kWh/day = 310 kWh; Nov: 30 days @ 20 kWh/day = 600 kWh.
        val strom = meter(1L, 100L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 10L)
        val readings = listOf(
            reading(1L, 10L, LocalDate.of(2026, 10, 1), "1000.000"),
            reading(2L, 10L, LocalDate.of(2026, 11, 1), "1310.000"),
            reading(3L, 10L, LocalDate.of(2026, 12, 1), "1910.000"),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )

        assertNull(snapshot.emptyState)
        assertEquals(12, snapshot.buckets.size)
        val measuredBuckets = snapshot.buckets.filter { it.hasMeasuredData }
        assertEquals(2, measuredBuckets.size)

        val kpis = requireNotNull(snapshot.kpis)
        assertEquals(2, kpis.measuredBucketCount)
        assertEquals(BigDecimal("910.000"), kpis.totalValue)
        // Avg strictly over 2 measured months (910 / 2 = 455), NOT diluted by 10 empty months (910 / 12 = 75.83)
        assertEquals(BigDecimal("455.000"), kpis.averagePerBucket)
        // Min strictly from measured months (Oct = 310), NEVER an unmeasured month with 0!
        assertEquals(AnalyticsBucketKey.Month(YearMonth.of(2026, 10)), kpis.minBucket?.key)
        assertEquals(BigDecimal("310.000"), kpis.minBucket?.primaryValue)
        assertEquals(AnalyticsBucketKey.Month(YearMonth.of(2026, 11)), kpis.maxBucket?.key)
        assertEquals(BigDecimal("600.000"), kpis.maxBucket?.primaryValue)
        assertFalse(snapshot.hasPriorYearData)
        assertNull(kpis.priorYearDeltaPercent)
    }

    @Test
    fun `quarterly and yearly granularities aggregate buckets accurately`() {
        val strom = meter(1L, 100L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 10L)
        val readings = listOf(
            reading(1L, 10L, LocalDate.of(2025, 1, 1), "0.000"),
            reading(2L, 10L, LocalDate.of(2026, 1, 1), "3650.000"), // 10 kWh/day in 2025
            reading(3L, 10L, LocalDate.of(2026, 7, 1), "5822.000"), // 181 days * 12 = 2172 kWh in H1 2026
        )

        val quarterly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.QUARTERLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2026, 6, 30),
        )
        assertTrue(quarterly.buckets.size in 4..8)
        val q1_2026 = quarterly.buckets.first { it.key == AnalyticsBucketKey.Quarter(YearQuarter(2026, 1)) }
        val q2_2026 = quarterly.buckets.first { it.key == AnalyticsBucketKey.Quarter(YearQuarter(2026, 2)) }
        assertEquals(BigDecimal("1080.000"), q1_2026.primaryValue) // 90 * 12
        assertEquals(BigDecimal("1092.000"), q2_2026.primaryValue) // 91 * 12
        assertTrue(quarterly.hasPriorYearData)
        // YoY: Q1 2026 (1080) vs Q1 2025 (900) and Q2 2026 (1092) vs Q2 2025 (910) -> exactly +20.0%
        assertEquals(BigDecimal("20.0"), quarterly.kpis?.priorYearDeltaPercent)

        val yearly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2026, 6, 30),
        )
        assertEquals(2, yearly.buckets.size)
        assertEquals(BigDecimal("3650.000"), yearly.buckets[0].primaryValue)
        assertEquals(BigDecimal("2172.000"), yearly.buckets[1].primaryValue)
    }

    @Test
    fun `cost mode includes prorated base price and computes exact monthly breakdown`() {
        val strom = meter(1L, 100L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 10L)
        val readings = listOf(
            reading(1L, 10L, LocalDate.of(2026, 10, 1), "1000.000"),
            reading(2L, 10L, LocalDate.of(2026, 11, 1), "1300.000"), // 300 kWh in Oct
        )
        val contract = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 100L,
                providerName = "Stadtwerke",
                tariffName = "Basis",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("120.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"),
                ),
            ),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = listOf(contract),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )

        assertNull(snapshot.emptyState)
        assertTrue(snapshot.usesCurrencyPrimary)
        val oct = snapshot.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 10)) }
        // 300 kWh * 0.30 €/kWh = 90.00 € + 15.00 € base = 105.00 €
        assertEquals(BigDecimal("105.00"), oct.primaryValue)
        assertEquals(BigDecimal("90.00"), oct.costBreakdown?.energyCostEur)
        assertEquals(BigDecimal("15.00"), oct.costBreakdown?.baseCostEur)

        // Only Oct has measured data -> KPI avg and min strictly equal 105.00 €
        assertEquals(1, snapshot.kpis?.measuredBucketCount)
        assertEquals(BigDecimal("105.00"), snapshot.kpis?.totalValue)
        assertEquals(BigDecimal("105.00"), snapshot.kpis?.averagePerBucket)
        assertEquals(BigDecimal("105.00"), snapshot.kpis?.minBucket?.primaryValue)
    }

    @Test
    fun `gas meter uses kWh as primary axis unit when z and Hs are configured and falls back to m3 without factors`() {
        val gas = meter(2L, 200L, "Gasheizung", MeterType.GAS, regStartId = 20L)
        val readings = listOf(
            reading(1L, 20L, LocalDate.of(2026, 10, 1), "100.000"),
            reading(2L, 20L, LocalDate.of(2026, 11, 1), "200.000"), // 100 m³ in Oct
        )
        val gasContractWithFactors = ContractWithPeriods(
            contract = Contract(
                id = 2L,
                supplyPointId = 200L,
                providerName = "GasAG",
                tariffName = "Komfort",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 2L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("18.00"),
                    workPriceCtPerKwh = BigDecimal("10.50"),
                    gasZFactor = BigDecimal("0.9500"),
                    gasCalorificValueHs = BigDecimal("11.200"),
                ),
            ),
        )

        // With z & H_s: 100 * 0.95 * 11.2 = 1064.000 kWh as primary, 100.000 m³ as secondary
        val withFactors = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(gas),
            allReadings = readings,
            allContracts = listOf(gasContractWithFactors),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(MeasurementUnit.KWH, withFactors.primaryUnit)
        assertEquals(MeasurementUnit.CUBIC_METER, withFactors.secondaryUnit)
        val octWith = withFactors.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 10)) }
        assertEquals(BigDecimal("1064.000"), octWith.primaryValue)
        assertEquals(BigDecimal("100.000"), octWith.secondaryValue)
        assertEquals(BigDecimal("1064.000"), withFactors.kpis?.totalValue)
        assertEquals(BigDecimal("100.000"), withFactors.kpis?.secondaryTotalValue)

        // Without contract/factors: falls back cleanly to m³ primary
        val withoutFactors = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(gas),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(MeasurementUnit.CUBIC_METER, withoutFactors.primaryUnit)
        assertNull(withoutFactors.secondaryUnit)
        val octWithout = withoutFactors.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 10)) }
        assertEquals(BigDecimal("100.000"), octWithout.primaryValue)
    }

    @Test
    fun `dual tariff HT NT meter aggregates HT plus NT and exposes split per bucket and KPI`() {
        val htNt = meter(3L, 300L, "Wärmepumpe HT/NT", MeterType.ELECTRICITY_DUAL_HT_NT, regStartId = 30L)
        val htRegId = htNt.registers.first { it.role == RegisterRole.HIGH_TARIFF_HT }.id
        val ntRegId = htNt.registers.first { it.role == RegisterRole.LOW_TARIFF_NT }.id
        val readings = listOf(
            reading(1L, htRegId, LocalDate.of(2026, 10, 1), "500.000"),
            reading(2L, htRegId, LocalDate.of(2026, 11, 1), "700.000"), // 200 kWh HT
            reading(3L, ntRegId, LocalDate.of(2026, 10, 1), "1000.000"),
            reading(4L, ntRegId, LocalDate.of(2026, 11, 1), "1350.000"), // 350 kWh NT
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(htNt),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )

        assertTrue(snapshot.isDualTariffSplit)
        assertEquals(MeasurementUnit.KWH, snapshot.primaryUnit)
        val oct = snapshot.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 10)) }
        assertEquals(BigDecimal("550.000"), oct.primaryValue)
        assertEquals(BigDecimal("200.000"), oct.htValue)
        assertEquals(BigDecimal("350.000"), oct.ntValue)
        assertEquals(BigDecimal("200.000"), snapshot.kpis?.htTotalValue)
        assertEquals(BigDecimal("350.000"), snapshot.kpis?.ntTotalValue)
    }

    @Test
    fun `bidirectional PV meter builds PV balance with import, feed-in, feed-in credit, and net cost`() {
        val pv = meter(4L, 400L, "Hausstrom PV", MeterType.ELECTRICITY_BIDIRECTIONAL_PV, regStartId = 40L)
        val importRegId = pv.registers.first { it.role == RegisterRole.GRID_IMPORT }.id
        val feedInRegId = pv.registers.first { it.role == RegisterRole.PV_FEED_IN }.id

        val readings = listOf(
            reading(1L, importRegId, LocalDate.of(2026, 7, 1), "2000.000"),
            reading(2L, importRegId, LocalDate.of(2026, 8, 1), "2200.000"), // 200 kWh import
            reading(3L, feedInRegId, LocalDate.of(2026, 7, 1), "5000.000"),
            reading(4L, feedInRegId, LocalDate.of(2026, 8, 1), "5500.000"), // 500 kWh feed-in
        )
        val pvContract = ContractWithPeriods(
            contract = Contract(
                id = 4L,
                supplyPointId = 400L,
                providerName = "ÖkoStrom",
                tariffName = "Solar",
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 4L,
                    contractId = 4L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    basePriceEurPerMonth = BigDecimal("12.00"),
                    workPriceCtPerKwh = BigDecimal("30.00"), // 200 * 0.30 = 60.00 €
                    feedInTariffCtPerKwh = BigDecimal("8.20"), // 500 * 0.082 = 41.00 € credit
                ),
            ),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(pv),
            allReadings = readings,
            allContracts = listOf(pvContract),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )

        val pvBalance = requireNotNull(snapshot.pvBalance)
        assertTrue(pvBalance.isBidirectional)
        assertEquals(BigDecimal("200.000"), pvBalance.totalGridImportKwh)
        assertEquals(BigDecimal("500.000"), pvBalance.totalPvFeedInKwh)
        assertEquals(BigDecimal("-300.000"), pvBalance.netGridBalanceKwh)
        assertTrue(pvBalance.hasCostData)
        assertEquals(BigDecimal("60.00"), pvBalance.totalImportCostEur)
        assertEquals(BigDecimal("41.00"), pvBalance.totalFeedInCreditEur)
        // Net = 60 + 12 - 41 = 31.00 €
        assertEquals(BigDecimal("31.00"), pvBalance.totalNetCostEur)
    }

    @Test
    fun `AllTotalCosts scope aggregates multiple supply points and reports missing contract supply points`() {
        val strom = meter(1L, 100L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 10L)
        val wasser = meter(2L, 200L, "Kaltwasser", MeterType.WATER_COLD, regStartId = 20L)
        val gas = meter(3L, 300L, "Gasheizung", MeterType.GAS, regStartId = 30L)

        val readings = listOf(
            reading(1L, 10L, LocalDate.of(2026, 10, 1), "1000"),
            reading(2L, 10L, LocalDate.of(2026, 11, 1), "1100"), // 100 kWh -> 30 + 10 = 40 €
            reading(3L, 20L, LocalDate.of(2026, 10, 1), "50"),
            reading(4L, 20L, LocalDate.of(2026, 11, 1), "60"), // 10 m³ -> 20 + 5 = 25 €
            reading(5L, 30L, LocalDate.of(2026, 10, 1), "10"),
            reading(6L, 30L, LocalDate.of(2026, 11, 1), "20"), // No contract for gas
        )
        val contracts = listOf(
            ContractWithPeriods(
                contract = Contract(id = 1L, supplyPointId = 100L, providerName = "S", tariffName = "T", createdAtEpochMillis = 1L),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 1L,
                        contractId = 1L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        basePriceEurPerMonth = BigDecimal("10.00"),
                        workPriceCtPerKwh = BigDecimal("30.00"),
                    ),
                ),
            ),
            ContractWithPeriods(
                contract = Contract(id = 2L, supplyPointId = 200L, providerName = "W", tariffName = "T", createdAtEpochMillis = 1L),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 2L,
                        contractId = 2L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        basePriceEurPerMonth = BigDecimal("5.00"),
                        waterPriceEurPerM3 = BigDecimal("2.00"),
                    ),
                ),
            ),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom, wasser, gas),
            allReadings = readings,
            allContracts = contracts,
            selectedScope = AnalyticsScope.AllTotalCosts,
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION, // Must automatically enforce COST
            asOfDate = asOf,
        )

        assertTrue(snapshot.isCostOnlyScope)
        assertEquals(AnalyticsMetric.COST, snapshot.effectiveMetric)
        assertEquals(2, snapshot.includedSupplyPointsInTotalCosts)
        assertEquals(listOf("Gasheizung"), snapshot.missingContractSupplyPointNames)

        val oct = snapshot.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 10)) }
        assertEquals(BigDecimal("65.00"), oct.primaryValue)
        assertEquals(BigDecimal("65.00"), snapshot.kpis?.totalValue)
    }

    @Test
    fun `timeline events capture reading notes, meter replacements, and tariff changes inside window`() {
        val oldStrom = meter(1L, 100L, "Ferraris Alt", MeterType.ELECTRICITY_SINGLE, isActive = false, regStartId = 10L)
        val newStrom = meter(2L, 100L, "Hausstrom Neu", MeterType.ELECTRICITY_SINGLE, isActive = true, regStartId = 20L)

        val readings = listOf(
            reading(1L, 10L, LocalDate.of(2026, 5, 1), "9000", note = "Vor Urlaub abgelesen"),
            reading(2L, 10L, LocalDate.of(2026, 6, 1), "9200"),
            reading(3L, 20L, LocalDate.of(2026, 6, 1), "0"),
            reading(4L, 20L, LocalDate.of(2026, 7, 1), "250", note = "Wallbox installiert"),
        )
        val replacement = MeterReplacement(
            id = 1L,
            supplyPointId = 100L,
            oldMeterId = 1L,
            newMeterId = 2L,
            removedOn = LocalDate.of(2026, 6, 1),
            installedOn = LocalDate.of(2026, 6, 1),
            note = "Smart Meter Einbau",
        )
        val contract = ContractWithPeriods(
            contract = Contract(id = 1L, supplyPointId = 100L, providerName = "E.ON", tariffName = "Öko26", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 8, 1),
                    workPriceCtPerKwh = BigDecimal("29.90"),
                ),
            ),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(oldStrom, newStrom),
            allReadings = readings,
            allContracts = listOf(contract),
            allReplacements = listOf(replacement),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )

        assertEquals(4, snapshot.events.size)
        assertTrue(snapshot.events.any { it is AnalyticsTimelineEvent.ReadingNote && it.note == "Vor Urlaub abgelesen" })
        assertTrue(snapshot.events.any { it is AnalyticsTimelineEvent.MeterReplacementEvent && it.oldMeterName == "Ferraris Alt" })
        assertTrue(snapshot.events.any { it is AnalyticsTimelineEvent.ReadingNote && it.note == "Wallbox installiert" })
        assertTrue(snapshot.events.any { it is AnalyticsTimelineEvent.TariffChangeEvent && it.providerName == "E.ON" })
    }

    @Test
    fun `empty states distinguish NO_METERS, INSUFFICIENT_READINGS, NO_CONTRACTS_FOR_COSTS, and INCOMPLETE_TARIFF`() {
        val noMeters = BuildAnalyticsSnapshotUseCase.build(
            allMeters = emptyList(),
            allReadings = emptyList(),
            allContracts = emptyList(),
            asOfDate = asOf,
        )
        assertEquals(AnalyticsEmptyState.NO_METERS, noMeters.emptyState)

        val gas = meter(1L, 100L, "Gasheizung", MeterType.GAS, regStartId = 10L)
        val oneReading = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(gas),
            allReadings = listOf(reading(1L, 10L, LocalDate.of(2026, 10, 1), "100")),
            allContracts = emptyList(),
            asOfDate = asOf,
        )
        assertEquals(AnalyticsEmptyState.INSUFFICIENT_READINGS, oneReading.emptyState)

        val twoReadings = listOf(
            reading(1L, 10L, LocalDate.of(2026, 10, 1), "100"),
            reading(2L, 10L, LocalDate.of(2026, 11, 1), "200"),
        )
        val noContractCost = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(gas),
            allReadings = twoReadings,
            allContracts = emptyList(),
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertEquals(AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS, noContractCost.emptyState)

        val incompleteGasContract = ContractWithPeriods(
            contract = Contract(id = 1L, supplyPointId = 100L, providerName = "GasAG", tariffName = "FehltZ", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceCtPerKwh = BigDecimal("11.00"),
                    gasZFactor = null,
                    gasCalorificValueHs = null,
                ),
            ),
        )
        val incompleteTariff = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(gas),
            allReadings = twoReadings,
            allContracts = listOf(incompleteGasContract),
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertEquals(AnalyticsEmptyState.INCOMPLETE_TARIFF, incompleteTariff.emptyState)
        assertNotNull(incompleteTariff.windowRange)
    }

    @Test
    fun `empty database stays exception-free across all scopes granularities and metrics`() {
        val scopes = listOf(null, AnalyticsScope.AllTotalCosts, AnalyticsScope.SupplyPoint(999L))
        for (scope in scopes) {
            for (granularity in AnalyticsGranularity.entries) {
                for (metric in AnalyticsMetric.entries) {
                    val snapshot = BuildAnalyticsSnapshotUseCase.build(
                        allMeters = emptyList(),
                        allReadings = emptyList(),
                        allContracts = emptyList(),
                        allReplacements = emptyList(),
                        selectedScope = scope,
                        granularity = granularity,
                        requestedMetric = metric,
                        asOfDate = asOf,
                    )
                    assertEquals(AnalyticsEmptyState.NO_METERS, snapshot.emptyState)
                    assertTrue(snapshot.filterOptions.isEmpty())
                    assertTrue(snapshot.buckets.isEmpty())
                    assertTrue(snapshot.events.isEmpty())
                    assertEquals(null, snapshot.kpis)
                    assertEquals(null, snapshot.pvBalance)
                }
            }
        }
    }

    @Test
    fun `month-end readings from Dec 31 2024 to Dec 31 2025 suppress 1-day boundary stub from YoY and averages`() {
        val water = meter(10L, 1000L, "Kaltwasser", MeterType.WATER_COLD, regStartId = 100L)
        // Exact month-end meter readings: 31.12.2024 (162 m³) -> 31.01.2025 (167 m³) -> ... -> 31.12.2025 (220 m³),
        // total 58 m³ across 365 days [2024-12-31, 2025-12-31).
        // Dec 2024 receives 1 day (5 / 31 = 0.161 m³); Dec 2025 receives 30 days (4 * 30 / 31 = 3.871 m³).
        val readings = listOf(
            reading(1L, 100L, LocalDate.of(2024, 12, 31), "162.000"),
            reading(2L, 100L, LocalDate.of(2025, 1, 31), "167.000"),
            reading(3L, 100L, LocalDate.of(2025, 2, 28), "171.000"),
            reading(4L, 100L, LocalDate.of(2025, 3, 31), "176.000"),
            reading(5L, 100L, LocalDate.of(2025, 4, 30), "181.000"),
            reading(6L, 100L, LocalDate.of(2025, 5, 31), "186.000"),
            reading(7L, 100L, LocalDate.of(2025, 6, 30), "191.000"),
            reading(8L, 100L, LocalDate.of(2025, 7, 31), "196.000"),
            reading(9L, 100L, LocalDate.of(2025, 8, 31), "201.000"),
            reading(10L, 100L, LocalDate.of(2025, 9, 30), "206.000"),
            reading(11L, 100L, LocalDate.of(2025, 10, 31), "211.000"),
            reading(12L, 100L, LocalDate.of(2025, 11, 30), "216.000"),
            reading(13L, 100L, LocalDate.of(2025, 12, 31), "220.000"),
        )
        val snapshotDate = LocalDate.of(2025, 12, 31)

        // YEARLY view: 1-day stub 2024 (0.161 m³) must NOT trigger +35,824.8% YoY or halve Ø/Jahr to 29 m³.
        val yearly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(water),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = snapshotDate,
        )
        assertEquals(2, yearly.buckets.size)
        assertEquals(1L, yearly.buckets[0].coveredDays)
        assertEquals(BigDecimal("0.161"), yearly.buckets[0].primaryValue)
        assertEquals(364L, yearly.buckets[1].coveredDays)
        assertEquals(BigDecimal("57.839"), yearly.buckets[1].primaryValue)
        assertNull(yearly.buckets[1].priorYearValue)
        assertFalse(yearly.hasPriorYearData)

        val yearlyKpis = requireNotNull(yearly.kpis)
        assertNull(yearlyKpis.priorYearDeltaPercent)
        assertEquals(0, yearlyKpis.priorYearComparableBuckets)
        assertEquals(BigDecimal("58.000"), yearlyKpis.totalValue)
        assertEquals(365L, yearlyKpis.totalCoveredDays)
        assertEquals(1, yearlyKpis.measuredBucketCount)
        assertEquals(BigDecimal("57.839"), yearlyKpis.averagePerBucket)
        assertEquals(AnalyticsBucketKey.Year(2025), yearlyKpis.minBucket?.key)
        assertEquals(AnalyticsBucketKey.Year(2025), yearlyKpis.maxBucket?.key)

        // MONTHLY view: 1-day Dec 2024 stub must NOT trigger +2,304.3% YoY against 30-day Dec 2025.
        val monthly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(water),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = snapshotDate,
        )
        assertFalse(monthly.hasPriorYearData)
        val dec2025 = monthly.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2025, 12)) }
        assertEquals(30L, dec2025.coveredDays)
        assertEquals(BigDecimal("3.871"), dec2025.primaryValue)
        assertNull(dec2025.priorYearValue)

        val monthlyKpis = requireNotNull(monthly.kpis)
        assertNull(monthlyKpis.priorYearDeltaPercent)
        assertEquals(0, monthlyKpis.priorYearComparableBuckets)
        assertEquals(12, monthlyKpis.measuredBucketCount)
        assertEquals(BigDecimal("4.820"), monthlyKpis.averagePerBucket)
    }

    @Test
    fun `partial current month compares day-normalized against full prior-year month and ignores sub-threshold stubs`() {
        val strom = meter(11L, 1100L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 110L)

        // Prior Dec 2024: full 31 days @ 10 kWh/day = 310 kWh.
        // Current Dec 2025: 14 days [Dec 1, Dec 15) @ 12 kWh/day = 168 kWh.
        // Day-normalized prior for 14 days = 310 * 14 / 31 = 140 kWh -> exact +20.0% (not raw -45.8%).
        val partialMonthReadings = listOf(
            reading(1L, 110L, LocalDate.of(2024, 12, 1), "1000.000"),
            reading(2L, 110L, LocalDate.of(2025, 1, 1), "1310.000"),
            reading(3L, 110L, LocalDate.of(2025, 12, 1), "4000.000"),
            reading(4L, 110L, LocalDate.of(2025, 12, 15), "4168.000"),
        )
        val partialSnapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = partialMonthReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2025, 12, 15),
        )
        assertTrue(partialSnapshot.hasPriorYearData)
        val partialKpis = requireNotNull(partialSnapshot.kpis)
        assertEquals(1, partialKpis.priorYearComparableBuckets)
        assertEquals(BigDecimal("20.0"), partialKpis.priorYearDeltaPercent)

        // If current Dec 2025 has only 5 covered days (< 7 day threshold) alongside regular months Jan..Nov 2025,
        // Dec 2025 is excluded from both YoY and period statistics (avg/min over the 11 regular months).
        val subThresholdReadings = listOf(
            reading(1L, 110L, LocalDate.of(2024, 12, 1), "1000.000"),
            reading(2L, 110L, LocalDate.of(2025, 1, 1), "1310.000"),
            reading(3L, 110L, LocalDate.of(2025, 12, 1), "4000.000"),
            reading(4L, 110L, LocalDate.of(2025, 12, 6), "4060.000"),
        )
        val subThresholdSnapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = subThresholdReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2025, 12, 6),
        )
        val subThresholdKpis = requireNotNull(subThresholdSnapshot.kpis)
        assertNull(subThresholdKpis.priorYearDeltaPercent)
        assertEquals(0, subThresholdKpis.priorYearComparableBuckets)
        assertEquals(11, subThresholdKpis.measuredBucketCount)

        // Fallback: when NO bucket reaches the minimum day threshold, stats fall back to all coveredDays > 0 buckets.
        val stubOnlyReadings = listOf(
            reading(1L, 110L, LocalDate.of(2025, 12, 1), "4000.000"),
            reading(2L, 110L, LocalDate.of(2025, 12, 6), "4060.000"),
        )
        val stubOnlySnapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = stubOnlyReadings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2025, 12, 6),
        )
        val stubOnlyKpis = requireNotNull(stubOnlySnapshot.kpis)
        assertNull(stubOnlyKpis.priorYearDeltaPercent)
        assertEquals(1, stubOnlyKpis.measuredBucketCount)
        assertEquals(BigDecimal("60.000"), stubOnlyKpis.averagePerBucket)
        assertEquals(AnalyticsBucketKey.Month(YearMonth.of(2025, 12)), stubOnlyKpis.minBucket?.key)
    }

    @Test
    fun `full two-year comparison stays accurate across leap year and non-leap year`() {
        val strom = meter(12L, 1200L, "Hausstrom", MeterType.ELECTRICITY_SINGLE, regStartId = 120L)
        // Full 2024 (leap year, 366 days @ 10 kWh/day = 3660 kWh)
        // Full 2025 (non-leap year, 365 days @ 11 kWh/day = 4015 kWh) -> true daily-rate YoY = +10.0%
        val readings = listOf(
            reading(1L, 120L, LocalDate.of(2024, 1, 1), "0.000"),
            reading(2L, 120L, LocalDate.of(2025, 1, 1), "3660.000"),
            reading(3L, 120L, LocalDate.of(2026, 1, 1), "7675.000"),
        )
        val snapshotDate = LocalDate.of(2025, 12, 31)

        val yearly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = snapshotDate,
        )
        assertEquals(2, yearly.buckets.size)
        assertTrue(yearly.hasPriorYearData)
        val yearlyKpis = requireNotNull(yearly.kpis)
        assertEquals(2, yearlyKpis.measuredBucketCount)
        assertEquals(BigDecimal("7675.000"), yearlyKpis.totalValue)
        assertEquals(BigDecimal("3837.500"), yearlyKpis.averagePerBucket)
        assertEquals(AnalyticsBucketKey.Year(2024), yearlyKpis.minBucket?.key)
        assertEquals(AnalyticsBucketKey.Year(2025), yearlyKpis.maxBucket?.key)
        assertEquals(1, yearlyKpis.priorYearComparableBuckets)
        assertEquals(BigDecimal("10.0"), yearlyKpis.priorYearDeltaPercent)

        val monthly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = snapshotDate,
        )
        assertTrue(monthly.hasPriorYearData)
        val monthlyKpis = requireNotNull(monthly.kpis)
        assertEquals(12, monthlyKpis.measuredBucketCount)
        assertEquals(12, monthlyKpis.priorYearComparableBuckets)
        assertEquals(BigDecimal("10.0"), monthlyKpis.priorYearDeltaPercent)
    }

    @Test
    fun `yearly 80-percent completeness threshold excludes 66-day partial first year from Avg and MinMax`() {
        val strom = meter(13L, 1300L, "Strom", MeterType.ELECTRICITY_SINGLE, regStartId = 130L)
        // 2025: 66 covered days [2025-10-27 .. 2026-01-01) -> 1282 kWh (< 290-day yearly threshold)
        // 2026: 347 covered days [2026-01-01 .. 2026-12-14) -> 6253 kWh (>= 290-day yearly threshold)
        val readings = listOf(
            reading(1L, 130L, LocalDate.of(2025, 10, 27), "39.000"),
            reading(2L, 130L, LocalDate.of(2026, 1, 1), "1321.000"),
            reading(3L, 130L, LocalDate.of(2026, 12, 14), "7574.000"),
        )

        val yearly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.YEARLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2026, 12, 15),
        )

        assertEquals(2, yearly.buckets.size)
        assertEquals(66L, yearly.buckets[0].coveredDays)
        assertEquals(BigDecimal("1282.000"), yearly.buckets[0].primaryValue)
        assertEquals(347L, yearly.buckets[1].coveredDays)
        assertEquals(BigDecimal("6253.000"), yearly.buckets[1].primaryValue)

        val kpis = requireNotNull(yearly.kpis)
        // Totals & daily average keep ALL 413 measured days; Avg/Year & Min/Max only use the complete year 2026.
        assertEquals(BigDecimal("7535.000"), kpis.totalValue)
        assertEquals(413L, kpis.totalCoveredDays)
        assertEquals(1, kpis.measuredBucketCount)
        assertEquals(BigDecimal("6253.000"), kpis.averagePerBucket)
        assertEquals(AnalyticsBucketKey.Year(2026), kpis.minBucket?.key)
        assertEquals(AnalyticsBucketKey.Year(2026), kpis.maxBucket?.key)
    }

    @Test
    fun `monthly 80-percent completeness threshold excludes mid-month partial December from Avg and Min`() {
        val strom = meter(14L, 1400L, "Strom", MeterType.ELECTRICITY_SINGLE, regStartId = 140L)
        // 11 full months (Jan..Nov 2026): 500 kWh each (Nov = 450 kWh true minimum), total 5450 kWh.
        // Ongoing Dec 2026: 13 covered days [Dec 1 .. Dec 14) -> 260 kWh (< 24-day monthly threshold).
        val readings = listOf(
            reading(1L, 140L, LocalDate.of(2026, 1, 1), "1000.000"),
            reading(2L, 140L, LocalDate.of(2026, 2, 1), "1500.000"),
            reading(3L, 140L, LocalDate.of(2026, 3, 1), "2000.000"),
            reading(4L, 140L, LocalDate.of(2026, 4, 1), "2500.000"),
            reading(5L, 140L, LocalDate.of(2026, 5, 1), "3000.000"),
            reading(6L, 140L, LocalDate.of(2026, 6, 1), "3500.000"),
            reading(7L, 140L, LocalDate.of(2026, 7, 1), "4000.000"),
            reading(8L, 140L, LocalDate.of(2026, 8, 1), "4500.000"),
            reading(9L, 140L, LocalDate.of(2026, 9, 1), "5000.000"),
            reading(10L, 140L, LocalDate.of(2026, 10, 1), "5500.000"),
            reading(11L, 140L, LocalDate.of(2026, 11, 1), "6000.000"),
            reading(12L, 140L, LocalDate.of(2026, 12, 1), "6450.000"), // Nov = 450 kWh
            reading(13L, 140L, LocalDate.of(2026, 12, 14), "6710.000"), // Dec = 260 kWh over 13 days
        )

        val monthly = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = emptyList(),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2026, 12, 15),
        )

        // All 12 chart bars remain visible (incl. partial Dec 2026)
        assertEquals(12, monthly.buckets.count { it.hasMeasuredData })
        val decBucket = monthly.buckets.first { it.key == AnalyticsBucketKey.Month(YearMonth.of(2026, 12)) }
        assertEquals(13L, decBucket.coveredDays)
        assertEquals(BigDecimal("260.000"), decBucket.primaryValue)

        val kpis = requireNotNull(monthly.kpis)
        // Period total includes Dec (5450 + 260 = 5710 kWh), while Avg/Month & Min exclude partial Dec (< 24d).
        assertEquals(BigDecimal("5710.000"), kpis.totalValue)
        assertEquals(11, kpis.measuredBucketCount)
        assertEquals(BigDecimal("495.455"), kpis.averagePerBucket) // 5450 / 11
        assertEquals(AnalyticsBucketKey.Month(YearMonth.of(2026, 11)), kpis.minBucket?.key)
        assertEquals(BigDecimal("450.000"), kpis.minBucket?.primaryValue)
    }

    @Test
    fun `timeline events stay pure typed domain models without hardcoded German fallback labels`() {
        val strom = meter(15L, 1500L, "Electricity", MeterType.ELECTRICITY_SINGLE, regStartId = 150L)
        val readings = listOf(
            reading(1L, 150L, LocalDate.of(2026, 1, 1), "100.000"),
            reading(2L, 150L, LocalDate.of(2026, 6, 1), "500.000", note = "Spring check"),
        )
        // Replacement referencing an unmapped legacy meter ID must expose null rather than German fallback text
        val replacement = MeterReplacement(
            id = 99L,
            supplyPointId = 1500L,
            oldMeterId = 999L,
            newMeterId = 15L,
            removedOn = LocalDate.of(2026, 3, 1),
            installedOn = LocalDate.of(2026, 3, 1),
            note = null,
        )
        val contract = ContractWithPeriods(
            contract = Contract(id = 15L, supplyPointId = 1500L, providerName = "EWR", tariffName = "Basis", createdAtEpochMillis = 1L),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 15L,
                    contractId = 15L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    workPriceCtPerKwh = BigDecimal("35.05"),
                ),
            ),
        )

        val snapshot = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(strom),
            allReadings = readings,
            allContracts = listOf(contract),
            allReplacements = listOf(replacement),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = LocalDate.of(2026, 12, 15),
        )

        val repEvent = snapshot.events.filterIsInstance<AnalyticsTimelineEvent.MeterReplacementEvent>().single()
        assertNull(repEvent.oldMeterName)
        assertEquals("Electricity", repEvent.newMeterName)

        val tariffEvent = snapshot.events.filterIsInstance<AnalyticsTimelineEvent.TariffChangeEvent>().single()
        assertEquals("EWR", tariffEvent.providerName)
        assertEquals("Electricity", tariffEvent.supplyPointName)
        assertEquals("Basis", tariffEvent.tariffName)

        val noteEvent = snapshot.events.filterIsInstance<AnalyticsTimelineEvent.ReadingNote>().single()
        assertEquals("Electricity", noteEvent.meterName)
        assertEquals("Spring check", noteEvent.note)
    }
}
