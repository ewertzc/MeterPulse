package com.meterpulse.app.domain.usecase

import com.meterpulse.app.domain.math.PrepaymentTrafficLight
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
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildDashboardSnapshotUseCaseTest {

    @Test
    fun `aggregates Abschlags-Ampel across PV bidirectional and Gas contracts`() {
        val pvMeter = MeterWithRegisters(
            meter = Meter(
                id = 1L,
                supplyPointId = 10L,
                name = "Hausstrom PV",
                meterType = MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
                meterNumber = "1ISK001",
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 101L, meterId = 1L, role = RegisterRole.GRID_IMPORT, sortOrder = 0),
                MeterRegister(id = 102L, meterId = 1L, role = RegisterRole.PV_FEED_IN, sortOrder = 1),
            ),
        )
        val gasMeter = MeterWithRegisters(
            meter = Meter(
                id = 2L,
                supplyPointId = 20L,
                name = "Gasheizung",
                meterType = MeterType.GAS,
                meterNumber = "GAS-99",
                createdAtEpochMillis = 2L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 2L, role = RegisterRole.GAS_VOLUME, sortOrder = 0),
            ),
        )

        val readings = listOf(
            // PV: 30 days, 300 kWh import (10 kWh/day), 600 kWh feed-in (20 kWh/day)
            Reading(id = 1L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1300")),
            Reading(id = 3L, registerId = 102L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("500")),
            Reading(id = 4L, registerId = 102L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1100")),
            // Gas: 30 days, 90 m3 (3 m3/day)
            Reading(id = 5L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("2000")),
            Reading(id = 6L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("2090")),
        )

        val contracts = listOf(
            ContractWithPeriods(
                contract = Contract(
                    id = 1L,
                    supplyPointId = 10L,
                    providerName = "Stadtwerke",
                    tariffName = "Ökostrom",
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
                        basePriceEurPerMonth = BigDecimal("12.00"),
                        monthlyPrepaymentEur = BigDecimal("90.00"),
                        workPriceCtPerKwh = BigDecimal("30.00"),
                        feedInTariffCtPerKwh = BigDecimal("8.00"),
                    ),
                ),
            ),
            ContractWithPeriods(
                contract = Contract(
                    id = 2L,
                    supplyPointId = 20L,
                    providerName = "Gasversorger",
                    tariffName = "Gas Fix",
                    billingCycleStartMonth = 1,
                    billingCycleStartDay = 1,
                    prepaymentMonthsPerYear = 12,
                    createdAtEpochMillis = 2L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 2L,
                        contractId = 2L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        basePriceEurPerMonth = BigDecimal("14.00"),
                        monthlyPrepaymentEur = BigDecimal("130.00"),
                        workPriceCtPerKwh = BigDecimal("10.00"),
                        gasZFactor = BigDecimal("0.95"),
                        gasCalorificValueHs = BigDecimal("11.2"),
                    ),
                ),
            ),
        )

        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(pvMeter, gasMeter),
            allReadings = readings,
            allContracts = contracts,
            asOfDate = LocalDate.of(2026, 2, 1),
        )

        assertEquals(2, snapshot.activeMeters.size)
        assertEquals(2, snapshot.ampelSummary.projectedContractCount)
        assertNotNull(snapshot.ampelSummary.projectedBalanceEur)
        assertEquals(PrepaymentTrafficLight.CREDIT, snapshot.ampelSummary.status)
        assertTrue(snapshot.ampelSummary.projectedBalanceEur!! > BigDecimal.ZERO)

        val pvSummary = snapshot.activeMeters.first { it.meterWithRegisters.meter.id == 1L }
        assertEquals(2, pvSummary.registerSummaries.size)
        assertEquals(0, BigDecimal("300").compareTo(pvSummary.registerSummaries[0].deltaSincePrevious))
        assertEquals(0, BigDecimal("10").compareTo(pvSummary.registerSummaries[0].dailyAverage))
        assertEquals(0, BigDecimal("600").compareTo(pvSummary.registerSummaries[1].deltaSincePrevious))
    }

    @Test
    fun `buildMeterHistory computes rollover delta and sorts newest first`() {
        val meter = MeterWithRegisters(
            meter = Meter(
                id = 5L,
                supplyPointId = 50L,
                name = "Strom Alt",
                meterType = MeterType.ELECTRICITY_SINGLE,
                meterNumber = "OLD-5",
                rolloverDigits = 5,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(
                    id = 501L,
                    meterId = 5L,
                    role = RegisterRole.SINGLE_TARIFF,
                    unit = MeasurementUnit.KWH,
                    rolloverDigits = 5,
                ),
            ),
        )
        val readings = listOf(
            Reading(id = 1L, registerId = 501L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("99800")),
            Reading(id = 2L, registerId = 501L, readingDate = LocalDate.of(2026, 1, 21), recordedAtEpochMillis = 2L, value = BigDecimal("100"), isRollover = true),
        )

        val history = BuildDashboardSnapshotUseCase.buildMeterHistory(meter, readings)
        assertEquals(2, history.size)
        assertEquals(2L, history[0].reading.id)
        assertEquals(0, BigDecimal("300").compareTo(history[0].deltaFromPrevious))
        assertEquals(20L, history[0].daysFromPrevious)
        assertEquals(0, BigDecimal("15").compareTo(history[0].dailyAverage))
        assertTrue(history[0].wasRollover)
    }

    @Test
    fun `sparkline returns empty or insufficient for 0 and 1 covered months and 6 or 12 points for longer histories`() {
        val meter0 = singleMeter(id = 1L, spId = 10L, name = "Neu Leer", type = MeterType.ELECTRICITY_SINGLE, regId = 101L)
        val meter1 = singleMeter(id = 2L, spId = 20L, name = "Ein Monat", type = MeterType.ELECTRICITY_SINGLE, regId = 201L)
        val meter6 = singleMeter(id = 3L, spId = 30L, name = "Sechs Monate", type = MeterType.HEAT_KWH, regId = 301L)
        val meter15 = singleMeter(id = 4L, spId = 40L, name = "Fünfzehn Monate", type = MeterType.WATER_COLD, regId = 401L)

        val readings = buildList {
            // meter0: only 1 reading -> 0 covered intervals
            add(Reading(id = 1L, registerId = 101L, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")))

            // meter1: 2 readings inside the exact same month -> 1 covered month (< 2 -> no sparkline)
            add(Reading(id = 2L, registerId = 201L, readingDate = LocalDate.of(2026, 6, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")))
            add(Reading(id = 3L, registerId = 201L, readingDate = LocalDate.of(2026, 6, 20), recordedAtEpochMillis = 2L, value = BigDecimal("290")))

            // meter6: readings from Jan 1 to Jul 1 -> covers 6 full months (Jan..Jun)
            var heatVal = BigDecimal("1000")
            var idSeq = 10L
            for (monthOffset in 0..6) {
                val date = LocalDate.of(2026, 1, 1).plusMonths(monthOffset.toLong())
                add(Reading(id = idSeq++, registerId = 301L, readingDate = date, recordedAtEpochMillis = idSeq, value = heatVal))
                heatVal = heatVal.add(BigDecimal((monthOffset + 1) * 100))
            }

            // meter15: readings spanning 15 months (2025-03-01 to 2026-06-01) -> sparkline capped at 12 months
            var waterVal = BigDecimal("50")
            for (monthOffset in 0..15) {
                val date = LocalDate.of(2025, 3, 1).plusMonths(monthOffset.toLong())
                add(Reading(id = idSeq++, registerId = 401L, readingDate = date, recordedAtEpochMillis = idSeq, value = waterVal))
                waterVal = waterVal.add(BigDecimal("10"))
            }
        }

        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(meter0, meter1, meter6, meter15),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = LocalDate.of(2026, 7, 1),
        )

        val s0 = snapshot.activeMeters.first { it.meterWithRegisters.meter.id == 1L }.sparkline
        assertFalse(s0.hasEnoughData)
        assertTrue(s0.monthlyValues.isEmpty())
        assertEquals(SparklineTrend.NONE, s0.trend)

        val s1 = snapshot.activeMeters.first { it.meterWithRegisters.meter.id == 2L }.sparkline
        assertFalse(s1.hasEnoughData)
        assertEquals(1, s1.monthlyValues.size)
        assertEquals(SparklineTrend.NONE, s1.trend)

        val s6 = snapshot.activeMeters.first { it.meterWithRegisters.meter.id == 3L }.sparkline
        assertTrue(s6.hasEnoughData)
        assertEquals(6, s6.monthlyValues.size)
        assertEquals(SparklineTrend.UP, s6.trend)

        val s15 = snapshot.activeMeters.first { it.meterWithRegisters.meter.id == 4L }.sparkline
        assertTrue(s15.hasEnoughData)
        assertEquals(12, s15.monthlyValues.size)
        assertTrue(s15.monthlyValues.all { it.isFinite() && it > 0.0 })
    }

    @Test
    fun `costMixSegments includes HEAT_KWH and handles zero prepayment and negative net cost safely`() {
        val electricity = singleMeter(id = 1L, spId = 10L, name = "Hausstrom", type = MeterType.ELECTRICITY_SINGLE, regId = 101L)
        val heat = singleMeter(id = 2L, spId = 20L, name = "Wärmezähler", type = MeterType.HEAT_KWH, regId = 201L)
        val pvOnly = singleMeter(id = 3L, spId = 30L, name = "PV Einspeiser", type = MeterType.PV_FEED_IN_ONLY, regId = 301L)

        val readings = listOf(
            // Electricity: 30 days, 300 kWh
            Reading(id = 1L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 101L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1300")),
            // Heat: 30 days, 600 kWh
            Reading(id = 3L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("500")),
            Reading(id = 4L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("1100")),
            // PV feed-in only: 30 days, 500 kWh -> negative net cost (credit)
            Reading(id = 5L, registerId = 301L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("100")),
            Reading(id = 6L, registerId = 301L, readingDate = LocalDate.of(2026, 1, 31), recordedAtEpochMillis = 2L, value = BigDecimal("600")),
        )

        val contracts = listOf(
            ContractWithPeriods(
                contract = Contract(
                    id = 1L,
                    supplyPointId = 10L,
                    providerName = "Stadtwerke",
                    tariffName = "Strom Fix",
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
                        basePriceEurPerMonth = BigDecimal("10.00"),
                        monthlyPrepaymentEur = BigDecimal("120.00"),
                        workPriceCtPerKwh = BigDecimal("30.00"),
                    ),
                ),
            ),
            ContractWithPeriods(
                contract = Contract(
                    id = 2L,
                    supplyPointId = 20L,
                    providerName = "Fernwärme",
                    tariffName = "Wärme Basis",
                    billingCycleStartMonth = 1,
                    billingCycleStartDay = 1,
                    prepaymentMonthsPerYear = 12,
                    createdAtEpochMillis = 2L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 2L,
                        contractId = 2L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        basePriceEurPerMonth = BigDecimal("15.00"),
                        // 0 EUR prepayment configured!
                        monthlyPrepaymentEur = BigDecimal.ZERO,
                        workPriceCtPerKwh = BigDecimal("12.00"),
                    ),
                ),
            ),
            ContractWithPeriods(
                contract = Contract(
                    id = 3L,
                    supplyPointId = 30L,
                    providerName = "Netzbetreiber",
                    tariffName = "EEG",
                    billingCycleStartMonth = 1,
                    billingCycleStartDay = 1,
                    prepaymentMonthsPerYear = 12,
                    createdAtEpochMillis = 3L,
                ),
                tariffPeriods = listOf(
                    TariffPeriod(
                        id = 3L,
                        contractId = 3L,
                        validFrom = LocalDate.of(2026, 1, 1),
                        basePriceEurPerMonth = BigDecimal.ZERO,
                        monthlyPrepaymentEur = BigDecimal("10.00"),
                        feedInTariffCtPerKwh = BigDecimal("8.20"),
                    ),
                ),
            ),
        )

        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(electricity, heat, pvOnly),
            allReadings = readings,
            allContracts = contracts,
            asOfDate = LocalDate.of(2026, 2, 1),
        )

        val ampel = snapshot.ampelSummary
        assertTrue(ampel.hasAnyPrepaymentConfigured)

        // Only Electricity and Heat have positive net costs; PV surplus is excluded from positive cost-mix bar
        assertEquals(2, ampel.costMixSegments.size)
        assertTrue(ampel.costMixSegments.any { it.medium == UtilityMedium.HEAT })
        assertTrue(ampel.costMixSegments.any { it.medium == UtilityMedium.ELECTRICITY })
        val totalShare = ampel.costMixSegments.sumOf { it.shareFraction.toDouble() }
        assertEquals(1.0, totalShare, 0.001)
        assertTrue(ampel.costMixSegments[0].projectedNetCostEur >= ampel.costMixSegments[1].projectedNetCostEur)

        val heatItem = ampel.contractItems.first { it.medium == UtilityMedium.HEAT }
        assertFalse(heatItem.hasPrepaymentConfigured)
        assertNull(heatItem.prepaymentCoverageFraction)

        val elecItem = ampel.contractItems.first { it.medium == UtilityMedium.ELECTRICITY }
        assertTrue(elecItem.hasPrepaymentConfigured)
        val elecCoverage = elecItem.prepaymentCoverageFraction
        assertNotNull(elecCoverage)
        assertTrue(elecCoverage != null && elecCoverage.isFinite() && elecCoverage > 0f)

        // PV feed-in surplus (projectedNetCostEur <= 0) must not produce NaN/div-by-0
        val pvItem = ampel.contractItems.first { it.medium == UtilityMedium.PV_FEED_IN }
        assertTrue(pvItem.hasPrepaymentConfigured)
        assertEquals(1f, pvItem.prepaymentCoverageFraction)
    }

    @Test
    fun `sparkline uses daily average per month so partial current month does not drop artificially`() {
        val meter = singleMeter(id = 7L, spId = 70L, name = "Strom Konstant", type = MeterType.ELECTRICITY_SINGLE, regId = 701L)

        // Constant 10 kWh/day from Jan 1 through Dec 9 (342 days -> Dec has only 9 covered days!)
        val readings = listOf(
            Reading(id = 1L, registerId = 701L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 701L, readingDate = LocalDate.of(2026, 12, 9), recordedAtEpochMillis = 2L, value = BigDecimal("4420")),
        )

        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = LocalDate.of(2026, 12, 9),
        )

        val sparkline = snapshot.activeMeters.first().sparkline
        assertTrue(sparkline.hasEnoughData)
        assertEquals(12, sparkline.monthlyValues.size)
        assertEquals(YearMonth.of(2026, 1), sparkline.firstMonth)
        assertEquals(YearMonth.of(2026, 12), sparkline.lastMonth)
        assertEquals(SparklineTrend.FLAT, sparkline.trend)
        // Every month (including partial Dec with 9 days) must stay flat around 10.0 kWh/day — no cliff!
        sparkline.monthlyValues.forEach { dailyAvg ->
            assertEquals(10.0, dailyAvg, 0.05)
        }
    }

    @Test
    fun `sparkline drops single-day trailing partial month noise when prior months exist`() {
        val meter = singleMeter(id = 8L, spId = 80L, name = "Strom Rauschen", type = MeterType.ELECTRICITY_SINGLE, regId = 801L)

        // Covered through Jul 1 (Jan..Jun full months), plus a 1-day jump on Jul 2 (only 1 covered day in July)
        val readings = listOf(
            Reading(id = 1L, registerId = 801L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("1000")),
            Reading(id = 2L, registerId = 801L, readingDate = LocalDate.of(2026, 7, 1), recordedAtEpochMillis = 2L, value = BigDecimal("2810")),
            Reading(id = 3L, registerId = 801L, readingDate = LocalDate.of(2026, 7, 2), recordedAtEpochMillis = 3L, value = BigDecimal("2910")),
        )

        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(meter),
            allReadings = readings,
            allContracts = emptyList(),
            asOfDate = LocalDate.of(2026, 7, 2),
        )

        val sparkline = snapshot.activeMeters.first().sparkline
        assertTrue(sparkline.hasEnoughData)
        assertEquals(6, sparkline.monthlyValues.size)
        assertEquals(YearMonth.of(2026, 1), sparkline.firstMonth)
        assertEquals(YearMonth.of(2026, 6), sparkline.lastMonth)
    }

    @Test
    fun `empty database produces clean first-launch snapshot without dummy data or euro totals`() {
        val snapshot = BuildDashboardSnapshotUseCase.build(
            allMeters = emptyList(),
            allReadings = emptyList(),
            allContracts = emptyList(),
            asOfDate = LocalDate.of(2026, 12, 12),
        )

        assertTrue(snapshot.activeMeters.isEmpty())
        assertTrue(snapshot.archivedMeters.isEmpty())
        assertEquals(0, snapshot.archivedMeterCount)
        assertEquals(PrepaymentTrafficLight.NO_CONTRACT_DATA, snapshot.ampelSummary.status)
        assertNull(snapshot.ampelSummary.projectedBalanceEur)
        assertNull(snapshot.ampelSummary.projectedNetCostEur)
        assertNull(snapshot.ampelSummary.projectedPrepaymentTotalEur)
        assertNull(snapshot.ampelSummary.totalPositiveProjectedCostEur)
        assertEquals(0, snapshot.ampelSummary.activeContractCount)
        assertEquals(0, snapshot.ampelSummary.projectedContractCount)
        assertTrue(snapshot.ampelSummary.contractItems.isEmpty())
        assertTrue(snapshot.ampelSummary.costMixSegments.isEmpty())
        assertFalse(snapshot.ampelSummary.hasAnyPrepaymentConfigured)
    }

    private fun singleMeter(
        id: Long,
        spId: Long,
        name: String,
        type: MeterType,
        regId: Long,
    ): MeterWithRegisters {
        val role = type.defaultRegisterRoles.first()
        return MeterWithRegisters(
            meter = Meter(
                id = id,
                supplyPointId = spId,
                name = name,
                meterType = type,
                meterNumber = "NR-$id",
                createdAtEpochMillis = id,
            ),
            registers = listOf(
                MeterRegister(
                    id = regId,
                    meterId = id,
                    role = role,
                    unit = role.unit,
                    sortOrder = 0,
                ),
            ),
        )
    }
}
