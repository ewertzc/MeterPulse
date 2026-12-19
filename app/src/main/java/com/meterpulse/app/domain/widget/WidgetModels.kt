package com.meterpulse.app.domain.widget

import com.meterpulse.app.domain.math.PrepaymentGaugeModel
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.usecase.SparklineTrend
import java.math.BigDecimal
import java.time.LocalDate

/**
 * Pure-Kotlin hook allowing repositories to request an asynchronous homescreen widget refresh
 * without coupling domain or unit tests to Android/Glance APIs.
 */
interface WidgetRefresher {
    fun requestRefresh()
}

object NoOpWidgetRefresher : WidgetRefresher {
    override fun requestRefresh() = Unit
}

/**
 * Deterministic Bitmap sizing constants shared between domain tests and the Glance Canvas renderer.
 *
 * With `SizeMode.Exact`, Glance serializes only the single active widget size per Binder transaction:
 * 1 budget ring (`240×204 ARGB_8888` = 195,840 B) + up to 4 sparklines (`104×32 ARGB_8888` = 53,248 B)
 * = 249,088 B (~243 KB), safely under 25 % of Android's ~1 MB RemoteViews Binder transaction limit.
 */
object WidgetGraphicSpecs {
    const val RING_WIDTH_PX: Int = 240
    const val RING_HEIGHT_PX: Int = 204
    const val SPARKLINE_WIDTH_PX: Int = 104
    const val SPARKLINE_HEIGHT_PX: Int = 32
    const val MAX_SPARKLINES_PER_WIDGET: Int = 4
    const val BYTES_PER_PIXEL_ARGB8888: Int = 4
    const val MAX_REMOTE_VIEWS_BITMAP_BUDGET_BYTES: Int = 300_000

    fun ringBitmapBytes(): Int = RING_WIDTH_PX * RING_HEIGHT_PX * BYTES_PER_PIXEL_ARGB8888

    fun sparklineBitmapBytes(): Int = SPARKLINE_WIDTH_PX * SPARKLINE_HEIGHT_PX * BYTES_PER_PIXEL_ARGB8888

    fun totalBitmapPayloadBytes(
        hasRing: Boolean = true,
        sparklineCount: Int = MAX_SPARKLINES_PER_WIDGET,
    ): Int {
        val clampedSparklines = sparklineCount.coerceIn(0, MAX_SPARKLINES_PER_WIDGET)
        return (if (hasRing) ringBitmapBytes() else 0) + (clampedSparklines * sparklineBitmapBytes())
    }
}

/**
 * Pure-Kotlin normalizer turning daily-average monthly sparkline values into `[0f..1f]` points
 * for compact widget sparklines (returns `emptyList()` when fewer than 2 valid points exist).
 */
object WidgetSparklineNormalizer {

    const val DEFAULT_MAX_POINTS: Int = 6

    fun normalize(
        monthlyValues: List<Double>,
        maxPoints: Int = DEFAULT_MAX_POINTS,
    ): List<Float> {
        val safeMax = maxPoints.coerceAtLeast(2)
        val valid = monthlyValues.filter { it.isFinite() && it >= 0.0 }
        if (valid.size < 2) return emptyList()

        val slice = if (valid.size > safeMax) valid.takeLast(safeMax) else valid
        val minVal = slice.min()
        val maxVal = slice.max()
        val span = maxVal - minVal

        if (span < 1e-9) {
            return List(slice.size) { 0.5f }
        }
        return slice.map { v ->
            ((v - minVal) / span).toFloat().coerceIn(0f, 1f)
        }
    }
}

data class WidgetMeterRow(
    val meterId: Long,
    val meterName: String,
    val medium: UtilityMedium,
    val latestReadingValue: BigDecimal?,
    val unit: MeasurementUnit,
    val latestReadingDate: LocalDate?,
    val projectedBalanceEur: BigDecimal?,
    val trafficLight: PrepaymentTrafficLight?,
    val sparklinePoints: List<Float> = emptyList(),
    val sparklineTrend: SparklineTrend = SparklineTrend.NONE,
    val isBalconySolar: Boolean = false,
    val solarSavingsEur: BigDecimal? = null,
    val isSavingsEstimated: Boolean = false,
)

data class WidgetSnapshot(
    val asOfDate: LocalDate,
    val hasMeters: Boolean,
    val activeMeterCount: Int,
    val hasProjectedContracts: Boolean,
    val status: PrepaymentTrafficLight,
    val projectedBalanceEur: BigDecimal?,
    val projectedNetCostEur: BigDecimal?,
    val projectedPrepaymentTotalEur: BigDecimal?,
    val latestReadingDate: LocalDate?,
    val meterRows: List<WidgetMeterRow>,
    val remainingMeterCount: Int,
    val gaugeModel: PrepaymentGaugeModel? = null,
    val hasAnyPrepaymentConfigured: Boolean = false,
) {
    companion object {
        fun empty(asOfDate: LocalDate): WidgetSnapshot = WidgetSnapshot(
            asOfDate = asOfDate,
            hasMeters = false,
            activeMeterCount = 0,
            hasProjectedContracts = false,
            status = PrepaymentTrafficLight.NO_CONTRACT_DATA,
            projectedBalanceEur = null,
            projectedNetCostEur = null,
            projectedPrepaymentTotalEur = null,
            latestReadingDate = null,
            meterRows = emptyList(),
            remainingMeterCount = 0,
            gaugeModel = null,
            hasAnyPrepaymentConfigured = false,
        )
    }
}
