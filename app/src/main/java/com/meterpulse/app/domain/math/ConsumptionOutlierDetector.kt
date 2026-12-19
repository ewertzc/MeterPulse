package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.model.UtilityMedium
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class OutlierLevel {
    NONE,
    UNUSUALLY_HIGH,
    EXTREME_JUMP,
}

data class OutlierConfig(
    val minHistoricalIntervals: Int = 2,
    val unusuallyHighMultiplier: BigDecimal = BigDecimal("1.50"),
    val extremeJumpMultiplier: BigDecimal = BigDecimal("3.00"),
    val minDailyFloorElectricityKwh: BigDecimal = BigDecimal("2.0"),
    val minDailyFloorBalconySolarKwh: BigDecimal = BigDecimal("5.0"),
    val minDailyFloorGasM3: BigDecimal = BigDecimal("0.8"),
    val minDailyFloorHeatKwh: BigDecimal = BigDecimal("3.0"),
    val minDailyFloorWaterM3: BigDecimal = BigDecimal("0.15"),
    /**
     * Absolute excess kWh above expected interval consumption required before flagging an
     * electricity outlier, so single EV full charges (e.g. 60–80 kWh) over short intervals
     * do not trigger false alarms while real typos/jumps remain reliably caught.
     */
    val minExcessIntervalElectricityKwh: BigDecimal = BigDecimal("100.0"),
    /**
     * Absolute excess kWh above expected interval generation required before flagging a balcony
     * solar outlier, preventing false alarms when sunny days follow cloudy/rainy weeks.
     */
    val minExcessIntervalBalconySolarKwh: BigDecimal = BigDecimal("20.0"),
) {
    fun minDailyFloorFor(role: RegisterRole): BigDecimal = when {
        role == RegisterRole.SOLAR_GENERATION -> minDailyFloorBalconySolarKwh
        role.medium == UtilityMedium.ELECTRICITY || role.medium == UtilityMedium.PV_FEED_IN -> minDailyFloorElectricityKwh
        role.medium == UtilityMedium.GAS -> minDailyFloorGasM3
        role.medium == UtilityMedium.HEAT -> minDailyFloorHeatKwh
        else -> minDailyFloorWaterM3
    }

    fun minExcessIntervalFor(role: RegisterRole): BigDecimal? = when {
        role == RegisterRole.SOLAR_GENERATION -> minExcessIntervalBalconySolarKwh
        role.medium == UtilityMedium.ELECTRICITY -> minExcessIntervalElectricityKwh
        else -> null
    }
}

data class OutlierAssessment(
    val level: OutlierLevel,
    val registerRole: RegisterRole,
    val unit: MeasurementUnit,
    val candidateDailyRate: BigDecimal,
    val baselineMedianDailyRate: BigDecimal,
    val percentAboveBaseline: Int,
    val ratioToBaseline: BigDecimal,
    val historicalIntervalCount: Int,
) {
    val isOutlier: Boolean
        get() = level != OutlierLevel.NONE
}

/**
 * Pure-Kotlin, deterministic consumption outlier detector using a robust historical **median**
 * daily-rate baseline per register.
 *
 * Guardrails:
 * - Evaluates each [RegisterRole] strictly against its own register/role history.
 * - Requires at least `2` prior valid intervals (`>= 1` day, positive delta) so new meters
 *   never trigger false positives.
 * - Ignores sub-day / same-day intervals (`days < 1`) to avoid division by zero or short-burst
 *   extrapolation spikes.
 * - Handles meter replacements (via multi-segment [ConsumptionTimeline]) and confirmed rollovers
 *   cleanly without reset false alarms.
 */
object ConsumptionOutlierDetector {

    private val ONE_HUNDRED = BigDecimal("100")
    private val TWO = BigDecimal("2")

    /**
     * Evaluates a new or edited candidate reading for a single register before saving.
     * Excludes [editingReadingId] from the historical baseline when editing an existing reading.
     */
    fun evaluateCandidate(
        candidateDate: LocalDate,
        candidateValue: BigDecimal,
        isRolloverMarked: Boolean,
        existingRegisterReadings: List<Reading>,
        registerRole: RegisterRole,
        rolloverDigits: Int?,
        editingReadingId: Long? = null,
        priorSupplyPointTimeline: ConsumptionTimeline? = null,
        config: OutlierConfig = OutlierConfig(),
    ): OutlierAssessment? {
        if (candidateValue < BigDecimal.ZERO) return null

        val filtered = existingRegisterReadings
            .filter { editingReadingId == null || it.id != editingReadingId }
            .sortedWith(compareBy<Reading>({ it.readingDate }, { it.recordedAtEpochMillis }, { it.id }))

        val previous = filtered.lastOrNull { !it.readingDate.isAfter(candidateDate) } ?: return null
        val days = ChronoUnit.DAYS.between(previous.readingDate, candidateDate)
        if (days < 1L) return null

        val step = ConsumptionInterpolator.computeStepDelta(
            previousValue = previous.value,
            currentValue = candidateValue,
            isRollover = isRolloverMarked,
            rolloverDigits = rolloverDigits,
        ) as? StepDeltaResult.Valid ?: return null

        if (step.delta <= BigDecimal.ZERO) return null

        val candidateDailyExact = step.delta.divide(
            BigDecimal.valueOf(days),
            DomainMathConfig.INTERMEDIATE_SCALE,
            DomainMathConfig.ROUNDING_MODE,
        )

        val historicalRates = if (priorSupplyPointTimeline != null && editingReadingId == null) {
            extractValidDailyRates(
                timeline = priorSupplyPointTimeline,
                excludeIntervalsEndingAfter = previous.readingDate,
            )
        } else {
            val priorReadings = filtered.filter { !it.readingDate.isAfter(previous.readingDate) }
            if (priorReadings.size < 2) {
                emptyList()
            } else {
                val timeline = ConsumptionInterpolator.buildTimeline(
                    RegisterReadingSegment(
                        registerId = priorReadings.first().registerId,
                        role = registerRole,
                        unit = registerRole.unit,
                        rolloverDigits = rolloverDigits,
                        readings = priorReadings,
                    ),
                )
                extractValidDailyRates(timeline = timeline)
            }
        }

        return classifyRateAgainstBaseline(
            candidateDailyExact = candidateDailyExact,
            intervalDeltaExact = step.delta,
            intervalDays = days,
            historicalDailyRates = historicalRates,
            registerRole = registerRole,
            config = config,
        )
    }

    /**
     * Evaluates the most recent completed interval of a register's [ConsumptionTimeline]
     * against all preceding valid intervals of that same register/role (for Dashboard badges).
     */
    fun evaluateLatestInterval(
        timeline: ConsumptionTimeline,
        registerRole: RegisterRole,
        config: OutlierConfig = OutlierConfig(),
    ): OutlierAssessment? {
        val validIntervals = timeline.intervals
            .filter { !it.isSameDayDelta && it.totalDays >= 1L && it.exactDelta > BigDecimal.ZERO }
            .sortedWith(compareBy<ConsumptionInterval>({ it.startDate }, { it.endDateExclusive }))

        if (validIntervals.size < config.minHistoricalIntervals + 1) return null

        val latest = validIntervals.last()
        val historical = validIntervals.dropLast(1)

        val latestDailyExact = latest.exactDelta.divide(
            BigDecimal.valueOf(latest.totalDays),
            DomainMathConfig.INTERMEDIATE_SCALE,
            DomainMathConfig.ROUNDING_MODE,
        )
        val historicalRates = historical.map { interval ->
            interval.exactDelta.divide(
                BigDecimal.valueOf(interval.totalDays),
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
        }

        return classifyRateAgainstBaseline(
            candidateDailyExact = latestDailyExact,
            intervalDeltaExact = latest.exactDelta,
            intervalDays = latest.totalDays,
            historicalDailyRates = historicalRates,
            registerRole = registerRole,
            config = config,
        )
    }

    internal fun computeMedian(values: List<BigDecimal>): BigDecimal? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            sorted[mid - 1]
                .add(sorted[mid])
                .divide(TWO, DomainMathConfig.INTERMEDIATE_SCALE, DomainMathConfig.ROUNDING_MODE)
        }
    }

    private fun extractValidDailyRates(
        timeline: ConsumptionTimeline,
        excludeIntervalsEndingAfter: LocalDate? = null,
    ): List<BigDecimal> = timeline.intervals
        .filter { interval ->
            !interval.isSameDayDelta &&
                interval.totalDays >= 1L &&
                interval.exactDelta > BigDecimal.ZERO &&
                (excludeIntervalsEndingAfter == null || !interval.endDateExclusive.isAfter(excludeIntervalsEndingAfter))
        }
        .map { interval ->
            interval.exactDelta.divide(
                BigDecimal.valueOf(interval.totalDays),
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            )
        }

    private fun classifyRateAgainstBaseline(
        candidateDailyExact: BigDecimal,
        intervalDeltaExact: BigDecimal,
        intervalDays: Long,
        historicalDailyRates: List<BigDecimal>,
        registerRole: RegisterRole,
        config: OutlierConfig,
    ): OutlierAssessment? {
        if (historicalDailyRates.size < config.minHistoricalIntervals) return null
        val medianExact = computeMedian(historicalDailyRates) ?: return null
        if (medianExact <= BigDecimal.ZERO) return null

        val minFloor = config.minDailyFloorFor(registerRole)
        if (candidateDailyExact <= minFloor) return null

        val minExcess = config.minExcessIntervalFor(registerRole)
        if (minExcess != null) {
            val expectedInterval = medianExact.multiply(BigDecimal.valueOf(intervalDays))
            val excess = intervalDeltaExact.subtract(expectedInterval)
            if (excess <= minExcess) return null
        }

        val ratioExact = candidateDailyExact.divide(
            medianExact,
            DomainMathConfig.INTERMEDIATE_SCALE,
            DomainMathConfig.ROUNDING_MODE,
        )

        val level = when {
            ratioExact > config.extremeJumpMultiplier -> OutlierLevel.EXTREME_JUMP
            ratioExact > config.unusuallyHighMultiplier -> OutlierLevel.UNUSUALLY_HIGH
            else -> OutlierLevel.NONE
        }
        if (level == OutlierLevel.NONE) return null

        val percentAbove = ratioExact
            .subtract(BigDecimal.ONE)
            .multiply(ONE_HUNDRED)
            .setScale(0, RoundingMode.HALF_UP)
            .toInt()
            .coerceAtLeast(1)

        return OutlierAssessment(
            level = level,
            registerRole = registerRole,
            unit = registerRole.unit,
            candidateDailyRate = candidateDailyExact.roundReading(),
            baselineMedianDailyRate = medianExact.roundReading(),
            percentAboveBaseline = percentAbove,
            ratioToBaseline = ratioExact.setScale(1, RoundingMode.HALF_UP),
            historicalIntervalCount = historicalDailyRates.size,
        )
    }
}
