package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class PlausibilitySeverity {
    INFO,
    WARNING,
    ERROR,
}

sealed interface PlausibilityFinding {
    val severity: PlausibilitySeverity

    data class NegativeValue(
        val value: BigDecimal,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.ERROR
    }

    data class ExceedsRolloverCapacity(
        val value: BigDecimal,
        val rolloverDigits: Int,
        val capacityLimit: BigDecimal,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.ERROR
    }

    data object MissingRolloverDigits : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.ERROR
    }

    data class FutureDate(
        val candidateDate: LocalDate,
        val asOfDate: LocalDate,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class DuplicateDate(
        val date: LocalDate,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class BackwardsReading(
        val previousDate: LocalDate,
        val previousValue: BigDecimal,
        val candidateValue: BigDecimal,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class LikelyRolloverDetected(
        val previousValue: BigDecimal,
        val candidateValue: BigDecimal,
        val suggestedWrappedDelta: BigDecimal,
        val rolloverDigits: Int,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class RolloverFlagWithoutWrap(
        val previousValue: BigDecimal,
        val candidateValue: BigDecimal,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class ExceedsNextReading(
        val nextDate: LocalDate,
        val nextValue: BigDecimal,
        val candidateValue: BigDecimal,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class ImplausibleJump(
        val candidateDailyRate: BigDecimal,
        val baselineDailyRate: BigDecimal?,
        val ratioToBaseline: BigDecimal?,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.WARNING
    }

    data class ZeroConsumption(
        val daysSincePrevious: Long,
    ) : PlausibilityFinding {
        override val severity: PlausibilitySeverity = PlausibilitySeverity.INFO
    }
}

data class PlausibilityConfig(
    val spikeMultiplier: BigDecimal = BigDecimal("3.0"),
    val rolloverHighThresholdRatio: BigDecimal = BigDecimal("0.80"),
    val rolloverLowThresholdRatio: BigDecimal = BigDecimal("0.20"),
    val minDailySpikeFloorElectricityKwh: BigDecimal = BigDecimal("5.0"),
    val minDailySpikeFloorBalconySolarKwh: BigDecimal = BigDecimal("5.0"),
    val minDailySpikeFloorGasM3: BigDecimal = BigDecimal("2.0"),
    val minDailySpikeFloorHeatKwh: BigDecimal = BigDecimal("10.0"),
    val minDailySpikeFloorWaterM3: BigDecimal = BigDecimal("0.5"),
    val maxPlausibleDailyElectricityKwh: BigDecimal = BigDecimal("250.0"),
    val maxPlausibleDailyBalconySolarKwh: BigDecimal = BigDecimal("30.0"),
    val maxPlausibleDailyGasM3: BigDecimal = BigDecimal("100.0"),
    val maxPlausibleDailyHeatKwh: BigDecimal = BigDecimal("400.0"),
    val maxPlausibleDailyWaterM3: BigDecimal = BigDecimal("20.0"),
    /**
     * Absolute excess kWh above expected interval usage required before a relative electricity
     * spike triggers a warning (prevents false alarms from single EV charges while keeping hard
     * daily limits and real typos protected).
     */
    val minExcessIntervalElectricityKwh: BigDecimal = BigDecimal("100.0"),
    /**
     * Absolute excess kWh above expected interval generation required before a relative balcony
     * solar jump triggers a warning (prevents false alarms on sunny days after rainy weeks while
     * [maxPlausibleDailyBalconySolarKwh] still catches typos immediately).
     */
    val minExcessIntervalBalconySolarKwh: BigDecimal = BigDecimal("20.0"),
) {
    fun minDailySpikeFloorFor(role: RegisterRole): BigDecimal = when {
        role == RegisterRole.SOLAR_GENERATION -> minDailySpikeFloorBalconySolarKwh
        role.medium == UtilityMedium.ELECTRICITY || role.medium == UtilityMedium.PV_FEED_IN -> minDailySpikeFloorElectricityKwh
        role.medium == UtilityMedium.GAS -> minDailySpikeFloorGasM3
        role.medium == UtilityMedium.HEAT -> minDailySpikeFloorHeatKwh
        else -> minDailySpikeFloorWaterM3
    }

    fun maxPlausibleDailyRateFor(role: RegisterRole): BigDecimal = when {
        role == RegisterRole.SOLAR_GENERATION -> maxPlausibleDailyBalconySolarKwh
        role.medium == UtilityMedium.ELECTRICITY || role.medium == UtilityMedium.PV_FEED_IN -> maxPlausibleDailyElectricityKwh
        role.medium == UtilityMedium.GAS -> maxPlausibleDailyGasM3
        role.medium == UtilityMedium.HEAT -> maxPlausibleDailyHeatKwh
        else -> maxPlausibleDailyWaterM3
    }

    fun minExcessIntervalFor(role: RegisterRole): BigDecimal? = when {
        role == RegisterRole.SOLAR_GENERATION -> minExcessIntervalBalconySolarKwh
        role.medium == UtilityMedium.ELECTRICITY -> minExcessIntervalElectricityKwh
        else -> null
    }
}

data class PlausibilityReport(
    val findings: List<PlausibilityFinding>,
    val estimatedDelta: BigDecimal?,
    val estimatedDailyRate: BigDecimal?,
) {
    val hasErrors: Boolean
        get() = findings.any { it.severity == PlausibilitySeverity.ERROR }

    val hasWarnings: Boolean
        get() = findings.any { it.severity == PlausibilitySeverity.WARNING }

    val isClean: Boolean
        get() = !hasErrors && !hasWarnings
}

object ReadingPlausibilityChecker {

    fun check(
        candidateDate: LocalDate,
        candidateValue: BigDecimal,
        isRolloverMarked: Boolean,
        existingReadings: List<Reading>,
        registerRole: RegisterRole,
        rolloverDigits: Int?,
        asOfDate: LocalDate,
        editingReadingId: Long? = null,
        config: PlausibilityConfig = PlausibilityConfig(),
    ): PlausibilityReport {
        val findings = mutableListOf<PlausibilityFinding>()

        if (candidateValue < BigDecimal.ZERO) {
            findings.add(PlausibilityFinding.NegativeValue(candidateValue))
        }

        val rolloverCapacity = rolloverDigits?.let { BigDecimal.TEN.pow(it) }
        if (rolloverDigits != null && rolloverCapacity != null && candidateValue >= rolloverCapacity) {
            findings.add(
                PlausibilityFinding.ExceedsRolloverCapacity(
                    value = candidateValue,
                    rolloverDigits = rolloverDigits,
                    capacityLimit = rolloverCapacity,
                ),
            )
        }

        if (candidateDate.isAfter(asOfDate)) {
            findings.add(PlausibilityFinding.FutureDate(candidateDate = candidateDate, asOfDate = asOfDate))
        }

        val filtered = existingReadings
            .filter { editingReadingId == null || it.id != editingReadingId }
            .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))

        if (filtered.any { it.readingDate == candidateDate }) {
            findings.add(PlausibilityFinding.DuplicateDate(candidateDate))
        }

        val previous = filtered.lastOrNull { it.readingDate.isBefore(candidateDate) }
            ?: filtered.lastOrNull { it.readingDate == candidateDate }
        val next = filtered.firstOrNull { it.readingDate.isAfter(candidateDate) }

        var estimatedDelta: BigDecimal? = null
        var estimatedDailyRate: BigDecimal? = null

        if (previous != null && candidateValue >= BigDecimal.ZERO) {
            val days = ChronoUnit.DAYS.between(previous.readingDate, candidateDate)

            if (candidateValue < previous.value) {
                if (isRolloverMarked) {
                    if (rolloverDigits == null) {
                        findings.add(PlausibilityFinding.MissingRolloverDigits)
                    } else if (rolloverCapacity != null && candidateValue < rolloverCapacity && previous.value < rolloverCapacity) {
                        val wrappedDelta = rolloverCapacity.subtract(previous.value).add(candidateValue)
                        estimatedDelta = wrappedDelta.roundReading()
                        estimatedDailyRate = checkDailyRateJump(
                            delta = wrappedDelta,
                            days = days,
                            previousReadings = filtered.filter { !it.readingDate.isAfter(previous.readingDate) },
                            registerRole = registerRole,
                            rolloverDigits = rolloverDigits,
                            config = config,
                            findings = findings,
                        )
                    }
                } else {
                    val likelyRollover = isLikelyRollover(
                        previousValue = previous.value,
                        candidateValue = candidateValue,
                        rolloverDigits = rolloverDigits,
                        config = config,
                    )
                    if (likelyRollover != null && rolloverDigits != null) {
                        findings.add(
                            PlausibilityFinding.LikelyRolloverDetected(
                                previousValue = previous.value,
                                candidateValue = candidateValue,
                                suggestedWrappedDelta = likelyRollover.roundReading(),
                                rolloverDigits = rolloverDigits,
                            ),
                        )
                        estimatedDelta = likelyRollover.roundReading()
                    } else {
                        findings.add(
                            PlausibilityFinding.BackwardsReading(
                                previousDate = previous.readingDate,
                                previousValue = previous.value,
                                candidateValue = candidateValue,
                            ),
                        )
                    }
                }
            } else {
                if (isRolloverMarked) {
                    findings.add(
                        PlausibilityFinding.RolloverFlagWithoutWrap(
                            previousValue = previous.value,
                            candidateValue = candidateValue,
                        ),
                    )
                }
                val delta = candidateValue.subtract(previous.value)
                estimatedDelta = delta.roundReading()
                if (days > 0L) {
                    if (delta.compareTo(BigDecimal.ZERO) == 0) {
                        findings.add(PlausibilityFinding.ZeroConsumption(daysSincePrevious = days))
                        estimatedDailyRate = BigDecimal.ZERO.roundReading()
                    } else {
                        estimatedDailyRate = checkDailyRateJump(
                            delta = delta,
                            days = days,
                            previousReadings = filtered.filter { !it.readingDate.isAfter(previous.readingDate) },
                            registerRole = registerRole,
                            rolloverDigits = rolloverDigits,
                            config = config,
                            findings = findings,
                        )
                    }
                }
            }
        }

        if (next != null && !next.isRollover && candidateValue > next.value) {
            findings.add(
                PlausibilityFinding.ExceedsNextReading(
                    nextDate = next.readingDate,
                    nextValue = next.value,
                    candidateValue = candidateValue,
                ),
            )
        }

        return PlausibilityReport(
            findings = findings,
            estimatedDelta = estimatedDelta,
            estimatedDailyRate = estimatedDailyRate,
        )
    }

    private fun isLikelyRollover(
        previousValue: BigDecimal,
        candidateValue: BigDecimal,
        rolloverDigits: Int?,
        config: PlausibilityConfig,
    ): BigDecimal? {
        if (rolloverDigits == null) return null
        val capacity = BigDecimal.TEN.pow(rolloverDigits)
        if (previousValue >= capacity || candidateValue >= capacity) return null
        val highThreshold = capacity.multiply(config.rolloverHighThresholdRatio)
        val lowThreshold = capacity.multiply(config.rolloverLowThresholdRatio)
        return if (previousValue >= highThreshold && candidateValue <= lowThreshold) {
            capacity.subtract(previousValue).add(candidateValue)
        } else {
            null
        }
    }

    private fun checkDailyRateJump(
        delta: BigDecimal,
        days: Long,
        previousReadings: List<Reading>,
        registerRole: RegisterRole,
        rolloverDigits: Int?,
        config: PlausibilityConfig,
        findings: MutableList<PlausibilityFinding>,
    ): BigDecimal? {
        if (days <= 0L) return null
        val candidateDailyExact = delta.divide(
            BigDecimal.valueOf(days),
            DomainMathConfig.INTERMEDIATE_SCALE,
            DomainMathConfig.ROUNDING_MODE,
        )
        val candidateDaily = candidateDailyExact.roundReading()
        val baselineDailyExact = computeHistoricalBaselineDailyRate(
            readings = previousReadings,
            registerRole = registerRole,
            rolloverDigits = rolloverDigits,
        )

        val maxAbsolute = config.maxPlausibleDailyRateFor(registerRole)
        val minFloor = config.minDailySpikeFloorFor(registerRole)

        val exceedsAbsolute = candidateDailyExact > maxAbsolute
        val minExcess = config.minExcessIntervalFor(registerRole)
        val exceedsExcessBuffer = if (minExcess != null && baselineDailyExact != null) {
            val expectedInterval = baselineDailyExact.multiply(BigDecimal.valueOf(days))
            delta.subtract(expectedInterval) > minExcess
        } else {
            true
        }
        val exceedsRelative = baselineDailyExact != null &&
            baselineDailyExact > BigDecimal.ZERO &&
            candidateDailyExact > minFloor &&
            candidateDailyExact > baselineDailyExact.multiply(config.spikeMultiplier) &&
            exceedsExcessBuffer

        if (exceedsAbsolute || exceedsRelative) {
            val ratio = if (baselineDailyExact != null && baselineDailyExact > BigDecimal.ZERO) {
                candidateDailyExact.divide(
                    baselineDailyExact,
                    DomainMathConfig.CURRENCY_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
            } else {
                null
            }
            findings.add(
                PlausibilityFinding.ImplausibleJump(
                    candidateDailyRate = candidateDaily,
                    baselineDailyRate = baselineDailyExact?.roundReading(),
                    ratioToBaseline = ratio,
                ),
            )
        }

        return candidateDaily
    }

    private fun computeHistoricalBaselineDailyRate(
        readings: List<Reading>,
        registerRole: RegisterRole,
        rolloverDigits: Int?,
    ): BigDecimal? {
        if (readings.size < 2) return null
        val timeline = ConsumptionInterpolator.buildTimeline(
            RegisterReadingSegment(
                registerId = readings.first().registerId,
                role = registerRole,
                unit = registerRole.unit,
                rolloverDigits = rolloverDigits,
                readings = readings,
            ),
        )
        val first = timeline.firstCoveredDate ?: return null
        val last = timeline.lastCoveredDate ?: return null
        return ConsumptionInterpolator
            .consumptionForRange(timeline, DateRange(first, last))
            .exactDailyAverage
    }
}
