package com.meterpulse.app.domain.math

import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.usecase.CostMixSegment
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure-Kotlin geometry model for a single medium segment along the 260-degree prepayment gauge.
 */
data class GaugeArcSegment(
    val medium: UtilityMedium,
    val projectedNetCostEur: BigDecimal,
    val shareFraction: Double,
    val sharePercent: Int,
    val startAngleDeg: Float,
    val sweepAngleDeg: Float,
    val meterCount: Int,
)

/**
 * Pure-Kotlin geometry and utilization snapshot for the Overview 260-degree prepayment budget arc.
 */
data class PrepaymentGaugeModel(
    val startAngleDeg: Float,
    val totalSweepDeg: Float,
    val filledSweepDeg: Float,
    val fillFraction: Double,
    val utilizationPercent: Int?,
    val isDeficit: Boolean,
    val isFallbackMixMode: Boolean,
    val segments: List<GaugeArcSegment>,
) {
    val endAngleDeg: Float
        get() = startAngleDeg + totalSweepDeg

    val filledEndAngleDeg: Float
        get() = startAngleDeg + filledSweepDeg
}

/**
 * Deterministic, pure-Kotlin layout calculator for the Overview 260-degree prepayment gauge.
 *
 * Responsibilities:
 * - Aggregates multiple meters of the same [UtilityMedium] into a single medium segment.
 * - Normalizes arc fill against total prepayments (`projectedCycleCost / totalPrepayments`),
 *   cleanly capped at 100% (`260°`) when in deficit.
 * - Falls back to a 100% (`260°`) cost-mix distribution when `totalPrepayments <= 0` without
 *   division by zero.
 * - Computes round-cap-aware angular gaps (`2 * capOverhangDeg + visualGapDeg`) between adjacent
 *   segments and guards tiny segments (`< 2%`) and low total utilization against negative sweeps
 *   or arc overflow.
 */
object PrepaymentGaugeCalculator {

    const val DEFAULT_START_ANGLE_DEG = 140f
    const val DEFAULT_TOTAL_SWEEP_DEG = 260f
    const val DEFAULT_STROKE_WIDTH_DP = 14f
    const val DEFAULT_ARC_DIAMETER_DP = 212f
    const val DEFAULT_VISUAL_GAP_DEG = 3.5f
    const val DEFAULT_MIN_SEGMENT_SWEEP_DEG = 1.5f

    private val ONE_HUNDRED = BigDecimal("100")

    fun compute(
        rawSegments: List<CostMixSegment>,
        projectedCycleCostEur: BigDecimal?,
        totalPrepaymentsEur: BigDecimal?,
        startAngleDeg: Float = DEFAULT_START_ANGLE_DEG,
        totalSweepDeg: Float = DEFAULT_TOTAL_SWEEP_DEG,
        strokeWidthDp: Float = DEFAULT_STROKE_WIDTH_DP,
        arcDiameterDp: Float = DEFAULT_ARC_DIAMETER_DP,
        visualGapDeg: Float = DEFAULT_VISUAL_GAP_DEG,
        minSegmentSweepDeg: Float = DEFAULT_MIN_SEGMENT_SWEEP_DEG,
    ): PrepaymentGaugeModel {
        val safeTotalSweep = totalSweepDeg.coerceIn(1f, 360f)
        val safeMinSweep = minSegmentSweepDeg.coerceAtLeast(0.1f)
        val safeVisualGap = visualGapDeg.coerceAtLeast(0f)

        val prepayments = totalPrepaymentsEur ?: BigDecimal.ZERO
        val cycleCost = projectedCycleCostEur ?: BigDecimal.ZERO
        val hasPrepayments = prepayments > BigDecimal.ZERO

        // Aggregate positive-cost segments by UtilityMedium so each utility category keeps
        // one distinct semantic color and the legend stays compact (max 1 chip per medium).
        val aggregatedByMedium = rawSegments
            .filter { it.projectedNetCostEur > BigDecimal.ZERO }
            .groupBy { it.medium }
            .map { (medium, items) ->
                val sumEur = items.fold(BigDecimal.ZERO) { acc, item ->
                    acc.add(item.projectedNetCostEur)
                }.roundCurrency()
                AggregatedMediumInput(
                    medium = medium,
                    costEur = sumEur,
                    meterCount = items.size,
                )
            }
            .filter { it.costEur > BigDecimal.ZERO }
            .sortedWith(
                compareByDescending<AggregatedMediumInput> { it.costEur }
                    .thenBy { it.medium.ordinal },
            )

        val totalPositiveCost = aggregatedByMedium.fold(BigDecimal.ZERO) { acc, item ->
            acc.add(item.costEur)
        }

        val isFallbackMixMode = !hasPrepayments
        val isDeficit: Boolean
        val utilizationPercent: Int?
        val fillFraction: Double

        if (hasPrepayments) {
            if (cycleCost <= BigDecimal.ZERO) {
                isDeficit = false
                utilizationPercent = 0
                fillFraction = 0.0
            } else {
                val exactRatio = cycleCost.divide(
                    prepayments,
                    DomainMathConfig.INTERMEDIATE_SCALE,
                    DomainMathConfig.ROUNDING_MODE,
                )
                isDeficit = cycleCost > prepayments
                utilizationPercent = exactRatio
                    .multiply(ONE_HUNDRED)
                    .setScale(0, RoundingMode.HALF_UP)
                    .toInt()
                    .coerceAtLeast(0)
                fillFraction = exactRatio.toDouble()
                    .takeIf { it.isFinite() }
                    ?.coerceIn(0.0, 1.0)
                    ?: 0.0
            }
        } else {
            isDeficit = false
            utilizationPercent = null
            fillFraction = if (totalPositiveCost > BigDecimal.ZERO) 1.0 else 0.0
        }

        val filledSweepDeg = (safeTotalSweep.toDouble() * fillFraction)
            .toFloat()
            .coerceIn(0f, safeTotalSweep)

        if (aggregatedByMedium.isEmpty() || totalPositiveCost <= BigDecimal.ZERO || filledSweepDeg <= 0f) {
            return PrepaymentGaugeModel(
                startAngleDeg = startAngleDeg,
                totalSweepDeg = safeTotalSweep,
                filledSweepDeg = 0f,
                fillFraction = 0.0,
                utilizationPercent = utilizationPercent,
                isDeficit = isDeficit,
                isFallbackMixMode = isFallbackMixMode,
                segments = emptyList(),
            )
        }

        val shares = aggregatedByMedium.map { item ->
            item.costEur.divide(
                totalPositiveCost,
                DomainMathConfig.INTERMEDIATE_SCALE,
                DomainMathConfig.ROUNDING_MODE,
            ).toDouble().coerceIn(0.0, 1.0)
        }

        val segmentCount = aggregatedByMedium.size
        if (segmentCount == 1) {
            val single = aggregatedByMedium.first()
            return PrepaymentGaugeModel(
                startAngleDeg = startAngleDeg,
                totalSweepDeg = safeTotalSweep,
                filledSweepDeg = filledSweepDeg,
                fillFraction = fillFraction,
                utilizationPercent = utilizationPercent,
                isDeficit = isDeficit,
                isFallbackMixMode = isFallbackMixMode,
                segments = listOf(
                    GaugeArcSegment(
                        medium = single.medium,
                        projectedNetCostEur = single.costEur,
                        shareFraction = 1.0,
                        sharePercent = 100,
                        startAngleDeg = startAngleDeg,
                        sweepAngleDeg = filledSweepDeg,
                        meterCount = single.meterCount,
                    ),
                ),
            )
        }

        // Round cap overhang in degrees: half stroke width projected along centerline radius.
        val centerlineRadiusDp = ((arcDiameterDp - strokeWidthDp) * 0.5f).coerceAtLeast(1f)
        val capOverhangDeg = ((strokeWidthDp * 0.5f) / centerlineRadiusDp * (180.0 / PI)).toFloat()
        val nominalGapDeg = (2f * capOverhangDeg) + safeVisualGap

        // Ensure `n * effectiveMinSweep <= filledSweepDeg` so sweeps never turn negative
        // even under very low overall utilization (e.g., 3% filled across 3 mediums).
        val effectiveMinSweep = min(safeMinSweep.toDouble(), filledSweepDeg.toDouble() / segmentCount.toDouble())
        val maxTotalGapBudget = (filledSweepDeg.toDouble() - (segmentCount * effectiveMinSweep)).coerceAtLeast(0.0)
        val effectiveGapDeg = min(nominalGapDeg.toDouble(), maxTotalGapBudget / (segmentCount - 1).toDouble())
        val usableSweep = (filledSweepDeg.toDouble() - ((segmentCount - 1) * effectiveGapDeg)).coerceAtLeast(0.0)

        val allocatedSweeps = allocateSweepsWithFloor(
            shares = shares,
            usableSweep = usableSweep,
            minSweep = effectiveMinSweep,
        )

        val targetFilledEnd = startAngleDeg + filledSweepDeg
        val arcSegments = mutableListOf<GaugeArcSegment>()
        var cursorAngle = startAngleDeg.toDouble()

        aggregatedByMedium.forEachIndexed { index, item ->
            val segStart = cursorAngle.toFloat()
            val segSweep = if (index == aggregatedByMedium.lastIndex) {
                (targetFilledEnd - segStart).coerceAtLeast(0f)
            } else {
                allocatedSweeps[index].toFloat().coerceAtLeast(0f)
            }
            val share = shares[index]
            arcSegments.add(
                GaugeArcSegment(
                    medium = item.medium,
                    projectedNetCostEur = item.costEur,
                    shareFraction = share,
                    sharePercent = (share * 100.0).roundToInt().coerceIn(0, 100),
                    startAngleDeg = segStart,
                    sweepAngleDeg = segSweep,
                    meterCount = item.meterCount,
                ),
            )
            cursorAngle += allocatedSweeps[index] + effectiveGapDeg
        }

        return PrepaymentGaugeModel(
            startAngleDeg = startAngleDeg,
            totalSweepDeg = safeTotalSweep,
            filledSweepDeg = filledSweepDeg,
            fillFraction = fillFraction,
            utilizationPercent = utilizationPercent,
            isDeficit = isDeficit,
            isFallbackMixMode = isFallbackMixMode,
            segments = arcSegments,
        )
    }

    /**
     * Distributes [usableSweep] proportionally across [shares] while guaranteeing that every
     * segment receives at least [minSweep] (water-filling clamp) and the total equals [usableSweep].
     */
    private fun allocateSweepsWithFloor(
        shares: List<Double>,
        usableSweep: Double,
        minSweep: Double,
    ): DoubleArray {
        val n = shares.size
        val result = DoubleArray(n)
        if (n == 0 || usableSweep <= 0.0) return result

        val pinned = BooleanArray(n)
        var pinnedCount = 0

        repeat(n) {
            val remainingSweep = (usableSweep - (pinnedCount * minSweep)).coerceAtLeast(0.0)
            var unpinnedShareSum = 0.0
            var unpinnedCount = 0
            for (i in 0 until n) {
                if (!pinned[i]) {
                    unpinnedShareSum += shares[i]
                    unpinnedCount++
                }
            }
            if (unpinnedCount == 0) return result

            var newlyPinned = false
            for (i in 0 until n) {
                if (!pinned[i]) {
                    val tentative = if (unpinnedShareSum > 0.0) {
                        remainingSweep * (shares[i] / unpinnedShareSum)
                    } else {
                        remainingSweep / unpinnedCount.toDouble()
                    }
                    if (tentative < minSweep) {
                        pinned[i] = true
                        result[i] = minSweep
                        pinnedCount++
                        newlyPinned = true
                    } else {
                        result[i] = tentative
                    }
                }
            }
            if (!newlyPinned) return result
        }

        return result
    }

    private data class AggregatedMediumInput(
        val medium: UtilityMedium,
        val costEur: BigDecimal,
        val meterCount: Int,
    )
}
