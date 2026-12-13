package com.meterpulse.app.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.GaugeArcSegment
import com.meterpulse.app.domain.math.PrepaymentGaugeCalculator
import com.meterpulse.app.domain.math.PrepaymentGaugeModel
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal

private val GAUGE_ARC_DIAMETER = PrepaymentGaugeCalculator.DEFAULT_ARC_DIAMETER_DP.dp
private val GAUGE_STROKE_WIDTH = PrepaymentGaugeCalculator.DEFAULT_STROKE_WIDTH_DP.dp
private val GAUGE_CONTAINER_HEIGHT = 184.dp
private const val GAUGE_ANIMATION_DURATION_MS = 600
private const val DIMMED_SEGMENT_ALPHA = 0.30f

/**
 * Animated 260-degree segmented prepayment budget gauge drawn purely with Jetpack Compose [Canvas].
 *
 * Renders:
 * - Subtle ambient radial glow behind the upper arc in the current traffic-light accent color.
 * - Continuous 260-degree background reference track (100% prepayment benchmark).
 * - Sequentially animated, round-cap-spaced utility medium arc segments with highlight/dimming
 *   support when a medium chip is selected.
 * - Centered typography (`tnum`) switching cleanly between total cycle cost and the selected
 *   utility medium breakdown, plus a compact single-line status pill nestled in the bottom opening.
 */
@Composable
fun PrepaymentBudgetGauge(
    model: PrepaymentGaugeModel,
    status: PrepaymentTrafficLight,
    projectedNetCostEur: BigDecimal,
    projectedBalanceEur: BigDecimal?,
    hasAnyPrepaymentConfigured: Boolean,
    selectedMedium: UtilityMedium?,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.25f
    val semantic = MeterPulseThemeTokens.semanticColors
    val visual = ampelVisualSpec(status)

    val trackColor = if (isDarkSurface) {
        Color.White.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    }

    val selectedSegment: GaugeArcSegment? = remember(model.segments, selectedMedium) {
        selectedMedium?.let { target -> model.segments.firstOrNull { it.medium == target } }
    }

    val glowColor = when {
        selectedSegment != null -> semantic.forMedium(selectedSegment.medium).accent
        model.isDeficit -> semantic.balanceDeficit
        else -> visual.accent
    }
    val glowAlpha = when {
        isDarkSurface && model.isDeficit && selectedSegment == null -> 0.14f
        isDarkSurface -> 0.11f
        model.isDeficit && selectedSegment == null -> 0.08f
        else -> 0.06f
    }

    // One-shot sequential sweep animation on initial appearance.
    val revealProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        revealProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = GAUGE_ANIMATION_DURATION_MS,
                easing = FastOutSlowInEasing,
            ),
        )
    }

    // Smooth per-segment alpha transition when a utility medium is highlighted.
    val segmentAlphas = model.segments.map { seg ->
        val targetAlpha = if (selectedSegment == null || selectedSegment.medium == seg.medium) {
            1f
        } else {
            DIMMED_SEGMENT_ALPHA
        }
        animateFloatAsState(
            targetValue = targetAlpha,
            animationSpec = tween(durationMillis = 200),
            label = "gaugeSegmentAlpha_${seg.medium.name}",
        ).value
    }

    val formattedTotalCost = remember(projectedNetCostEur) {
        GermanNumberFormat.formatCurrency(projectedNetCostEur)
    }
    val gaugeCd = stringResource(
        R.string.ampel_gauge_cd,
        formattedTotalCost,
        model.segments.size,
    )
    val resetCd = stringResource(R.string.ampel_gauge_reset_cd)

    val containerModifier = modifier
        .fillMaxWidth()
        .height(GAUGE_CONTAINER_HEIGHT)
        .then(
            if (selectedSegment != null) {
                Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = resetCd,
                    onClick = onClearSelection,
                )
            } else {
                Modifier
            },
        )
        .semantics { contentDescription = gaugeCd }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.TopCenter,
    ) {
        Canvas(
            modifier = Modifier.fillMaxSize(),
        ) {
            val arcDiameterPx = GAUGE_ARC_DIAMETER.toPx().coerceAtMost(size.width)
            val strokePx = GAUGE_STROKE_WIDTH.toPx()
            val inset = strokePx * 0.5f
            val arcLeft = (size.width - arcDiameterPx) * 0.5f
            val arcTop = 2.dp.toPx()
            val arcSize = (arcDiameterPx - strokePx).coerceAtLeast(1f)
            val topLeft = Offset(x = arcLeft + inset, y = arcTop + inset)
            val center = Offset(
                x = arcLeft + (arcDiameterPx * 0.5f),
                y = arcTop + (arcDiameterPx * 0.5f),
            )

            // Subtle ambient radial glow behind the upper arc.
            val glowCenter = Offset(x = center.x, y = center.y - (arcDiameterPx * 0.14f))
            val glowRadius = (arcDiameterPx * 0.62f).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowColor.copy(alpha = glowAlpha),
                        glowColor.copy(alpha = glowAlpha * 0.35f),
                        Color.Transparent,
                    ),
                    center = glowCenter,
                    radius = glowRadius,
                ),
                radius = glowRadius,
                center = glowCenter,
            )

            // Continuous 260-degree background reference track.
            drawArc(
                color = trackColor,
                startAngle = model.startAngleDeg,
                sweepAngle = model.totalSweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = Size(arcSize, arcSize),
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Sequential end-angle sweep so StrokeCap.Round tips never collide during animation.
            val progress = revealProgress.value.coerceIn(0f, 1f)
            val currentEndAngle = model.startAngleDeg + (model.filledSweepDeg * progress)

            // Subtle coral/red halo along the filled arc when in deficit (> 100%).
            if (model.isDeficit && progress > 0f && selectedSegment == null) {
                val deficitGlowSweep = (model.filledSweepDeg * progress).coerceAtLeast(0f)
                if (deficitGlowSweep > 0f) {
                    drawArc(
                        color = semantic.balanceDeficit.copy(alpha = if (isDarkSurface) 0.18f else 0.11f),
                        startAngle = model.startAngleDeg,
                        sweepAngle = deficitGlowSweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = Size(arcSize, arcSize),
                        style = Stroke(width = strokePx + 6.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            model.segments.forEachIndexed { index, seg ->
                val segStart = seg.startAngleDeg
                val segEnd = seg.startAngleDeg + seg.sweepAngleDeg
                if (currentEndAngle > segStart) {
                    val animatedSweep = (minOf(segEnd, currentEndAngle) - segStart).coerceAtLeast(0f)
                    if (animatedSweep > 0f) {
                        val segColor = semantic.forMedium(seg.medium).accent
                        val alpha = segmentAlphas.getOrElse(index) { 1f }
                        drawArc(
                            color = segColor.copy(alpha = alpha),
                            startAngle = segStart,
                            sweepAngle = animatedSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = Size(arcSize, arcSize),
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }

        // Centered readout inside the arc arch.
        Box(
            modifier = Modifier
                .padding(top = 50.dp)
                .widthIn(max = 176.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = selectedSegment,
                transitionSpec = {
                    fadeIn(animationSpec = tween(160)) togetherWith fadeOut(animationSpec = tween(120))
                },
                label = "gaugeCenterReadout",
            ) { highlighted ->
                if (highlighted == null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ampel_cost_mix_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = formattedTotalCost,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                                lineHeight = 32.sp,
                            ).withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val segAccent = semantic.forMedium(highlighted.medium).accent
                    val shareText = if (highlighted.sharePercent == 0 && highlighted.shareFraction > 0.0) {
                        stringResource(R.string.ampel_gauge_share_under_one)
                    } else {
                        stringResource(R.string.ampel_gauge_share_of_cycle, highlighted.sharePercent)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(highlighted.medium.labelRes()),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = segAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = GermanNumberFormat.formatCurrency(highlighted.projectedNetCostEur),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                            ).withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = shareText,
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        // Compact single-line status pill nestled in the open bottom gap of the 260-degree arc.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (hasAnyPrepaymentConfigured && projectedBalanceEur != null) {
                val signedBalance = GermanNumberFormat.formatCurrency(projectedBalanceEur, signed = true)
                val pillText = when (status) {
                    PrepaymentTrafficLight.CREDIT ->
                        stringResource(R.string.ampel_gauge_pill_credit, signedBalance)
                    PrepaymentTrafficLight.ON_TRACK ->
                        stringResource(R.string.ampel_gauge_pill_on_track, signedBalance)
                    PrepaymentTrafficLight.DEFICIT ->
                        stringResource(R.string.ampel_gauge_pill_deficit, signedBalance)
                    else -> signedBalance
                }
                GaugeBalancePill(
                    status = status,
                    label = pillText,
                )
            } else {
                GaugeNeutralPill(label = stringResource(R.string.ampel_no_prepayment_short))
            }
        }
    }
}

@Composable
private fun GaugeBalancePill(
    status: PrepaymentTrafficLight,
    label: String,
) {
    val spec = ampelVisualSpec(status)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = spec.container,
        border = BorderStroke(1.dp, spec.accent.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = stringResource(R.string.ampel_status_cd, "${spec.label}: $label"),
                tint = spec.accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                ).withTabularNumerals(),
                color = spec.accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GaugeNeutralPill(label: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = stringResource(R.string.ampel_status_cd, label),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
