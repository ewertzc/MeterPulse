package com.meterpulse.app.domain.widget

import com.meterpulse.app.domain.math.PrepaymentGaugeCalculator
import com.meterpulse.app.domain.math.PrepaymentThresholds
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.usecase.BuildDashboardSnapshotUseCase
import com.meterpulse.app.domain.usecase.MeterCardSummary
import com.meterpulse.app.domain.usecase.RegisterSummary
import java.time.LocalDate

object BuildWidgetSnapshotUseCase {

    const val MAX_METER_ROWS: Int = 3

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        asOfDate: LocalDate,
        thresholds: PrepaymentThresholds = PrepaymentThresholds(),
        maxMeterRows: Int = MAX_METER_ROWS,
    ): WidgetSnapshot {
        val dashboard = BuildDashboardSnapshotUseCase.build(
            allMeters = allMeters,
            allReadings = allReadings,
            allContracts = allContracts,
            asOfDate = asOfDate,
            thresholds = thresholds,
        )

        val activeMeters = dashboard.activeMeters
        if (activeMeters.isEmpty()) {
            return WidgetSnapshot.empty(asOfDate)
        }

        val ampel = dashboard.ampelSummary
        val latestReadingDate = activeMeters.mapNotNull { it.latestReadingDate }.maxOrNull()

        val safeRowLimit = maxMeterRows.coerceAtLeast(0)
        val prioritizedMeters = activeMeters.sortedWith(
            compareByDescending<MeterCardSummary> { it.projection?.projectedBalanceEur != null }
                .thenByDescending { it.balconySolarSummary?.periodSavingsEur != null }
                .thenByDescending { it.latestReadingDate != null }
                .thenBy { it.meterWithRegisters.meter.meterType.primaryMedium.ordinal }
                .thenBy { it.meterWithRegisters.meter.name.lowercase() }
                .thenBy { it.meterWithRegisters.meter.id },
        )

        val rows = prioritizedMeters.take(safeRowLimit).map { summary ->
            val meter = summary.meterWithRegisters.meter
            val primaryRegister = selectPrimaryRegisterSummary(summary.registerSummaries)
            val fallbackUnit = meter.meterType.defaultRegisterRoles.first().unit
            val projection = summary.projection
            val solarSummary = summary.balconySolarSummary
            WidgetMeterRow(
                meterId = meter.id,
                meterName = meter.name,
                medium = meter.meterType.primaryMedium,
                latestReadingValue = primaryRegister?.latestReading?.value,
                unit = primaryRegister?.register?.unit ?: fallbackUnit,
                latestReadingDate = summary.latestReadingDate,
                projectedBalanceEur = projection?.projectedBalanceEur,
                trafficLight = projection?.status?.takeIf {
                    it == PrepaymentTrafficLight.CREDIT ||
                        it == PrepaymentTrafficLight.ON_TRACK ||
                        it == PrepaymentTrafficLight.DEFICIT
                },
                sparklinePoints = WidgetSparklineNormalizer.normalize(summary.sparkline.monthlyValues),
                sparklineTrend = summary.sparkline.trend,
                isBalconySolar = meter.meterType.isBalconySolar,
                solarSavingsEur = solarSummary?.periodSavingsEur,
                isSavingsEstimated = solarSummary?.isEstimatedViaElectricityTariff == true,
            )
        }

        val hasProjected = ampel.projectedContractCount > 0 && ampel.projectedBalanceEur != null
        val gaugeModel = if (hasProjected) {
            PrepaymentGaugeCalculator.compute(
                rawSegments = ampel.costMixSegments,
                projectedCycleCostEur = ampel.projectedNetCostEur,
                totalPrepaymentsEur = ampel.projectedPrepaymentTotalEur,
                strokeWidthDp = 13f,
                arcDiameterDp = 128f,
                visualGapDeg = 4.5f,
            )
        } else {
            null
        }

        return WidgetSnapshot(
            asOfDate = asOfDate,
            hasMeters = true,
            activeMeterCount = activeMeters.size,
            hasProjectedContracts = hasProjected,
            status = ampel.status,
            projectedBalanceEur = ampel.projectedBalanceEur,
            projectedNetCostEur = ampel.projectedNetCostEur,
            projectedPrepaymentTotalEur = ampel.projectedPrepaymentTotalEur,
            latestReadingDate = latestReadingDate,
            meterRows = rows,
            remainingMeterCount = (activeMeters.size - rows.size).coerceAtLeast(0),
            gaugeModel = gaugeModel,
            hasAnyPrepaymentConfigured = ampel.hasAnyPrepaymentConfigured,
        )
    }

    private fun selectPrimaryRegisterSummary(
        summaries: List<RegisterSummary>,
    ): RegisterSummary? {
        if (summaries.isEmpty()) return null
        return summaries.firstOrNull { it.register.role == RegisterRole.SINGLE_TARIFF }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.HIGH_TARIFF_HT }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.GRID_IMPORT }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.SOLAR_GENERATION }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.GAS_VOLUME }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.HEAT_ENERGY }
            ?: summaries.firstOrNull { it.register.role == RegisterRole.WATER_VOLUME }
            ?: summaries.first()
    }
}
