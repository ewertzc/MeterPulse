package com.meterpulse.app.domain.analytics

import com.meterpulse.app.domain.math.BalconySolarSavingsCalculator
import com.meterpulse.app.domain.math.BonusAllocationMode
import com.meterpulse.app.domain.math.ConsumptionInterpolator
import com.meterpulse.app.domain.math.ConsumptionTimeline
import com.meterpulse.app.domain.math.CostCalculationStatus
import com.meterpulse.app.domain.math.DateRange
import com.meterpulse.app.domain.math.DomainMathConfig
import com.meterpulse.app.domain.math.PeriodCostResult
import com.meterpulse.app.domain.math.PrepaymentProjectionEngine
import com.meterpulse.app.domain.math.PrepaymentProjectionResult
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.RegisterReadingSegment
import com.meterpulse.app.domain.math.TariffCostCalculator
import com.meterpulse.app.domain.math.YearQuarter
import com.meterpulse.app.domain.math.roundCurrency
import com.meterpulse.app.domain.math.roundReading
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.MeterReplacement
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

object BuildAnalyticsSnapshotUseCase {

    private const val DEFAULT_MONTHLY_BUCKET_COUNT = 12
    private const val MIN_QUARTERLY_BUCKET_COUNT = 4
    private const val MAX_QUARTERLY_BUCKET_COUNT = 8
    private const val MAX_YEARLY_BUCKET_COUNT = 10

    private const val MIN_YOY_DAYS_MONTHLY = 7L
    private const val MIN_YOY_DAYS_QUARTERLY = 30L
    private const val MIN_YOY_DAYS_YEARLY = 60L

    private const val MIN_STAT_DAYS_MONTHLY = 24L
    private const val MIN_STAT_DAYS_QUARTERLY = 72L
    private const val MIN_STAT_DAYS_YEARLY = 290L

    fun build(
        allMeters: List<MeterWithRegisters>,
        allReadings: List<Reading>,
        allContracts: List<ContractWithPeriods>,
        allReplacements: List<MeterReplacement> = emptyList(),
        selectedScope: AnalyticsScope? = null,
        granularity: AnalyticsGranularity = AnalyticsGranularity.MONTHLY,
        requestedMetric: AnalyticsMetric = AnalyticsMetric.CONSUMPTION,
        asOfDate: LocalDate,
    ): AnalyticsSnapshot {
        val activeMeters = allMeters
            .filter { it.meter.isActive }
            .sortedWith(
                compareBy(
                    { it.meter.meterType.primaryMedium.ordinal },
                    { it.meter.name.lowercase() },
                    { it.meter.id },
                ),
            )

        if (activeMeters.isEmpty()) {
            return AnalyticsSnapshot(
                filterOptions = emptyList(),
                selectedScope = AnalyticsScope.AllTotalCosts,
                selectedMeterId = null,
                selectedSupplyPointName = null,
                selectedMedium = null,
                selectedMeterType = null,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = requestedMetric,
                isCostOnlyScope = false,
                primaryUnit = null,
                secondaryUnit = null,
                usesCurrencyPrimary = requestedMetric == AnalyticsMetric.COST,
                isDualTariffSplit = false,
                windowRange = null,
                buckets = emptyList(),
                kpis = null,
                pvBalance = null,
                events = emptyList(),
                hasPriorYearData = false,
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = AnalyticsEmptyState.NO_METERS,
                asOfDate = asOfDate,
            )
        }

        val utilityMeters = activeMeters.filter { !it.meter.meterType.isBalconySolar }

        val filterOptions = buildList {
            activeMeters.forEach { mwr ->
                add(
                    AnalyticsFilterOption(
                        scope = AnalyticsScope.SupplyPoint(mwr.meter.supplyPointId),
                        label = mwr.meter.name,
                        medium = mwr.meter.meterType.primaryMedium,
                        meterType = mwr.meter.meterType,
                        primaryMeterId = mwr.meter.id,
                    ),
                )
            }
            if (utilityMeters.size >= 2) {
                add(
                    AnalyticsFilterOption(
                        scope = AnalyticsScope.AllTotalCosts,
                        label = "Gesamt (€)",
                        medium = null,
                        meterType = null,
                        primaryMeterId = null,
                    ),
                )
            }
        }

        val activeSupplyPointIds = activeMeters.map { it.meter.supplyPointId }.toSet()
        val resolvedScope: AnalyticsScope = when (selectedScope) {
            is AnalyticsScope.SupplyPoint -> if (selectedScope.supplyPointId in activeSupplyPointIds) {
                selectedScope
            } else {
                AnalyticsScope.SupplyPoint(activeMeters.first().meter.supplyPointId)
            }
            AnalyticsScope.AllTotalCosts -> if (utilityMeters.size >= 2) {
                AnalyticsScope.AllTotalCosts
            } else {
                AnalyticsScope.SupplyPoint(activeMeters.first().meter.supplyPointId)
            }
            null -> AnalyticsScope.SupplyPoint(activeMeters.first().meter.supplyPointId)
        }

        val readingsByRegisterId = allReadings.groupBy { it.registerId }
        val metersBySupplyPoint = allMeters.groupBy { it.meter.supplyPointId }
        val contractsBySupplyPoint = allContracts.groupBy { it.contract.supplyPointId }

        return when (resolvedScope) {
            is AnalyticsScope.SupplyPoint -> buildForSupplyPoint(
                supplyPointId = resolvedScope.supplyPointId,
                activeMeter = activeMeters.first { it.meter.supplyPointId == resolvedScope.supplyPointId },
                filterOptions = filterOptions,
                supplyPointMeters = metersBySupplyPoint[resolvedScope.supplyPointId].orEmpty(),
                allMeters = allMeters,
                readingsByRegisterId = readingsByRegisterId,
                supplyPointContracts = contractsBySupplyPoint[resolvedScope.supplyPointId].orEmpty(),
                allContracts = allContracts,
                supplyPointReplacements = allReplacements.filter { it.supplyPointId == resolvedScope.supplyPointId },
                granularity = granularity,
                requestedMetric = requestedMetric,
                asOfDate = asOfDate,
            )

            AnalyticsScope.AllTotalCosts -> buildForAllTotalCosts(
                activeMeters = utilityMeters,
                filterOptions = filterOptions,
                metersBySupplyPoint = metersBySupplyPoint,
                readingsByRegisterId = readingsByRegisterId,
                contractsBySupplyPoint = contractsBySupplyPoint,
                allReplacements = allReplacements,
                granularity = granularity,
                requestedMetric = requestedMetric,
                asOfDate = asOfDate,
            )
        }
    }

    private fun buildForSupplyPoint(
        supplyPointId: Long,
        activeMeter: MeterWithRegisters,
        filterOptions: List<AnalyticsFilterOption>,
        supplyPointMeters: List<MeterWithRegisters>,
        allMeters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
        supplyPointContracts: List<ContractWithPeriods>,
        allContracts: List<ContractWithPeriods>,
        supplyPointReplacements: List<MeterReplacement>,
        granularity: AnalyticsGranularity,
        requestedMetric: AnalyticsMetric,
        asOfDate: LocalDate,
    ): AnalyticsSnapshot {
        val meterType = activeMeter.meter.meterType
        val timelinesByRole = buildTimelinesByRole(supplyPointMeters, readingsByRegisterId)

        val firstCovered = timelinesByRole.values.mapNotNull { it.firstCoveredDate }.minOrNull()
        val lastCovered = timelinesByRole.values.mapNotNull { it.lastCoveredDate }.maxOrNull()

        if (firstCovered == null || lastCovered == null) {
            return AnalyticsSnapshot(
                filterOptions = filterOptions,
                selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
                selectedMeterId = activeMeter.meter.id,
                selectedSupplyPointName = activeMeter.meter.name,
                selectedMedium = meterType.primaryMedium,
                selectedMeterType = meterType,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = requestedMetric,
                isCostOnlyScope = false,
                primaryUnit = if (requestedMetric == AnalyticsMetric.COST) null else meterType.defaultRegisterRoles.first().unit,
                secondaryUnit = null,
                usesCurrencyPrimary = requestedMetric == AnalyticsMetric.COST,
                isDualTariffSplit = meterType == MeterType.ELECTRICITY_DUAL_HT_NT && requestedMetric == AnalyticsMetric.CONSUMPTION,
                windowRange = null,
                buckets = emptyList(),
                kpis = null,
                pvBalance = null,
                events = emptyList(),
                hasPriorYearData = false,
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = AnalyticsEmptyState.INSUFFICIENT_READINGS,
                asOfDate = asOfDate,
            )
        }

        val bucketKeys = resolveBucketKeys(
            granularity = granularity,
            firstCoveredDate = firstCovered,
            lastCoveredDate = lastCovered,
            asOfDate = asOfDate,
        )
        val windowRange = DateRange(
            startInclusive = bucketRange(bucketKeys.first()).startInclusive,
            endInclusive = bucketRange(bucketKeys.last()).endInclusive,
        )
        val bonusMode = bonusModeFor(granularity)

        val currentResults = bucketKeys.map { key ->
            val range = bucketRange(key)
            key to TariffCostCalculator.calculatePeriodCost(
                range = range,
                meterType = meterType,
                timelinesByRole = timelinesByRole,
                contracts = supplyPointContracts,
                bonusAllocationMode = bonusMode,
            )
        }

        val priorResults = bucketKeys.map { key ->
            val priorKey = priorYearKey(key)
            val priorRange = bucketRange(priorKey)
            TariffCostCalculator.calculatePeriodCost(
                range = priorRange,
                meterType = meterType,
                timelinesByRole = timelinesByRole,
                contracts = supplyPointContracts,
                bonusAllocationMode = bonusMode,
            )
        }

        val hasAnyMeasuredDayInWindow = currentResults.any { (_, res) -> res.coveredConsumptionDays > 0L }
        val events = collectTimelineEvents(
            windowRange = windowRange,
            meters = supplyPointMeters,
            readingsByRegisterId = readingsByRegisterId,
            replacements = supplyPointReplacements,
            contracts = supplyPointContracts,
            supplyPointNameById = mapOf(supplyPointId to activeMeter.meter.name),
        )

        if (!hasAnyMeasuredDayInWindow) {
            return AnalyticsSnapshot(
                filterOptions = filterOptions,
                selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
                selectedMeterId = activeMeter.meter.id,
                selectedSupplyPointName = activeMeter.meter.name,
                selectedMedium = meterType.primaryMedium,
                selectedMeterType = meterType,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = requestedMetric,
                isCostOnlyScope = false,
                primaryUnit = if (requestedMetric == AnalyticsMetric.COST) null else meterType.defaultRegisterRoles.first().unit,
                secondaryUnit = null,
                usesCurrencyPrimary = requestedMetric == AnalyticsMetric.COST,
                isDualTariffSplit = meterType == MeterType.ELECTRICITY_DUAL_HT_NT && requestedMetric == AnalyticsMetric.CONSUMPTION,
                windowRange = windowRange,
                buckets = emptyList(),
                kpis = null,
                pvBalance = null,
                events = events,
                hasPriorYearData = false,
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = AnalyticsEmptyState.INSUFFICIENT_READINGS,
                asOfDate = asOfDate,
            )
        }

        val isBalconySolar = meterType.isBalconySolar
        val solarTimeline = if (isBalconySolar) timelinesByRole[RegisterRole.SOLAR_GENERATION] else null
        val solarRateContext = if (isBalconySolar) {
            BalconySolarSavingsCalculator.resolveRateContext(
                balconySolarContracts = supplyPointContracts,
                allMeters = allMeters,
                allContracts = allContracts,
                asOfDate = asOfDate,
            )
        } else {
            null
        }
        val solarSummary = if (isBalconySolar) {
            BalconySolarSavingsCalculator.buildSummary(
                timeline = solarTimeline,
                balconySolarContracts = supplyPointContracts,
                allMeters = allMeters,
                allContracts = allContracts,
                asOfDate = asOfDate,
            )
        } else {
            null
        }

        val projection = if (!isBalconySolar && supplyPointContracts.isNotEmpty()) {
            PrepaymentProjectionEngine.projectBillingCycle(
                meterType = meterType,
                timelinesByRole = timelinesByRole,
                contracts = supplyPointContracts,
                asOfDate = asOfDate,
            )
        } else {
            null
        }

        val pvBalance = if (
            meterType == MeterType.ELECTRICITY_BIDIRECTIONAL_PV ||
            meterType == MeterType.PV_FEED_IN_ONLY
        ) {
            buildPvBalanceSummary(
                meterType = meterType,
                currentResults = currentResults,
            )
        } else {
            null
        }

        val measuredCurrentResults = currentResults.map { it.second }.filter { it.coveredConsumptionDays > 0L }
        val minPriorYearDays = minPriorYearComparisonDays(granularity)

        if (isBalconySolar && requestedMetric == AnalyticsMetric.COST && solarRateContext != null) {
            val priorCoveredDaysByIndex = mutableListOf<Long>()
            val buckets = bucketKeys.mapIndexed { idx, key ->
                val range = bucketRange(key)
                val curr = BalconySolarSavingsCalculator.calculatePeriodSavings(
                    range = range,
                    timeline = solarTimeline,
                    rateContext = solarRateContext,
                )
                val prior = BalconySolarSavingsCalculator.calculatePeriodSavings(
                    range = bucketRange(priorYearKey(key)),
                    timeline = solarTimeline,
                    rateContext = solarRateContext,
                )
                val hasMeasured = curr.coveredDays > 0L
                val primaryVal = if (hasMeasured && curr.hasSavings) curr.savingsEur else null
                val dailyAvg = if (primaryVal != null && curr.coveredDays > 0L) {
                    primaryVal
                        .divide(
                            BigDecimal.valueOf(curr.coveredDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                        .roundCurrency()
                } else {
                    null
                }
                val priorQualified = prior.coveredDays >= minPriorYearDays && prior.hasSavings
                val priorVal = if (priorQualified) prior.savingsEur else null
                priorCoveredDaysByIndex.add(if (priorQualified) prior.coveredDays else 0L)
                AnalyticsBucketPoint(
                    index = idx,
                    key = key,
                    dateRange = range,
                    primaryValue = primaryVal,
                    secondaryValue = null,
                    priorYearValue = priorVal,
                    dailyAverage = dailyAvg,
                    htValue = null,
                    ntValue = null,
                    coveredDays = curr.coveredDays,
                    totalPeriodDays = range.dayCount,
                    costBreakdown = null,
                    costStatus = if (curr.hasSavings) CostCalculationStatus.COMPLETE else CostCalculationStatus.NO_TARIFF_DATA,
                )
            }

            val measuredSavingsBuckets = buckets.filter { it.hasMeasuredData }
            val emptyState = if (measuredSavingsBuckets.isEmpty()) {
                AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS
            } else {
                null
            }

            val kpis = if (emptyState == null) {
                computeKpiSummary(
                    buckets = buckets,
                    priorCoveredDaysByIndex = priorCoveredDaysByIndex,
                    granularity = granularity,
                    isCurrency = true,
                    projectedAnnualValue = solarSummary?.projectedAnnualSavingsEur,
                    projectedAnnualSecondaryValue = null,
                    prepaymentStatus = null,
                    projectedBalanceEur = null,
                )
            } else {
                null
            }

            return AnalyticsSnapshot(
                filterOptions = filterOptions,
                selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
                selectedMeterId = activeMeter.meter.id,
                selectedSupplyPointName = activeMeter.meter.name,
                selectedMedium = meterType.primaryMedium,
                selectedMeterType = meterType,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = AnalyticsMetric.COST,
                isCostOnlyScope = false,
                primaryUnit = null,
                secondaryUnit = null,
                usesCurrencyPrimary = true,
                isDualTariffSplit = false,
                windowRange = windowRange,
                buckets = buckets,
                kpis = kpis,
                pvBalance = null,
                events = events,
                hasPriorYearData = buckets.any { it.priorYearValue != null },
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = emptyState,
                asOfDate = asOfDate,
                savingsRateSource = solarRateContext.source,
                effectiveSavingsRateCtPerKwh = solarRateContext.effectiveRateAtAsOfDateCtPerKwh,
            )
        }

        if (requestedMetric == AnalyticsMetric.COST) {
            val priorCoveredDaysByIndex = mutableListOf<Long>()
            val buckets = currentResults.mapIndexed { idx, (key, res) ->
                val priorRes = priorResults[idx]
                val hasMeasured = res.coveredConsumptionDays > 0L
                val primaryVal = if (hasMeasured && res.hasCosts) res.netCostEur else null
                val dailyAvg = if (primaryVal != null && res.coveredConsumptionDays > 0L) {
                    primaryVal
                        .divide(
                            BigDecimal.valueOf(res.coveredConsumptionDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                        .roundCurrency()
                } else {
                    null
                }
                val priorQualified = priorRes.coveredConsumptionDays >= minPriorYearDays && priorRes.hasCosts
                val priorVal = if (priorQualified) priorRes.netCostEur else null
                priorCoveredDaysByIndex.add(if (priorQualified) priorRes.coveredConsumptionDays else 0L)
                AnalyticsBucketPoint(
                    index = idx,
                    key = key,
                    dateRange = res.range,
                    primaryValue = primaryVal,
                    secondaryValue = null,
                    priorYearValue = priorVal,
                    dailyAverage = dailyAvg,
                    htValue = null,
                    ntValue = null,
                    coveredDays = res.coveredConsumptionDays,
                    totalPeriodDays = res.range.dayCount,
                    costBreakdown = res.toCostBreakdown(),
                    costStatus = res.status,
                )
            }

            val measuredCostBuckets = buckets.filter { it.hasMeasuredData }
            val emptyState = if (measuredCostBuckets.isEmpty()) {
                classifyCostEmptyState(
                    hasContracts = supplyPointContracts.isNotEmpty(),
                    statuses = measuredCurrentResults.map { it.status },
                )
            } else {
                null
            }

            val kpis = if (emptyState == null) {
                computeKpiSummary(
                    buckets = buckets,
                    priorCoveredDaysByIndex = priorCoveredDaysByIndex,
                    granularity = granularity,
                    isCurrency = true,
                    projectedAnnualValue = projection?.projectedNetCostEur,
                    projectedAnnualSecondaryValue = null,
                    prepaymentStatus = projection?.status,
                    projectedBalanceEur = projection?.projectedBalanceEur,
                )
            } else {
                null
            }

            return AnalyticsSnapshot(
                filterOptions = filterOptions,
                selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
                selectedMeterId = activeMeter.meter.id,
                selectedSupplyPointName = activeMeter.meter.name,
                selectedMedium = meterType.primaryMedium,
                selectedMeterType = meterType,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = AnalyticsMetric.COST,
                isCostOnlyScope = false,
                primaryUnit = null,
                secondaryUnit = null,
                usesCurrencyPrimary = true,
                isDualTariffSplit = false,
                windowRange = windowRange,
                buckets = buckets,
                kpis = kpis,
                pvBalance = pvBalance,
                events = events,
                hasPriorYearData = buckets.any { it.priorYearValue != null },
                includedSupplyPointsInTotalCosts = if (emptyState == null) 1 else 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = emptyState,
                asOfDate = asOfDate,
            )
        }

        // CONSUMPTION mode
        val useGasKwhAsPrimary = meterType == MeterType.GAS &&
            measuredCurrentResults.isNotEmpty() &&
            measuredCurrentResults.all { it.gasThermalKwh != null }

        val primaryUnit: MeasurementUnit = when {
            useGasKwhAsPrimary -> MeasurementUnit.KWH
            else -> meterType.defaultRegisterRoles.first().unit
        }
        val secondaryUnit: MeasurementUnit? = when {
            meterType == MeterType.GAS && useGasKwhAsPrimary -> MeasurementUnit.CUBIC_METER
            meterType == MeterType.GAS && measuredCurrentResults.any { it.gasThermalKwh != null } -> MeasurementUnit.KWH
            else -> null
        }

        val isDualTariff = meterType == MeterType.ELECTRICITY_DUAL_HT_NT

        val priorCoveredDaysByIndex = mutableListOf<Long>()
        val buckets = currentResults.mapIndexed { idx, (key, res) ->
            val priorRes = priorResults[idx]
            val hasMeasured = res.coveredConsumptionDays > 0L

            val primaryVal: BigDecimal? = if (!hasMeasured) {
                null
            } else if (useGasKwhAsPrimary) {
                res.gasThermalKwh
            } else {
                res.totalRawConsumption
            }

            val secondaryVal: BigDecimal? = if (!hasMeasured) {
                null
            } else when {
                meterType == MeterType.GAS && useGasKwhAsPrimary -> res.totalRawConsumption
                meterType == MeterType.GAS -> res.gasThermalKwh
                else -> null
            }

            val dailyAvg: BigDecimal? = if (primaryVal != null && res.coveredConsumptionDays > 0L) {
                if (useGasKwhAsPrimary) {
                    primaryVal
                        .divide(
                            BigDecimal.valueOf(res.coveredConsumptionDays),
                            DomainMathConfig.INTERMEDIATE_SCALE,
                            DomainMathConfig.ROUNDING_MODE,
                        )
                        .roundReading()
                } else {
                    res.dailyAverageRaw
                }
            } else {
                null
            }

            val priorVal: BigDecimal? = if (priorRes.coveredConsumptionDays < minPriorYearDays) {
                null
            } else if (useGasKwhAsPrimary) {
                priorRes.gasThermalKwh
            } else {
                priorRes.totalRawConsumption
            }
            priorCoveredDaysByIndex.add(if (priorVal != null) priorRes.coveredConsumptionDays else 0L)

            val htVal = if (isDualTariff && hasMeasured) {
                (res.rawConsumptionByRole[RegisterRole.HIGH_TARIFF_HT] ?: BigDecimal.ZERO).roundReading()
            } else {
                null
            }
            val ntVal = if (isDualTariff && hasMeasured) {
                (res.rawConsumptionByRole[RegisterRole.LOW_TARIFF_NT] ?: BigDecimal.ZERO).roundReading()
            } else {
                null
            }

            AnalyticsBucketPoint(
                index = idx,
                key = key,
                dateRange = res.range,
                primaryValue = primaryVal,
                secondaryValue = secondaryVal,
                priorYearValue = priorVal,
                dailyAverage = dailyAvg,
                htValue = htVal,
                ntValue = ntVal,
                coveredDays = res.coveredConsumptionDays,
                totalPeriodDays = res.range.dayCount,
                costBreakdown = res.toCostBreakdown(),
                costStatus = res.status,
            )
        }

        val (projectedPrimary, projectedSecondary) = if (isBalconySolar) {
            solarSummary?.projectedAnnualGenerationKwh to null
        } else {
            extractProjectedConsumption(
                meterType = meterType,
                projection = projection,
                useGasKwhAsPrimary = useGasKwhAsPrimary,
            )
        }

        val kpis = computeKpiSummary(
            buckets = buckets,
            priorCoveredDaysByIndex = priorCoveredDaysByIndex,
            granularity = granularity,
            isCurrency = false,
            projectedAnnualValue = projectedPrimary,
            projectedAnnualSecondaryValue = projectedSecondary,
            prepaymentStatus = projection?.status,
            projectedBalanceEur = projection?.projectedBalanceEur,
        )

        return AnalyticsSnapshot(
            filterOptions = filterOptions,
            selectedScope = AnalyticsScope.SupplyPoint(supplyPointId),
            selectedMeterId = activeMeter.meter.id,
            selectedSupplyPointName = activeMeter.meter.name,
            selectedMedium = meterType.primaryMedium,
            selectedMeterType = meterType,
            granularity = granularity,
            requestedMetric = requestedMetric,
            effectiveMetric = AnalyticsMetric.CONSUMPTION,
            isCostOnlyScope = false,
            primaryUnit = primaryUnit,
            secondaryUnit = secondaryUnit,
            usesCurrencyPrimary = false,
            isDualTariffSplit = isDualTariff,
            windowRange = windowRange,
            buckets = buckets,
            kpis = kpis,
            pvBalance = pvBalance,
            events = events,
            hasPriorYearData = buckets.any { it.priorYearValue != null },
            includedSupplyPointsInTotalCosts = 0,
            missingContractSupplyPointNames = emptyList(),
            emptyState = null,
            asOfDate = asOfDate,
            savingsRateSource = solarRateContext?.source,
            effectiveSavingsRateCtPerKwh = solarRateContext?.effectiveRateAtAsOfDateCtPerKwh,
        )
    }

    private fun buildForAllTotalCosts(
        activeMeters: List<MeterWithRegisters>,
        filterOptions: List<AnalyticsFilterOption>,
        metersBySupplyPoint: Map<Long, List<MeterWithRegisters>>,
        readingsByRegisterId: Map<Long, List<Reading>>,
        contractsBySupplyPoint: Map<Long, List<ContractWithPeriods>>,
        allReplacements: List<MeterReplacement>,
        granularity: AnalyticsGranularity,
        requestedMetric: AnalyticsMetric,
        asOfDate: LocalDate,
    ): AnalyticsSnapshot {
        val timelinesBySupplyPoint = activeMeters.associate { active ->
            val spId = active.meter.supplyPointId
            spId to buildTimelinesByRole(metersBySupplyPoint[spId].orEmpty(), readingsByRegisterId)
        }

        val firstCovered = timelinesBySupplyPoint.values
            .flatMap { it.values }
            .mapNotNull { it.firstCoveredDate }
            .minOrNull()
        val lastCovered = timelinesBySupplyPoint.values
            .flatMap { it.values }
            .mapNotNull { it.lastCoveredDate }
            .maxOrNull()

        if (firstCovered == null || lastCovered == null) {
            return AnalyticsSnapshot(
                filterOptions = filterOptions,
                selectedScope = AnalyticsScope.AllTotalCosts,
                selectedMeterId = activeMeters.firstOrNull()?.meter?.id,
                selectedSupplyPointName = "Alle Zählpunkte",
                selectedMedium = null,
                selectedMeterType = null,
                granularity = granularity,
                requestedMetric = requestedMetric,
                effectiveMetric = AnalyticsMetric.COST,
                isCostOnlyScope = true,
                primaryUnit = null,
                secondaryUnit = null,
                usesCurrencyPrimary = true,
                isDualTariffSplit = false,
                windowRange = null,
                buckets = emptyList(),
                kpis = null,
                pvBalance = null,
                events = emptyList(),
                hasPriorYearData = false,
                includedSupplyPointsInTotalCosts = 0,
                missingContractSupplyPointNames = emptyList(),
                emptyState = AnalyticsEmptyState.INSUFFICIENT_READINGS,
                asOfDate = asOfDate,
            )
        }

        val bucketKeys = resolveBucketKeys(
            granularity = granularity,
            firstCoveredDate = firstCovered,
            lastCoveredDate = lastCovered,
            asOfDate = asOfDate,
        )
        val windowRange = DateRange(
            startInclusive = bucketRange(bucketKeys.first()).startInclusive,
            endInclusive = bucketRange(bucketKeys.last()).endInclusive,
        )
        val bonusMode = bonusModeFor(granularity)

        val currentResultsBySp = activeMeters.associate { active ->
            val spId = active.meter.supplyPointId
            val timelines = timelinesBySupplyPoint.getValue(spId)
            val contracts = contractsBySupplyPoint[spId].orEmpty()
            spId to bucketKeys.map { key ->
                TariffCostCalculator.calculatePeriodCost(
                    range = bucketRange(key),
                    meterType = active.meter.meterType,
                    timelinesByRole = timelines,
                    contracts = contracts,
                    bonusAllocationMode = bonusMode,
                )
            }
        }

        val priorResultsBySp = activeMeters.associate { active ->
            val spId = active.meter.supplyPointId
            val timelines = timelinesBySupplyPoint.getValue(spId)
            val contracts = contractsBySupplyPoint[spId].orEmpty()
            spId to bucketKeys.map { key ->
                TariffCostCalculator.calculatePeriodCost(
                    range = bucketRange(priorYearKey(key)),
                    meterType = active.meter.meterType,
                    timelinesByRole = timelines,
                    contracts = contracts,
                    bonusAllocationMode = bonusMode,
                )
            }
        }

        val includedSupplyPoints = mutableSetOf<Long>()
        val missingContractNames = mutableListOf<String>()
        val allObservedStatuses = mutableListOf<CostCalculationStatus>()
        var hasAnyContracts = false

        for (active in activeMeters) {
            val spId = active.meter.supplyPointId
            val spContracts = contractsBySupplyPoint[spId].orEmpty()
            if (spContracts.isNotEmpty()) hasAnyContracts = true
            val spResults = currentResultsBySp.getValue(spId)
            val measured = spResults.filter { it.coveredConsumptionDays > 0L }
            allObservedStatuses.addAll(measured.map { it.status })
            if (measured.any { it.hasCosts }) {
                includedSupplyPoints.add(spId)
            } else if (measured.isNotEmpty()) {
                missingContractNames.add(active.meter.name)
            }
        }

        val minPriorYearDays = minPriorYearComparisonDays(granularity)
        val priorCoveredDaysByIndex = mutableListOf<Long>()
        val buckets = bucketKeys.mapIndexed { idx, key ->
            val range = bucketRange(key)
            var energySum = BigDecimal.ZERO
            var baseSum = BigDecimal.ZERO
            var bonusSum = BigDecimal.ZERO
            var feedInSum = BigDecimal.ZERO
            var grossSum = BigDecimal.ZERO
            var netSum = BigDecimal.ZERO
            var hasBucketCost = false
            var maxCoveredDays = 0L

            var priorNetSum = BigDecimal.ZERO
            var hasPriorCost = false
            var priorMaxCoveredDays = 0L

            for (active in activeMeters) {
                val spId = active.meter.supplyPointId
                val curr = currentResultsBySp.getValue(spId)[idx]
                if (curr.coveredConsumptionDays > 0L && curr.hasCosts) {
                    hasBucketCost = true
                    maxCoveredDays = maxOf(maxCoveredDays, curr.coveredConsumptionDays)
                    energySum = energySum.add(curr.energyCostEur ?: BigDecimal.ZERO)
                    baseSum = baseSum.add(curr.baseCostEur ?: BigDecimal.ZERO)
                    bonusSum = bonusSum.add(curr.bonusCreditEur ?: BigDecimal.ZERO)
                    feedInSum = feedInSum.add(curr.feedInCreditEur ?: BigDecimal.ZERO)
                    grossSum = grossSum.add(curr.grossCostEur ?: BigDecimal.ZERO)
                    netSum = netSum.add(curr.netCostEur ?: BigDecimal.ZERO)
                }

                val prior = priorResultsBySp.getValue(spId)[idx]
                if (prior.coveredConsumptionDays > 0L && prior.hasCosts) {
                    hasPriorCost = true
                    priorMaxCoveredDays = maxOf(priorMaxCoveredDays, prior.coveredConsumptionDays)
                    priorNetSum = priorNetSum.add(prior.netCostEur ?: BigDecimal.ZERO)
                }
            }

            val primaryVal = if (hasBucketCost) netSum.roundCurrency() else null
            val dailyAvg = if (primaryVal != null && maxCoveredDays > 0L) {
                primaryVal
                    .divide(
                        BigDecimal.valueOf(maxCoveredDays),
                        DomainMathConfig.INTERMEDIATE_SCALE,
                        DomainMathConfig.ROUNDING_MODE,
                    )
                    .roundCurrency()
            } else {
                null
            }

            val priorQualified = hasPriorCost && priorMaxCoveredDays >= minPriorYearDays
            priorCoveredDaysByIndex.add(if (priorQualified) priorMaxCoveredDays else 0L)

            AnalyticsBucketPoint(
                index = idx,
                key = key,
                dateRange = range,
                primaryValue = primaryVal,
                secondaryValue = null,
                priorYearValue = if (priorQualified) priorNetSum.roundCurrency() else null,
                dailyAverage = dailyAvg,
                coveredDays = maxCoveredDays,
                totalPeriodDays = range.dayCount,
                costBreakdown = if (hasBucketCost) {
                    BucketCostBreakdown(
                        energyCostEur = energySum.roundCurrency(),
                        baseCostEur = baseSum.roundCurrency(),
                        bonusCreditEur = bonusSum.roundCurrency(),
                        feedInCreditEur = feedInSum.roundCurrency(),
                        grossCostEur = grossSum.roundCurrency(),
                        netCostEur = netSum.roundCurrency(),
                    )
                } else {
                    null
                },
                costStatus = if (hasBucketCost) CostCalculationStatus.COMPLETE else CostCalculationStatus.NO_TARIFF_DATA,
            )
        }

        val allMetersInActiveSupplyPoints = activeMeters.flatMap { metersBySupplyPoint[it.meter.supplyPointId].orEmpty() }
        val supplyPointNameById = activeMeters.associate { it.meter.supplyPointId to it.meter.name }
        val allContractsInScope = activeMeters.flatMap { contractsBySupplyPoint[it.meter.supplyPointId].orEmpty() }
        val events = collectTimelineEvents(
            windowRange = windowRange,
            meters = allMetersInActiveSupplyPoints,
            readingsByRegisterId = readingsByRegisterId,
            replacements = allReplacements.filter { it.supplyPointId in supplyPointNameById.keys },
            contracts = allContractsInScope,
            supplyPointNameById = supplyPointNameById,
        )

        val hasAnyMeasuredBucket = buckets.any { it.hasMeasuredData }
        val emptyState = when {
            allObservedStatuses.isEmpty() -> AnalyticsEmptyState.INSUFFICIENT_READINGS
            !hasAnyMeasuredBucket -> classifyCostEmptyState(
                hasContracts = hasAnyContracts,
                statuses = allObservedStatuses,
            )
            else -> null
        }

        val projections = activeMeters.mapNotNull { active ->
            val spId = active.meter.supplyPointId
            val spContracts = contractsBySupplyPoint[spId].orEmpty()
            if (spContracts.isEmpty()) {
                null
            } else {
                PrepaymentProjectionEngine.projectBillingCycle(
                    meterType = active.meter.meterType,
                    timelinesByRole = timelinesBySupplyPoint.getValue(spId),
                    contracts = spContracts,
                    asOfDate = asOfDate,
                )
            }
        }
        val validProjectedCosts = projections.mapNotNull { it.projectedNetCostEur }
        val totalProjectedAnnualNet = if (validProjectedCosts.isNotEmpty()) {
            validProjectedCosts.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }.roundCurrency()
        } else {
            null
        }
        val validProjectedBalances = projections.mapNotNull { it.projectedBalanceEur }
        val totalProjectedBalance = if (validProjectedBalances.isNotEmpty()) {
            validProjectedBalances.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }.roundCurrency()
        } else {
            null
        }

        val kpis = if (emptyState == null) {
            computeKpiSummary(
                buckets = buckets,
                priorCoveredDaysByIndex = priorCoveredDaysByIndex,
                granularity = granularity,
                isCurrency = true,
                projectedAnnualValue = totalProjectedAnnualNet,
                projectedAnnualSecondaryValue = null,
                prepaymentStatus = null,
                projectedBalanceEur = totalProjectedBalance,
            )
        } else {
            null
        }

        return AnalyticsSnapshot(
            filterOptions = filterOptions,
            selectedScope = AnalyticsScope.AllTotalCosts,
            selectedMeterId = activeMeters.firstOrNull()?.meter?.id,
            selectedSupplyPointName = "Alle Zählpunkte",
            selectedMedium = null,
            selectedMeterType = null,
            granularity = granularity,
            requestedMetric = requestedMetric,
            effectiveMetric = AnalyticsMetric.COST,
            isCostOnlyScope = true,
            primaryUnit = null,
            secondaryUnit = null,
            usesCurrencyPrimary = true,
            isDualTariffSplit = false,
            windowRange = windowRange,
            buckets = buckets,
            kpis = kpis,
            pvBalance = null,
            events = events,
            hasPriorYearData = buckets.any { it.priorYearValue != null },
            includedSupplyPointsInTotalCosts = includedSupplyPoints.size,
            missingContractSupplyPointNames = missingContractNames,
            emptyState = emptyState,
            asOfDate = asOfDate,
        )
    }

    private fun computeKpiSummary(
        buckets: List<AnalyticsBucketPoint>,
        priorCoveredDaysByIndex: List<Long>,
        granularity: AnalyticsGranularity,
        isCurrency: Boolean,
        projectedAnnualValue: BigDecimal?,
        projectedAnnualSecondaryValue: BigDecimal?,
        prepaymentStatus: PrepaymentTrafficLight?,
        projectedBalanceEur: BigDecimal?,
    ): AnalyticsKpiSummary {
        // Strictly restrict totals to buckets with actual measured data (coveredDays > 0 && primaryValue != null).
        val measured = buckets.filter { it.hasMeasuredData }
        val totalExact = measured.fold(BigDecimal.ZERO) { acc, b -> acc.add(b.primaryValue!!) }
        val totalRounded = if (isCurrency) totalExact.roundCurrency() else totalExact.roundReading()

        val secondaryValues = measured.mapNotNull { it.secondaryValue }
        val secondaryTotal = if (secondaryValues.isNotEmpty()) {
            secondaryValues.fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }.roundReading()
        } else {
            null
        }

        // Exclude incomplete partial periods (< ~80% coverage: <24d monthly, <72d quarterly,
        // <290d yearly — e.g. a partial onboarding year or mid-month December) from Ø/Periode,
        // Min, and Max whenever at least one sufficiently complete bucket exists.
        // Fall back to all measured buckets only when no bucket reaches the threshold.
        val minStatDays = minStatisticalBucketDays(granularity)
        val qualifiedStatsBuckets = measured.filter { it.coveredDays >= minStatDays }
        val statsBuckets = qualifiedStatsBuckets.ifEmpty { measured }
        val statsTotalExact = statsBuckets.fold(BigDecimal.ZERO) { acc, b -> acc.add(b.primaryValue!!) }

        val avgPerBucket = if (statsBuckets.isNotEmpty()) {
            val rawAvg = statsTotalExact.divide(
                BigDecimal.valueOf(statsBuckets.size.toLong()),
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
            if (isCurrency) rawAvg.roundCurrency() else rawAvg.roundReading()
        } else {
            null
        }

        val totalCoveredDays = measured.sumOf { it.coveredDays }
        val dailyAverage = if (totalCoveredDays > 0L) {
            val rawDaily = totalExact.divide(
                BigDecimal.valueOf(totalCoveredDays),
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
            if (isCurrency) rawDaily.roundCurrency() else rawDaily.roundReading()
        } else {
            null
        }

        val minBucket = statsBuckets.minByOrNull { it.primaryValue!! }
        val maxBucket = statsBuckets.maxByOrNull { it.primaryValue!! }

        val htValues = measured.mapNotNull { it.htValue }
        val ntValues = measured.mapNotNull { it.ntValue }
        val htTotal = if (htValues.isNotEmpty()) htValues.fold(BigDecimal.ZERO) { a, v -> a.add(v) }.roundReading() else null
        val ntTotal = if (ntValues.isNotEmpty()) ntValues.fold(BigDecimal.ZERO) { a, v -> a.add(v) }.roundReading() else null

        // Fair year-over-year comparison:
        // Require reliable minimum day coverage on both sides of each (current, prior) pair, and
        // normalize each prior bucket to current.coveredDays so partial current periods or leap-year
        // day differences compare like-for-like without seasonal distortion.
        val minYoYDays = minPriorYearComparisonDays(granularity)
        val comparable = measured.filter { bucket ->
            val priorDays = priorCoveredDaysByIndex.getOrElse(bucket.index) { 0L }
            bucket.priorYearValue != null &&
                bucket.coveredDays >= minYoYDays &&
                priorDays >= minYoYDays
        }
        val currentComparableExact = comparable.fold(BigDecimal.ZERO) { acc, b -> acc.add(b.primaryValue!!) }
        val priorComparableNormalizedExact = comparable.fold(BigDecimal.ZERO) { acc, b ->
            val priorVal = b.priorYearValue!!
            val priorDays = priorCoveredDaysByIndex[b.index]
            val normalizedPrior = if (b.coveredDays == priorDays) {
                priorVal
            } else {
                priorVal
                    .multiply(BigDecimal.valueOf(b.coveredDays))
                    .divide(
                        BigDecimal.valueOf(priorDays),
                        DomainMathConfig.INTERMEDIATE_SCALE,
                        DomainMathConfig.ROUNDING_MODE,
                    )
            }
            acc.add(normalizedPrior)
        }
        val priorDeltaPercent = if (comparable.isNotEmpty() && priorComparableNormalizedExact > BigDecimal.ZERO) {
            currentComparableExact
                .subtract(priorComparableNormalizedExact)
                .multiply(DomainMathConfig.HUNDRED)
                .divide(
                    priorComparableNormalizedExact,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                .setScale(1, DomainMathConfig.ROUNDING_MODE)
        } else {
            null
        }

        return AnalyticsKpiSummary(
            totalValue = totalRounded,
            secondaryTotalValue = secondaryTotal,
            averagePerBucket = avgPerBucket,
            measuredBucketCount = statsBuckets.size,
            dailyAverage = dailyAverage,
            totalCoveredDays = totalCoveredDays,
            minBucket = minBucket,
            maxBucket = maxBucket,
            htTotalValue = htTotal,
            ntTotalValue = ntTotal,
            priorYearComparableTotal = if (comparable.isNotEmpty()) {
                if (isCurrency) priorComparableNormalizedExact.roundCurrency() else priorComparableNormalizedExact.roundReading()
            } else {
                null
            },
            currentComparableTotal = if (comparable.isNotEmpty()) {
                if (isCurrency) currentComparableExact.roundCurrency() else currentComparableExact.roundReading()
            } else {
                null
            },
            priorYearDeltaPercent = priorDeltaPercent,
            priorYearComparableBuckets = comparable.size,
            projectedAnnualValue = projectedAnnualValue,
            projectedAnnualSecondaryValue = projectedAnnualSecondaryValue,
            prepaymentStatus = prepaymentStatus,
            projectedBalanceEur = projectedBalanceEur,
        )
    }

    private fun minPriorYearComparisonDays(granularity: AnalyticsGranularity): Long = when (granularity) {
        AnalyticsGranularity.MONTHLY -> MIN_YOY_DAYS_MONTHLY
        AnalyticsGranularity.QUARTERLY -> MIN_YOY_DAYS_QUARTERLY
        AnalyticsGranularity.YEARLY -> MIN_YOY_DAYS_YEARLY
    }

    private fun minStatisticalBucketDays(granularity: AnalyticsGranularity): Long = when (granularity) {
        AnalyticsGranularity.MONTHLY -> MIN_STAT_DAYS_MONTHLY
        AnalyticsGranularity.QUARTERLY -> MIN_STAT_DAYS_QUARTERLY
        AnalyticsGranularity.YEARLY -> MIN_STAT_DAYS_YEARLY
    }

    private fun buildPvBalanceSummary(
        meterType: MeterType,
        currentResults: List<Pair<AnalyticsBucketKey, PeriodCostResult>>,
    ): PvBalanceSummary {
        var totalImport = BigDecimal.ZERO
        var totalFeedIn = BigDecimal.ZERO
        var totalImportCost = BigDecimal.ZERO
        var totalBaseCost = BigDecimal.ZERO
        var totalFeedInCredit = BigDecimal.ZERO
        var totalNetCost = BigDecimal.ZERO
        var hasAnyCost = false

        val pvBuckets = currentResults.mapIndexed { idx, (key, res) ->
            val measured = res.coveredConsumptionDays > 0L
            val importKwh = if (measured) {
                (res.rawConsumptionByRole[RegisterRole.GRID_IMPORT] ?: BigDecimal.ZERO).roundReading()
            } else {
                BigDecimal.ZERO.roundReading()
            }
            val feedInKwh = if (measured) {
                (res.rawConsumptionByRole[RegisterRole.PV_FEED_IN] ?: BigDecimal.ZERO).roundReading()
            } else {
                BigDecimal.ZERO.roundReading()
            }
            val netGrid = importKwh.subtract(feedInKwh).roundReading()

            if (measured) {
                totalImport = totalImport.add(importKwh)
                totalFeedIn = totalFeedIn.add(feedInKwh)
                if (res.hasCosts) {
                    hasAnyCost = true
                    totalImportCost = totalImportCost.add(res.energyCostEur ?: BigDecimal.ZERO)
                    totalBaseCost = totalBaseCost.add(res.baseCostEur ?: BigDecimal.ZERO)
                    totalFeedInCredit = totalFeedInCredit.add(res.feedInCreditEur ?: BigDecimal.ZERO)
                    totalNetCost = totalNetCost.add(res.netCostEur ?: BigDecimal.ZERO)
                }
            }

            PvBalanceBucket(
                index = idx,
                key = key,
                dateRange = res.range,
                gridImportKwh = importKwh,
                pvFeedInKwh = feedInKwh,
                netGridKwh = netGrid,
                importCostEur = if (measured && res.hasCosts) res.energyCostEur else null,
                baseCostEur = if (measured && res.hasCosts) res.baseCostEur else null,
                feedInCreditEur = if (measured && res.hasCosts) res.feedInCreditEur else null,
                netCostEur = if (measured && res.hasCosts) res.netCostEur else null,
                coveredDays = res.coveredConsumptionDays,
            )
        }

        return PvBalanceSummary(
            isBidirectional = meterType == MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            buckets = pvBuckets,
            totalGridImportKwh = totalImport.roundReading(),
            totalPvFeedInKwh = totalFeedIn.roundReading(),
            netGridBalanceKwh = totalImport.subtract(totalFeedIn).roundReading(),
            totalImportCostEur = if (hasAnyCost) totalImportCost.roundCurrency() else null,
            totalBaseCostEur = if (hasAnyCost) totalBaseCost.roundCurrency() else null,
            totalFeedInCreditEur = if (hasAnyCost) totalFeedInCredit.roundCurrency() else null,
            totalNetCostEur = if (hasAnyCost) totalNetCost.roundCurrency() else null,
            hasCostData = hasAnyCost,
        )
    }

    private fun collectTimelineEvents(
        windowRange: DateRange,
        meters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
        replacements: List<MeterReplacement>,
        contracts: List<ContractWithPeriods>,
        supplyPointNameById: Map<Long, String>,
    ): List<AnalyticsTimelineEvent> {
        val events = mutableListOf<AnalyticsTimelineEvent>()
        val meterNameById = meters.associate { it.meter.id to it.meter.name }

        for (mwr in meters) {
            for (register in mwr.registers) {
                val registerLabel = register.obisCode ?: register.role.displayNameDe
                readingsByRegisterId[register.id].orEmpty().forEach { reading ->
                    val note = reading.note?.trim()
                    if (!note.isNullOrEmpty() && windowRange.contains(reading.readingDate)) {
                        events.add(
                            AnalyticsTimelineEvent.ReadingNote(
                                date = reading.readingDate,
                                meterName = mwr.meter.name,
                                registerLabel = registerLabel,
                                readingValue = reading.value.roundReading(),
                                unit = register.unit,
                                note = note,
                            ),
                        )
                    }
                }
            }
        }

        for (replacement in replacements) {
            val eventDate = when {
                windowRange.contains(replacement.installedOn) -> replacement.installedOn
                windowRange.contains(replacement.removedOn) -> replacement.removedOn
                else -> null
            } ?: continue
            events.add(
                AnalyticsTimelineEvent.MeterReplacementEvent(
                    date = eventDate,
                    oldMeterName = meterNameById[replacement.oldMeterId],
                    newMeterName = meterNameById[replacement.newMeterId],
                    note = replacement.note?.trim()?.takeIf { it.isNotEmpty() },
                ),
            )
        }

        for (cwp in contracts) {
            val spName = supplyPointNameById[cwp.contract.supplyPointId]
            for (period in cwp.tariffPeriods) {
                if (windowRange.contains(period.validFrom)) {
                    events.add(
                        AnalyticsTimelineEvent.TariffChangeEvent(
                            date = period.validFrom,
                            supplyPointName = spName,
                            providerName = cwp.contract.providerName,
                            tariffName = cwp.contract.tariffName,
                        ),
                    )
                }
            }
        }

        return events.sortedWith(
            compareBy<AnalyticsTimelineEvent>(
                { it.date },
                { event ->
                    when (event) {
                        is AnalyticsTimelineEvent.MeterReplacementEvent -> 0
                        is AnalyticsTimelineEvent.TariffChangeEvent -> 1
                        is AnalyticsTimelineEvent.ReadingNote -> 2
                    }
                },
                { event ->
                    when (event) {
                        is AnalyticsTimelineEvent.MeterReplacementEvent -> event.newMeterName.orEmpty()
                        is AnalyticsTimelineEvent.TariffChangeEvent -> event.providerName
                        is AnalyticsTimelineEvent.ReadingNote -> event.meterName
                    }
                },
            ),
        )
    }

    private fun resolveBucketKeys(
        granularity: AnalyticsGranularity,
        firstCoveredDate: LocalDate,
        lastCoveredDate: LocalDate,
        asOfDate: LocalDate,
    ): List<AnalyticsBucketKey> = when (granularity) {
        AnalyticsGranularity.MONTHLY -> {
            val todayMonth = YearMonth.from(asOfDate)
            val lastDataMonth = YearMonth.from(lastCoveredDate)
            val anchorMonth = if (lastDataMonth.isBefore(todayMonth.minusMonths((DEFAULT_MONTHLY_BUCKET_COUNT - 1).toLong()))) {
                lastDataMonth
            } else {
                todayMonth
            }
            val startMonth = anchorMonth.minusMonths((DEFAULT_MONTHLY_BUCKET_COUNT - 1).toLong())
            (0 until DEFAULT_MONTHLY_BUCKET_COUNT).map { offset ->
                AnalyticsBucketKey.Month(startMonth.plusMonths(offset.toLong()))
            }
        }

        AnalyticsGranularity.QUARTERLY -> {
            val todayQ = YearQuarter.from(asOfDate)
            val lastDataQ = YearQuarter.from(lastCoveredDate)
            val anchorQ = if (lastDataQ < subtractQuarters(todayQ, MAX_QUARTERLY_BUCKET_COUNT - 1)) {
                lastDataQ
            } else {
                todayQ
            }
            val minStartQ = subtractQuarters(anchorQ, MAX_QUARTERLY_BUCKET_COUNT - 1)
            val defaultStartQ = subtractQuarters(anchorQ, MIN_QUARTERLY_BUCKET_COUNT - 1)
            val firstDataQ = YearQuarter.from(firstCoveredDate)
            val startQ = when {
                firstDataQ < minStartQ -> minStartQ
                firstDataQ < defaultStartQ -> firstDataQ
                else -> defaultStartQ
            }
            buildList {
                var cursor = startQ
                while (cursor <= anchorQ) {
                    add(AnalyticsBucketKey.Quarter(cursor))
                    cursor = cursor.next()
                }
            }
        }

        AnalyticsGranularity.YEARLY -> {
            val lastYear = maxOf(firstCoveredDate.year, lastCoveredDate.year)
            val earliestAllowed = lastYear - (MAX_YEARLY_BUCKET_COUNT - 1)
            val startYear = maxOf(firstCoveredDate.year, earliestAllowed)
            (startYear..lastYear).map { AnalyticsBucketKey.Year(it) }
        }
    }

    private fun subtractQuarters(quarter: YearQuarter, count: Int): YearQuarter {
        val totalIndex = quarter.year * 4 + (quarter.quarter - 1) - count
        val year = Math.floorDiv(totalIndex, 4)
        val q = Math.floorMod(totalIndex, 4) + 1
        return YearQuarter(year, q)
    }

    private fun bucketRange(key: AnalyticsBucketKey): DateRange = when (key) {
        is AnalyticsBucketKey.Month -> DateRange.ofMonth(key.yearMonth)
        is AnalyticsBucketKey.Quarter -> DateRange.ofQuarter(key.yearQuarter)
        is AnalyticsBucketKey.Year -> DateRange.ofYear(key.year)
    }

    private fun priorYearKey(key: AnalyticsBucketKey): AnalyticsBucketKey = when (key) {
        is AnalyticsBucketKey.Month -> AnalyticsBucketKey.Month(key.yearMonth.minusYears(1))
        is AnalyticsBucketKey.Quarter -> AnalyticsBucketKey.Quarter(
            YearQuarter(key.yearQuarter.year - 1, key.yearQuarter.quarter),
        )
        is AnalyticsBucketKey.Year -> AnalyticsBucketKey.Year(key.year - 1)
    }

    private fun bonusModeFor(granularity: AnalyticsGranularity): BonusAllocationMode = when (granularity) {
        AnalyticsGranularity.MONTHLY,
        AnalyticsGranularity.QUARTERLY,
        -> BonusAllocationMode.NONE

        AnalyticsGranularity.YEARLY -> BonusAllocationMode.ONCE_PER_BILLING_YEAR
    }

    private fun classifyCostEmptyState(
        hasContracts: Boolean,
        statuses: List<CostCalculationStatus>,
    ): AnalyticsEmptyState {
        if (!hasContracts || statuses.all { it == CostCalculationStatus.NO_TARIFF_DATA }) {
            return AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS
        }
        return AnalyticsEmptyState.INCOMPLETE_TARIFF
    }

    private fun extractProjectedConsumption(
        meterType: MeterType,
        projection: PrepaymentProjectionResult?,
        useGasKwhAsPrimary: Boolean,
    ): Pair<BigDecimal?, BigDecimal?> {
        if (projection == null || projection.projectedConsumptionByRole.isEmpty()) {
            return null to null
        }
        val byRole = projection.projectedConsumptionByRole
        return when (meterType) {
            MeterType.ELECTRICITY_SINGLE,
            MeterType.ELECTRICITY_BIDIRECTIONAL_PV,
            -> {
                val sum = (byRole[RegisterRole.SINGLE_TARIFF] ?: BigDecimal.ZERO)
                    .add(byRole[RegisterRole.GRID_IMPORT] ?: BigDecimal.ZERO)
                    .roundReading()
                sum to null
            }

            MeterType.ELECTRICITY_DUAL_HT_NT -> {
                val sum = (byRole[RegisterRole.HIGH_TARIFF_HT] ?: BigDecimal.ZERO)
                    .add(byRole[RegisterRole.LOW_TARIFF_NT] ?: BigDecimal.ZERO)
                    .roundReading()
                sum to null
            }

            MeterType.PV_FEED_IN_ONLY -> {
                (byRole[RegisterRole.PV_FEED_IN] ?: BigDecimal.ZERO).roundReading() to null
            }

            MeterType.BALCONY_SOLAR -> {
                (byRole[RegisterRole.SOLAR_GENERATION] ?: BigDecimal.ZERO).roundReading() to null
            }

            MeterType.GAS -> {
                val m3 = (byRole[RegisterRole.GAS_VOLUME] ?: BigDecimal.ZERO).roundReading()
                val kwh = projection.projectedGasThermalKwh
                if (useGasKwhAsPrimary && kwh != null) {
                    kwh to m3
                } else {
                    m3 to kwh
                }
            }

            MeterType.HEAT_KWH -> {
                (byRole[RegisterRole.HEAT_ENERGY] ?: BigDecimal.ZERO).roundReading() to null
            }

            MeterType.WATER_COLD,
            MeterType.WATER_HOT,
            MeterType.WATER_GARDEN,
            -> {
                (byRole[RegisterRole.WATER_VOLUME] ?: BigDecimal.ZERO).roundReading() to null
            }
        }
    }

    private fun buildTimelinesByRole(
        supplyPointMeters: List<MeterWithRegisters>,
        readingsByRegisterId: Map<Long, List<Reading>>,
    ): Map<RegisterRole, ConsumptionTimeline> {
        val segmentsByRole = mutableMapOf<RegisterRole, MutableList<RegisterReadingSegment>>()
        for (mwr in supplyPointMeters) {
            for (register in mwr.registers) {
                val segment = RegisterReadingSegment(
                    registerId = register.id,
                    role = register.role,
                    unit = register.unit,
                    rolloverDigits = register.effectiveRolloverDigits(mwr.meter.rolloverDigits),
                    readings = readingsByRegisterId[register.id].orEmpty(),
                )
                segmentsByRole.getOrPut(register.role) { mutableListOf() }.add(segment)
            }
        }
        return segmentsByRole.mapValues { (role, segments) ->
            ConsumptionInterpolator.buildTimeline(segments, role.unit)
        }
    }

    private fun PeriodCostResult.toCostBreakdown(): BucketCostBreakdown? {
        if (!hasCosts) return null
        return BucketCostBreakdown(
            energyCostEur = energyCostEur ?: BigDecimal.ZERO.roundCurrency(),
            baseCostEur = baseCostEur ?: BigDecimal.ZERO.roundCurrency(),
            bonusCreditEur = bonusCreditEur ?: BigDecimal.ZERO.roundCurrency(),
            feedInCreditEur = feedInCreditEur ?: BigDecimal.ZERO.roundCurrency(),
            grossCostEur = grossCostEur ?: BigDecimal.ZERO.roundCurrency(),
            netCostEur = netCostEur ?: BigDecimal.ZERO.roundCurrency(),
            htCostEur = htCostEur,
            ntCostEur = ntCostEur,
            freshWaterCostEur = freshWaterCostEur,
            wastewaterCostEur = wastewaterCostEur,
        )
    }
}
