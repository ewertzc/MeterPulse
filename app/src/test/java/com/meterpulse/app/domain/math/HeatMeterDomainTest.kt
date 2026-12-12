package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.AnalyticsScope
import com.meterpulse.app.domain.analytics.BuildAnalyticsSnapshotUseCase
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
import com.meterpulse.app.domain.usecase.BuildDashboardSnapshotUseCase
import java.math.BigDecimal
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeatMeterDomainTest {

    @Test
    fun `heat meter tariff cost calculates directly in kWh without gas z or Hs factors`() {
        val readings = listOf(
            Reading(id = 1L, registerId = 10L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("10000")),
            Reading(id = 2L, registerId = 10L, readingDate = LocalDate.of(2026, 2, 1), recordedAtEpochMillis = 2L, value = BigDecimal("11000")),
        )
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(
                registerId = 10L,
                role = RegisterRole.HEAT_ENERGY,
                unit = MeasurementUnit.KWH,
                rolloverDigits = 5,
                readings = readings,
            ),
        )
        val contract = ContractWithPeriods(
            contract = Contract(
                id = 1L,
                supplyPointId = 1L,
                providerName = "Stadtwerke Fernwärme",
                tariffName = "Wärme Direkt",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 1L,
                    contractId = 1L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("20.00"),
                    monthlyPrepaymentEur = BigDecimal("140.00"),
                    annualBonusEur = BigDecimal("50.00"),
                    workPriceCtPerKwh = BigDecimal("12.00"),
                    gasZFactor = null,
                    gasCalorificValueHs = null,
                ),
            ),
        )

        val result = TariffCostCalculator.calculatePeriodCost(
            range = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31)),
            meterType = MeterType.HEAT_KWH,
            timelinesByRole = mapOf(RegisterRole.HEAT_ENERGY to timeline),
            contracts = listOf(contract),
            bonusAllocationMode = BonusAllocationMode.ONCE_PER_BILLING_YEAR,
        )

        assertEquals(CostCalculationStatus.COMPLETE, result.status)
        assertEquals(MeasurementUnit.KWH, result.nativeUnit)
        assertNull(result.gasThermalKwh)
        assertEquals(0, BigDecimal("1000.000").compareTo(result.totalRawConsumption))
        // 1000 kWh * 12 ct/kWh = 120.00 € energy + 20.00 € base - 50.00 € bonus = 90.00 € net
        assertEquals(0, BigDecimal("120.00").compareTo(result.energyCostEur))
        assertEquals(0, BigDecimal("20.00").compareTo(result.baseCostEur))
        assertEquals(0, BigDecimal("50.00").compareTo(result.bonusCreditEur))
        assertEquals(0, BigDecimal("90.00").compareTo(result.netCostEur))
    }

    @Test
    fun `heat meter integrates end-to-end across prepayment projection, dashboard, analytics, and plausibility`() {
        val heatMeter = MeterWithRegisters(
            meter = Meter(
                id = 20L,
                supplyPointId = 200L,
                name = "Wärmezähler Wohnung",
                meterType = MeterType.HEAT_KWH,
                meterNumber = "QUNDIS-1095",
                rolloverDigits = 5,
                createdAtEpochMillis = 1L,
            ),
            registers = listOf(
                MeterRegister(id = 201L, meterId = 20L, role = RegisterRole.HEAT_ENERGY, sortOrder = 0),
            ),
        )
        val heatReadings = listOf(
            Reading(id = 10L, registerId = 201L, readingDate = LocalDate.of(2026, 1, 1), recordedAtEpochMillis = 1L, value = BigDecimal("10000")),
            Reading(id = 11L, registerId = 201L, readingDate = LocalDate.of(2026, 4, 1), recordedAtEpochMillis = 2L, value = BigDecimal("12700")),
        )
        val heatContract = ContractWithPeriods(
            contract = Contract(
                id = 2L,
                supplyPointId = 200L,
                providerName = "Fernwärme Nord",
                tariffName = "Basis Wärme",
                billingCycleStartMonth = 1,
                billingCycleStartDay = 1,
                prepaymentMonthsPerYear = 12,
                isActive = true,
                createdAtEpochMillis = 1L,
            ),
            tariffPeriods = listOf(
                TariffPeriod(
                    id = 2L,
                    contractId = 2L,
                    validFrom = LocalDate.of(2026, 1, 1),
                    validUntil = null,
                    basePriceEurPerMonth = BigDecimal("15.00"),
                    monthlyPrepaymentEur = BigDecimal("160.00"),
                    annualBonusEur = BigDecimal.ZERO,
                    workPriceCtPerKwh = BigDecimal("12.00"),
                ),
            ),
        )

        val asOf = LocalDate.of(2026, 4, 1)
        val dashboard = BuildDashboardSnapshotUseCase.build(
            allMeters = listOf(heatMeter),
            allReadings = heatReadings,
            allContracts = listOf(heatContract),
            asOfDate = asOf,
        )
        assertEquals(1, dashboard.activeMeters.size)
        val card = dashboard.activeMeters.first()
        assertEquals(UtilityMedium.HEAT, card.meterWithRegisters.meter.meterType.primaryMedium)
        assertNotNull(card.projection)
        assertEquals(PrepaymentTrafficLight.CREDIT, card.projection!!.status)
        assertEquals(PrepaymentTrafficLight.CREDIT, dashboard.ampelSummary.status)
        assertNotNull(card.observedPeriodCost?.netCostEur)

        // Analytics: consumption (kWh) and cost (€)
        val consumptionSnap = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(heatMeter),
            allReadings = heatReadings,
            allContracts = listOf(heatContract),
            selectedScope = AnalyticsScope.SupplyPoint(200L),
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.CONSUMPTION,
            asOfDate = asOf,
        )
        assertEquals(UtilityMedium.HEAT, consumptionSnap.selectedMedium)
        assertEquals(MeasurementUnit.KWH, consumptionSnap.primaryUnit)
        assertNull(consumptionSnap.secondaryUnit)
        assertNotNull(consumptionSnap.kpis?.projectedAnnualValue)
        assertTrue(consumptionSnap.kpis!!.projectedAnnualValue!! > BigDecimal("10000"))

        val costSnap = BuildAnalyticsSnapshotUseCase.build(
            allMeters = listOf(heatMeter),
            allReadings = heatReadings,
            allContracts = listOf(heatContract),
            selectedScope = AnalyticsScope.AllTotalCosts,
            granularity = AnalyticsGranularity.MONTHLY,
            requestedMetric = AnalyticsMetric.COST,
            asOfDate = asOf,
        )
        assertEquals(1, costSnap.includedSupplyPointsInTotalCosts)
        assertNotNull(costSnap.kpis?.projectedAnnualValue)

        // Plausibility: normal daily heating consumption (30 kWh/day) clean, 600 kWh/day flags spike
        val cleanCheck = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 4, 11),
            candidateValue = BigDecimal("13000"),
            isRolloverMarked = false,
            existingReadings = heatReadings,
            registerRole = RegisterRole.HEAT_ENERGY,
            rolloverDigits = 5,
            asOfDate = LocalDate.of(2026, 4, 11),
        )
        assertTrue(cleanCheck.isClean)

        val spikeCheck = ReadingPlausibilityChecker.check(
            candidateDate = LocalDate.of(2026, 4, 2),
            candidateValue = BigDecimal("13300"),
            isRolloverMarked = false,
            existingReadings = heatReadings,
            registerRole = RegisterRole.HEAT_ENERGY,
            rolloverDigits = 5,
            asOfDate = LocalDate.of(2026, 4, 2),
        )
        assertFalse(spikeCheck.isClean)
        assertTrue(spikeCheck.findings.any { it is PlausibilityFinding.ImplausibleJump })
    }
}
