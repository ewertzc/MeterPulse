package com.meterpulse.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.meterpulse.app.domain.usecase.CostMixSegment
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens

/**
 * Lightweight native Jetpack Compose Canvas sparkline for 2–12 monthly consumption points.
 * Uses overshoot-free horizontal-tangent cubic Bezier segments with a subtle vertical alpha fill
 * and a highlighted endpoint dot. Safely handles flat series (`min == max`) without NaN/div-by-0.
 */
@Composable
fun MeterSparkline(
    values: List<Double>,
    accentColor: Color,
    surfaceColor: Color,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    fillTopAlpha: Float = 0.24f,
) {
    val cleanValues = values.filter { it.isFinite() }
    if (cleanValues.size < 2) return

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = contentDescriptionText },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Vertical & horizontal inset so 2.dp stroke and endpoint dot never clip at Canvas bounds.
        val verticalPadding = 4.dp.toPx().coerceAtMost(h * 0.25f)
        val horizontalPadding = 4.dp.toPx().coerceAtMost(w * 0.1f)
        val drawableWidth = (w - horizontalPadding * 2f).coerceAtLeast(1f)
        val drawableHeight = (h - verticalPadding * 2f).coerceAtLeast(1f)
        val bottomY = h - verticalPadding

        val minVal = cleanValues.min()
        val maxVal = cleanValues.max()
        val range = maxVal - minVal

        val stepX = drawableWidth / (cleanValues.size - 1).toFloat()
        val points = cleanValues.mapIndexed { index, value ->
            val x = horizontalPadding + index * stepX
            val normalizedY = if (range > 1e-9) {
                ((value - minVal) / range).toFloat().coerceIn(0f, 1f)
            } else {
                // Flat series (min == max): render centered horizontally with zero NaN risk.
                0.5f
            }
            val y = bottomY - (normalizedY * drawableHeight)
            Offset(x = x, y = y)
        }

        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val midX = (p0.x + p1.x) * 0.5f
                cubicTo(
                    midX,
                    p0.y,
                    midX,
                    p1.y,
                    p1.x,
                    p1.y,
                )
            }
        }

        val fillPath = Path().apply {
            addPath(linePath)
            lineTo(points.last().x, h)
            lineTo(points.first().x, h)
            close()
        }

        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    accentColor.copy(alpha = fillTopAlpha),
                    accentColor.copy(alpha = 0f),
                ),
                startY = verticalPadding,
                endY = h,
            ),
        )

        drawPath(
            path = linePath,
            color = accentColor,
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        // Subtle highlighted dot on the latest data point
        val lastPoint = points.last()
        val outerRadius = 3.5.dp.toPx()
        val innerRadius = 2.2.dp.toPx()
        drawCircle(
            color = surfaceColor,
            radius = outerRadius,
            center = lastPoint,
        )
        drawCircle(
            color = accentColor,
            radius = innerRadius,
            center = lastPoint,
        )
    }
}

/**
 * Full-width horizontal stacked cost-mix bar rendered in fixed semantic medium colors
 * with clean rounded ends and subtle gaps between segments.
 */
@Composable
fun StackedCostMixBar(
    segments: List<CostMixSegment>,
    trackColor: Color,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
    height: Dp = 13.dp,
    segmentGap: Dp = 2.5.dp,
) {
    val validSegments = segments.filter { it.shareFraction.isFinite() && it.shareFraction > 0f }
    if (validSegments.isEmpty()) return

    val semantic = MeterPulseThemeTokens.semanticColors
    val segmentColors = validSegments.map { semantic.forMedium(it.medium).accent }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = contentDescriptionText },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val radius = h * 0.5f
        val clipRoundPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(Offset.Zero, Size(w, h)),
                    cornerRadius = CornerRadius(radius, radius),
                ),
            )
        }

        // Neutral rounded backdrop track
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = CornerRadius(radius, radius),
        )

        val totalShare = validSegments.sumOf { it.shareFraction.toDouble() }.toFloat()
        if (totalShare <= 0f) return@Canvas

        val gapPx = if (validSegments.size > 1) segmentGap.toPx() else 0f
        val totalGaps = gapPx * (validSegments.size - 1)
        val usableWidth = (w - totalGaps).coerceAtLeast(1f)
        val innerRadius = 2.5.dp.toPx().coerceAtMost(radius)

        clipPath(clipRoundPath) {
            var cursorX = 0f
            validSegments.forEachIndexed { index, seg ->
                val rawWidth = usableWidth * (seg.shareFraction / totalShare)
                val segWidth = if (index == validSegments.lastIndex) {
                    (w - cursorX).coerceAtLeast(0f)
                } else {
                    rawWidth.coerceAtLeast(2.dp.toPx().coerceAtMost(usableWidth))
                }
                if (segWidth > 0f) {
                    drawRoundRect(
                        color = segmentColors[index],
                        topLeft = Offset(cursorX, 0f),
                        size = Size(segWidth, h),
                        cornerRadius = CornerRadius(innerRadius, innerRadius),
                    )
                }
                cursorX += segWidth + gapPx
            }
        }
    }
}

/**
 * Compact horizontal progress bar comparing scheduled/paid prepayments against projected cycle costs.
 */
@Composable
fun PrepaymentProgressBar(
    coverageFraction: Float,
    fillColor: Color,
    trackColor: Color,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
) {
    val safeFraction = if (coverageFraction.isFinite()) {
        coverageFraction.coerceIn(0f, 1f)
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = contentDescriptionText },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val radius = CornerRadius(h * 0.5f, h * 0.5f)
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = radius,
        )

        val fillWidth = (w * safeFraction).coerceIn(0f, w)
        if (fillWidth > 0f) {
            drawRoundRect(
                color = fillColor,
                topLeft = Offset.Zero,
                size = Size(fillWidth.coerceAtLeast(h.coerceAtMost(w)), h),
                cornerRadius = radius,
            )
        }
    }
}
