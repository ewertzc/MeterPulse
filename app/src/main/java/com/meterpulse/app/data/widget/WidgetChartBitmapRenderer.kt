package com.meterpulse.app.data.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.meterpulse.app.domain.math.PrepaymentGaugeCalculator
import com.meterpulse.app.domain.math.PrepaymentGaugeModel
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.widget.WidgetGraphicSpecs
import com.meterpulse.app.ui.theme.DarkOnSurface
import com.meterpulse.app.ui.theme.DarkOnSurfaceVariant
import com.meterpulse.app.ui.theme.DarkSemanticColors
import com.meterpulse.app.ui.theme.DarkSurfaceContainerHighest
import com.meterpulse.app.ui.theme.LightOnSurface
import com.meterpulse.app.ui.theme.LightOnSurfaceVariant
import com.meterpulse.app.ui.theme.LightSemanticColors
import com.meterpulse.app.ui.theme.LightSurfaceContainerHighest

/**
 * Pure Android `Canvas` bitmap renderer for Jetpack Glance homescreen widgets (zero extra deps).
 *
 * Guarantees:
 * - Strict bitmap dimensions from [WidgetGraphicSpecs] keeping total Binder payload < 250 KB.
 * - Dynamic `measureText()` auto-fit so long currency balances (e.g. `−1.245,80 €`) never collide
 *   with the 260° arc stroke.
 * - Theme-aware colors matching Polished Light (`#FFFFFF`) and Graphite Dark (`#121418`).
 */
internal object WidgetChartBitmapRenderer {

    private const val RING_CENTER_X = WidgetGraphicSpecs.RING_WIDTH_PX / 2f
    private const val RING_CENTER_Y = 108f
    private const val RING_RADIUS = 90f
    private const val RING_STROKE_PX = 18f
    private const val RING_INNER_TEXT_MAX_WIDTH = (2f * (RING_RADIUS - RING_STROKE_PX / 2f)) * 0.84f

    fun isDarkTheme(context: Context, themeMode: ThemeMode): Boolean = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMask == Configuration.UI_MODE_NIGHT_YES
        }
    }

    fun renderBudgetRingBitmap(
        gaugeModel: PrepaymentGaugeModel?,
        status: PrepaymentTrafficLight,
        headlineText: String,
        sublabelText: String?,
        isDark: Boolean,
        emphasizeSublabelAsDeficit: Boolean = false,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(
            WidgetGraphicSpecs.RING_WIDTH_PX,
            WidgetGraphicSpecs.RING_HEIGHT_PX,
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)

        val arcBounds = RectF(
            RING_CENTER_X - RING_RADIUS,
            RING_CENTER_Y - RING_RADIUS,
            RING_CENTER_X + RING_RADIUS,
            RING_CENTER_Y + RING_RADIUS,
        )

        // 1. Background 260° track arc
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = RING_STROKE_PX
            strokeCap = Paint.Cap.ROUND
            color = if (isDark) {
                DarkSurfaceContainerHighest.toArgb()
            } else {
                LightSurfaceContainerHighest.toArgb()
            }
        }
        val startAngle = gaugeModel?.startAngleDeg ?: PrepaymentGaugeCalculator.DEFAULT_START_ANGLE_DEG
        val totalSweep = gaugeModel?.totalSweepDeg ?: PrepaymentGaugeCalculator.DEFAULT_TOTAL_SWEEP_DEG
        canvas.drawArc(arcBounds, startAngle, totalSweep, false, trackPaint)

        // 2. Semantic medium segments along the filled arc
        if (gaugeModel != null && gaugeModel.segments.isNotEmpty()) {
            val segmentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = RING_STROKE_PX
                strokeCap = Paint.Cap.ROUND
            }
            for (seg in gaugeModel.segments) {
                if (seg.sweepAngleDeg <= 0.1f) continue
                segmentPaint.color = mediumAccentArgb(seg.medium, isDark)
                canvas.drawArc(arcBounds, seg.startAngleDeg, seg.sweepAngleDeg, false, segmentPaint)
            }
        }

        // 3. Auto-fitted centered headline (signed balance, projected cost in mix mode, or reading)
        val headlinePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
            color = statusAccentArgb(status, isDark)
        }
        headlinePaint.textSize = fitTextSize(
            paint = headlinePaint,
            text = headlineText,
            maxWidthPx = RING_INNER_TEXT_MAX_WIDTH,
            maxSizePx = 34f,
            minSizePx = 17f,
        )

        val hasSublabel = !sublabelText.isNullOrBlank()
        val headlineY = if (hasSublabel) {
            RING_CENTER_Y + 4f
        } else {
            val fm = headlinePaint.fontMetrics
            RING_CENTER_Y - (fm.ascent + fm.descent) / 2f
        }
        canvas.drawText(headlineText, RING_CENTER_X, headlineY, headlinePaint)

        // 4. Optional auto-fitted centered sublabel (utilization %, Mix, or status)
        if (hasSublabel) {
            val sublabelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(
                    Typeface.SANS_SERIF,
                    if (emphasizeSublabelAsDeficit) Typeface.BOLD else Typeface.NORMAL,
                )
                fontFeatureSettings = "tnum"
                color = if (emphasizeSublabelAsDeficit) {
                    statusAccentArgb(PrepaymentTrafficLight.DEFICIT, isDark)
                } else {
                    if (isDark) DarkOnSurfaceVariant.toArgb() else LightOnSurfaceVariant.toArgb()
                }
            }
            sublabelPaint.textSize = fitTextSize(
                paint = sublabelPaint,
                text = sublabelText,
                maxWidthPx = RING_INNER_TEXT_MAX_WIDTH * 0.90f,
                maxSizePx = 20f,
                minSizePx = 13f,
            )
            canvas.drawText(sublabelText, RING_CENTER_X, RING_CENTER_Y + 34f, sublabelPaint)
        }

        return bitmap
    }

    fun renderSparklineBitmap(
        points: List<Float>,
        medium: UtilityMedium,
        isDark: Boolean,
        widthPx: Int = WidgetGraphicSpecs.SPARKLINE_WIDTH_PX,
        heightPx: Int = WidgetGraphicSpecs.SPARKLINE_HEIGHT_PX,
    ): Bitmap? {
        if (points.size < 2) return null

        val width = widthPx.coerceAtLeast(16)
        val height = heightPx.coerceAtLeast(12)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val padX = 5f
        val padTop = 5f
        val padBottom = 5f
        val usableW = (width - padX * 2f).coerceAtLeast(1f)
        val usableH = (height - padTop - padBottom).coerceAtLeast(1f)
        val stepX = usableW / (points.size - 1).toFloat()

        val accentColor = mediumAccentArgb(medium, isDark)
        val linePath = Path()
        val fillPath = Path()

        var lastX = padX
        var lastY = padTop + usableH * 0.5f

        points.forEachIndexed { idx, norm ->
            val x = padX + idx * stepX
            val y = padTop + (1f - norm.coerceIn(0f, 1f)) * usableH
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, height - padBottom)
                fillPath.lineTo(x, y)
            } else {
                linePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            lastX = x
            lastY = y
        }
        fillPath.lineTo(lastX, height - padBottom)
        fillPath.close()

        val fillTopAlpha = if (isDark) 74 else 60 // ~29% dark, ~23% light
        val topFillColor = Color.argb(
            fillTopAlpha,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor),
        )
        val bottomFillColor = Color.argb(
            0,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor),
        )
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                0f,
                padTop,
                0f,
                height - padBottom,
                topFillColor,
                bottomFillColor,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawPath(fillPath, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = accentColor
        }
        canvas.drawPath(linePath, strokePaint)

        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        canvas.drawCircle(lastX, lastY, 3.2f, dotPaint)

        return bitmap
    }

    /**
     * Dynamically scales down [Paint.textSize] via `measureText()` so the rendered string always
     * fits strictly inside [maxWidthPx] without colliding with the circular ring stroke.
     */
    internal fun fitTextSize(
        paint: Paint,
        text: String,
        maxWidthPx: Float,
        maxSizePx: Float,
        minSizePx: Float,
    ): Float {
        if (text.isEmpty() || maxWidthPx <= 0f) return maxSizePx
        var size = maxSizePx
        paint.textSize = size
        val initialWidth = paint.measureText(text)
        if (initialWidth <= maxWidthPx) return size

        size = (size * (maxWidthPx / initialWidth)).coerceAtLeast(minSizePx)
        paint.textSize = size
        while (paint.measureText(text) > maxWidthPx && size > minSizePx) {
            size = (size - 0.5f).coerceAtLeast(minSizePx)
            paint.textSize = size
        }
        return size
    }

    private fun mediumAccentArgb(medium: UtilityMedium, isDark: Boolean): Int =
        if (isDark) {
            DarkSemanticColors.forMedium(medium).chartAccent.toArgb()
        } else {
            LightSemanticColors.forMedium(medium).chartAccent.toArgb()
        }

    private fun statusAccentArgb(status: PrepaymentTrafficLight, isDark: Boolean): Int = when (status) {
        PrepaymentTrafficLight.CREDIT ->
            if (isDark) DarkSemanticColors.balanceCredit.toArgb() else LightSemanticColors.balanceCredit.toArgb()
        PrepaymentTrafficLight.ON_TRACK ->
            if (isDark) DarkSemanticColors.balanceOnTrack.toArgb() else LightSemanticColors.balanceOnTrack.toArgb()
        PrepaymentTrafficLight.DEFICIT ->
            if (isDark) DarkSemanticColors.balanceDeficit.toArgb() else LightSemanticColors.balanceDeficit.toArgb()
        PrepaymentTrafficLight.INSUFFICIENT_DATA,
        PrepaymentTrafficLight.NO_CONTRACT_DATA,
        PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA,
        -> if (isDark) DarkOnSurface.toArgb() else LightOnSurface.toArgb()
    }
}
