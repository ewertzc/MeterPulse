package com.meterpulse.app.ui.meter

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.BalconySolarSummary
import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.usecase.BuildMeterDetailInsightsUseCase
import com.meterpulse.app.domain.usecase.LatestRegisterReadingSummary
import com.meterpulse.app.domain.usecase.MeterDetailChartData
import com.meterpulse.app.domain.usecase.ReadingActivityStripData
import com.meterpulse.app.domain.usecase.ReadingRhythmSummary
import com.meterpulse.app.domain.usecase.TimelineReadingRow
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.shortLabelRes
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.PrepaymentRecommendationLine
import com.meterpulse.app.ui.theme.DarkBackground
import com.meterpulse.app.ui.theme.LightSurface
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Compact above-the-fold detail header summarizing meter type, current reading(s),
 * consolidated metadata, optional solar/prepayment context, and side-by-side actions.
 */
@Composable
internal fun MeterDetailHeaderCard(
    meterWithRegisters: MeterWithRegisters,
    latestRegisterReadings: List<LatestRegisterReadingSummary>,
    latestReadingDate: LocalDate?,
    prepaymentRecommendation: PrepaymentRecommendation?,
    balconySolarSummary: BalconySolarSummary?,
    onQuickReadClick: () -> Unit,
    onReplaceClick: () -> Unit,
    balconySolarBlock: @Composable (BalconySolarSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    val meter = meterWithRegisters.meter
    val perDaySuffix = stringResource(R.string.unit_per_day)

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Row 1: Type badge + latest date or archived chip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MediumSemanticBadge(
                    medium = meter.meterType.primaryMedium,
                    labelOverride = stringResource(meter.meterType.labelRes()),
                )
                if (!meter.isActive) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.meter_detail_archived_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                } else if (latestReadingDate != null) {
                    Text(
                        text = stringResource(
                            R.string.meter_detail_as_of_short,
                            GermanNumberFormat.formatDate(latestReadingDate),
                        ),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            // Row 2: Hero current reading(s)
            if (latestRegisterReadings.size <= 1) {
                val single = latestRegisterReadings.firstOrNull()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val readingText = single?.latestReading?.let { r ->
                        GermanNumberFormat.formatReading(r.value, single.register.unit)
                    } ?: stringResource(R.string.meter_detail_no_reading_yet)
                    Text(
                        text = readingText,
                        style = if (single?.latestReading != null) {
                            MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                                .withTabularNumerals()
                        } else {
                            MaterialTheme.typography.titleMedium
                        },
                        color = if (single?.latestReading != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    single?.latestDailyAverage?.let { avg ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Text(
                                text = GermanNumberFormat.formatDailyAverage(avg, single.register.unit, perDaySuffix),
                                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    latestRegisterReadings.forEach { regSummary ->
                        val pair = MeterPulseThemeTokens.semanticColors.forMedium(regSummary.register.medium)
                        val roleLabel = regSummary.register.obisCode?.let { obis ->
                            "${stringResource(regSummary.register.role.shortLabelRes())} ($obis)"
                        } ?: stringResource(regSummary.register.role.shortLabelRes())

                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(pair.accent),
                                    )
                                    Text(
                                        text = roleLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = regSummary.latestReading?.let { r ->
                                        GermanNumberFormat.formatReading(r.value, regSummary.register.unit)
                                    } ?: "–",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                        .withTabularNumerals(),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Row 3: Consolidated compact info line (Number · Location · Installed · Rollover · Removed)
            val nrPart = stringResource(R.string.common_nr_prefix, meter.meterNumber)
            val locPart = meter.location?.takeIf { it.isNotBlank() }
            val installedPart = meter.installedOn?.let {
                stringResource(R.string.meter_detail_installed_part, GermanNumberFormat.formatDate(it))
            }
            val rolloverPart = meter.rolloverDigits?.let {
                stringResource(R.string.meter_detail_rollover_compact, it)
            }
            val removedPart = meter.removedOn?.let {
                stringResource(R.string.meter_detail_removed_part, GermanNumberFormat.formatDate(it))
            }
            val metaLine = listOfNotNull(nrPart, locPart, installedPart, rolloverPart, removedPart)
                .joinToString(" · ")
            Text(
                text = metaLine,
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (balconySolarSummary != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                balconySolarBlock(balconySolarSummary)
            }

            if (prepaymentRecommendation != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                PrepaymentRecommendationLine(recommendation = prepaymentRecommendation)
            }

            // Row 5: Two compact side-by-side action buttons (>= 48.dp touch target)
            if (meter.isActive) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onQuickReadClick,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_add_reading),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onReplaceClick,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.meter_detail_replace_action),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Interactive native Jetpack Compose Canvas consumption/generation curve (`Ø/Tag`, up to 12 months)
 * with dashed overall average reference line, markers evaluated directly onto the cubic Bézier curve
 * at real reading dates, smooth tap + horizontal drag scrubbing, and an `Analytics →` deep-link.
 */
@Composable
internal fun MeterDetailChartCard(
    meterName: String,
    medium: UtilityMedium,
    chart: MeterDetailChartData,
    canOpenAnalytics: Boolean,
    onOpenAnalytics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(medium)
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val isDarkSurface = surfaceColor.luminance() < 0.25f
    val activeLocale = LocalResources.current.activeLocale()
    val perDaySuffix = stringResource(R.string.unit_per_day)

    val titleText = stringResource(
        if (chart.isGeneration) R.string.meter_detail_chart_title_generation else R.string.meter_detail_chart_title_usage,
    )
    val subtitleText = when {
        chart.isCombinedDualTariff -> stringResource(R.string.meter_detail_chart_subtitle_ht_nt)
        chart.isGridImportOfBidirectional -> stringResource(R.string.meter_detail_chart_subtitle_grid_import)
        else -> null
    }

    var selectedIndex by remember(chart.points) { mutableStateOf<Int?>(null) }
    val activeSelectedIndex = selectedIndex?.takeIf { it in chart.points.indices }
    val selectedPoint = activeSelectedIndex?.let { chart.points[it] }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = surfaceColor),
        border = BorderStroke(1.dp, outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Card Header: Title (+ optional scope subtitle) + compact "Analytics →" deep-link
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleText != null) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (canOpenAnalytics) {
                    val analyticsCd = stringResource(R.string.meter_detail_chart_analytics_cd, meterName)
                    TextButton(
                        onClick = onOpenAnalytics,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics { contentDescription = analyticsCd },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.meter_detail_chart_analytics_cta),
                            style = MaterialTheme.typography.labelLarge,
                            color = pair.accent,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = pair.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (!chart.hasEnoughData) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = stringResource(
                            if (chart.isGeneration) {
                                R.string.meter_detail_chart_empty_hint_generation
                            } else {
                                R.string.meter_detail_chart_empty_hint
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
                return@Column
            }

            // Fixed-height 2-line scrub / Ø-rest readout bar (zero layout jump when selecting a point)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                if (selectedPoint == null) {
                    val spanText = GermanNumberFormat.formatMonthSpan(
                        firstMonth = chart.points.first().yearMonth,
                        lastMonth = chart.points.last().yearMonth,
                        locale = activeLocale,
                    )
                    val avgText = chart.overallDailyAverage?.let { avg ->
                        GermanNumberFormat.formatDailyAverage(avg, chart.unit, perDaySuffix)
                    } ?: "–"
                    val markerCountText = when (chart.readingMarkers.size) {
                        0 -> null
                        1 -> stringResource(R.string.meter_detail_rhythm_count_one)
                        else -> stringResource(R.string.meter_detail_chart_read_count, chart.readingMarkers.size)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = spanText,
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.meter_detail_chart_tap_hint),
                                style = MaterialTheme.typography.labelSmall,
                                color = onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = avgText,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    .withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (markerCountText != null) {
                                Text(
                                    text = markerCountText,
                                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                    color = onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                } else {
                    val monthTitle = GermanNumberFormat.formatYearMonthFull(selectedPoint.yearMonth, activeLocale)
                    val dailyText = GermanNumberFormat.formatDailyAverage(
                        value = selectedPoint.dailyAverage,
                        unit = chart.unit,
                        perDaySuffix = perDaySuffix,
                    )
                    val approxMonthText = stringResource(
                        R.string.meter_detail_chart_month_approx,
                        GermanNumberFormat.formatReading(
                            value = selectedPoint.monthConsumption,
                            unit = chart.unit,
                            maxFractionDigits = 1,
                        ),
                    )
                    val readingSourceText = when (selectedPoint.actualReadingDates.size) {
                        0 -> stringResource(R.string.meter_detail_chart_interpolated)
                        1 -> {
                            val d = selectedPoint.actualReadingDates.first()
                            stringResource(
                                R.string.meter_detail_chart_read_on,
                                GermanNumberFormat.formatDayMonth(d.monthValue, d.dayOfMonth),
                            )
                        }
                        else -> stringResource(
                            R.string.meter_detail_chart_read_count,
                            selectedPoint.actualReadingDates.size,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = monthTitle,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = pair.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = readingSourceText,
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = dailyText,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                    .withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = approxMonthText,
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            // Interactive native Canvas curve (~124.dp)
            val density = LocalDensity.current
            val textMeasurer = rememberTextMeasurer()
            var canvasWidthPx by remember { mutableFloatStateOf(1f) }
            val pointCount = chart.points.size

            val resolveNearestIndex: (Float) -> Int = { xPx ->
                val padPx = with(density) { 12.dp.toPx() }.coerceAtMost(canvasWidthPx * 0.12f)
                val drawableW = (canvasWidthPx - padPx * 2f).coerceAtLeast(1f)
                val normalized = ((xPx - padPx) / drawableW).coerceIn(0f, 1f)
                (normalized * (pointCount - 1)).roundToInt().coerceIn(0, pointCount - 1)
            }

            val chartCd = stringResource(R.string.meter_detail_chart_cd, meterName, pointCount)
            val avgLabelStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                color = onSurfaceVariant.copy(alpha = 0.85f),
            ).withTabularNumerals()
            val avgShortLabel = chart.overallDailyAverage?.let { avg ->
                "Ø ${GermanNumberFormat.formatReading(avg, unit = null, maxFractionDigits = 1)}"
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .onSizeChanged { canvasWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                    .pointerInput(pointCount) {
                        detectTapGestures { offset ->
                            val idx = resolveNearestIndex(offset.x)
                            selectedIndex = if (selectedIndex == idx) null else idx
                        }
                    }
                    .pointerInput(pointCount) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                selectedIndex = resolveNearestIndex(offset.x)
                            },
                            onHorizontalDrag = { change, _ ->
                                selectedIndex = resolveNearestIndex(change.position.x)
                            },
                        )
                    }
                    .semantics { contentDescription = chartCd },
            ) {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f || pointCount < 2) return@Canvas

                val horizontalPad = 12.dp.toPx().coerceAtMost(w * 0.12f)
                val topPad = 12.dp.toPx().coerceAtMost(h * 0.18f)
                val bottomPad = 10.dp.toPx().coerceAtMost(h * 0.18f)
                val drawableW = (w - horizontalPad * 2f).coerceAtLeast(1f)
                val drawableH = (h - topPad - bottomPad).coerceAtLeast(1f)
                val bottomY = h - bottomPad

                val avgVal = chart.overallDailyAverageDouble
                val maxSeries = maxOf(
                    chart.points.maxOf { it.dailyAverageDouble },
                    avgVal ?: 0.0,
                )
                val isFlatZero = maxSeries <= 1e-9
                val yMax = if (isFlatZero) 1.0 else maxSeries * 1.12

                val stepX = drawableW / (pointCount - 1).toFloat()
                val vertexPoints = chart.points.mapIndexed { idx, point ->
                    val x = horizontalPad + idx * stepX
                    val y = if (isFlatZero) {
                        bottomY - drawableH * 0.15f
                    } else {
                        val normalizedY = (point.dailyAverageDouble / yMax).toFloat().coerceIn(0f, 1f)
                        bottomY - (normalizedY * drawableH)
                    }
                    Offset(x = x, y = y)
                }

                // Subtle bottom axis baseline
                drawLine(
                    color = outlineVariant.copy(alpha = 0.55f),
                    start = Offset(horizontalPad, bottomY),
                    end = Offset(w - horizontalPad, bottomY),
                    strokeWidth = 1.dp.toPx(),
                )

                // Dashed Ø reference line (pill label drawn after curve for guaranteed legibility)
                val avgY = if (avgVal != null && avgVal.isFinite()) {
                    if (isFlatZero) {
                        bottomY - drawableH * 0.15f
                    } else {
                        val normAvg = (avgVal / yMax).toFloat().coerceIn(0f, 1f)
                        bottomY - (normAvg * drawableH)
                    }
                } else {
                    null
                }
                if (avgY != null) {
                    drawLine(
                        color = onSurfaceVariant.copy(alpha = 0.50f),
                        start = Offset(horizontalPad, avgY),
                        end = Offset(w - horizontalPad, avgY),
                        strokeWidth = 1.1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
                    )
                }

                // Smooth overshoot-free horizontal-tangent cubic Bézier path
                val linePath = Path().apply {
                    moveTo(vertexPoints.first().x, vertexPoints.first().y)
                    for (i in 0 until vertexPoints.lastIndex) {
                        val p0 = vertexPoints[i]
                        val p1 = vertexPoints[i + 1]
                        val midX = (p0.x + p1.x) * 0.5f
                        cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                    }
                }

                val fillPath = Path().apply {
                    addPath(linePath)
                    lineTo(vertexPoints.last().x, bottomY)
                    lineTo(vertexPoints.first().x, bottomY)
                    close()
                }

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            pair.chartAccent.copy(alpha = if (isDarkSurface) 0.28f else 0.20f),
                            pair.chartAccent.copy(alpha = 0f),
                        ),
                        startY = topPad,
                        endY = bottomY,
                    ),
                )

                drawPath(
                    path = linePath,
                    color = pair.chartAccent,
                    style = Stroke(
                        width = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )

                // Exact markers on the drawn cubic Bézier curve at real reading dates
                val vertexYs = vertexPoints.map { it.y }
                val markerOuterR = 4.4.dp.toPx()
                val markerInnerR = 2.8.dp.toPx()
                for (marker in chart.readingMarkers) {
                    val mx = horizontalPad + marker.curvePosition * stepX
                    val my = BuildMeterDetailInsightsUseCase.evaluateHorizontalBezierY(
                        curvePosition = marker.curvePosition,
                        yValues = vertexYs,
                    )
                    val center = Offset(mx, my)
                    drawCircle(color = surfaceColor, radius = markerOuterR, center = center)
                    drawCircle(color = pair.chartAccent, radius = markerInnerR, center = center)
                }

                // Collision-free Ø reference pill placed on the clearer edge above/below the dashed line
                if (avgY != null && avgShortLabel != null) {
                    val measured = textMeasurer.measure(text = avgShortLabel, style = avgLabelStyle)
                    val pillPadH = 5.dp.toPx()
                    val pillPadV = 1.5.dp.toPx()
                    val pillW = measured.size.width + pillPadH * 2f
                    val pillH = measured.size.height + pillPadV * 2f

                    val leftClearance = minOf(
                        kotlin.math.abs(avgY - vertexPoints.first().y),
                        kotlin.math.abs(avgY - vertexPoints[1.coerceAtMost(vertexPoints.lastIndex)].y),
                    )
                    val rightClearance = minOf(
                        kotlin.math.abs(avgY - vertexPoints.last().y),
                        kotlin.math.abs(avgY - vertexPoints[(vertexPoints.lastIndex - 1).coerceAtLeast(0)].y),
                    )
                    val placeRight = rightClearance >= leftClearance
                    val pillX = if (placeRight) {
                        (w - horizontalPad - pillW).coerceAtLeast(horizontalPad)
                    } else {
                        horizontalPad
                    }
                    val edgeCurveY = if (placeRight) vertexPoints.last().y else vertexPoints.first().y
                    val preferAbove = edgeCurveY >= avgY
                    val candidateAbove = avgY - pillH - 3.dp.toPx()
                    val candidateBelow = avgY + 3.dp.toPx()
                    val pillY = when {
                        preferAbove && candidateAbove >= 0f -> candidateAbove
                        !preferAbove && candidateBelow + pillH <= bottomY -> candidateBelow
                        candidateAbove >= 0f -> candidateAbove
                        else -> candidateBelow.coerceAtMost((bottomY - pillH).coerceAtLeast(0f))
                    }

                    drawRoundRect(
                        color = surfaceColor.copy(alpha = 0.92f),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    )
                    drawRoundRect(
                        color = outlineVariant.copy(alpha = 0.55f),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                        style = Stroke(width = 0.75.dp.toPx()),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(pillX + pillPadH, pillY + pillPadV),
                    )
                }

                // Active tap/drag selection indicator
                if (activeSelectedIndex != null) {
                    val focusPoint = vertexPoints[activeSelectedIndex]
                    drawLine(
                        color = pair.chartAccent.copy(alpha = 0.42f),
                        start = Offset(focusPoint.x, topPad * 0.5f),
                        end = Offset(focusPoint.x, bottomY),
                        strokeWidth = 1.2.dp.toPx(),
                    )
                    drawCircle(
                        color = pair.chartAccent.copy(alpha = 0.22f),
                        radius = 9.5.dp.toPx(),
                        center = focusPoint,
                    )
                    drawCircle(
                        color = surfaceColor,
                        radius = 5.5.dp.toPx(),
                        center = focusPoint,
                    )
                    drawCircle(
                        color = pair.chartAccent,
                        radius = 3.8.dp.toPx(),
                        center = focusPoint,
                    )
                }
            }

            // Month X-axis labels aligned below the curve (collision-free on 2..12 months)
            DetailChartMonthAxisRow(
                months = chart.points.map { it.yearMonth },
                selectedIndex = activeSelectedIndex,
                accentColor = pair.accent,
                locale = activeLocale,
            )
        }
    }
}

@Composable
private fun DetailChartMonthAxisRow(
    months: List<YearMonth>,
    selectedIndex: Int?,
    accentColor: Color,
    locale: Locale,
) {
    val count = months.size
    if (count < 2) return

    val textMeasurer = rememberTextMeasurer()
    val defaultStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    ).withTabularNumerals()
    val selectedStyle = defaultStyle.copy(
        fontWeight = FontWeight.SemiBold,
        color = accentColor,
    )

    val visibleIndices = remember(count) {
        if (count <= 7) {
            (0 until count).toList()
        } else {
            buildList {
                var i = 0
                while (i < count) {
                    if (i == count - 2 && count % 2 == 0) {
                        add(count - 1)
                        break
                    }
                    add(i)
                    i += 2
                }
                if (lastOrNull() != count - 1) {
                    add(count - 1)
                }
            }
        }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp),
    ) {
        val w = size.width
        if (w <= 0f) return@Canvas
        val horizontalPad = 12.dp.toPx().coerceAtMost(w * 0.12f)
        val drawableW = (w - horizontalPad * 2f).coerceAtLeast(1f)
        val stepX = drawableW / (count - 1).toFloat()

        for (idx in visibleIndices) {
            val label = GermanNumberFormat.formatMonthShort(months[idx], locale)
            val style = if (idx == selectedIndex) selectedStyle else defaultStyle
            val measured = textMeasurer.measure(text = label, style = style)
            val centerX = horizontalPad + idx * stepX
            val leftX = (centerX - measured.size.width * 0.5f)
                .coerceIn(0f, (w - measured.size.width).coerceAtLeast(0f))
            drawText(
                textLayoutResult = measured,
                topLeft = Offset(leftX, 0f),
            )
        }
    }
}

/**
 * 12-month reading activity strip (`J F M A M J J A S O N D`) with optional multi-year chips,
 * overflow-safe vertical letter + counter/dot tiles, tap-to-filter history, and rhythm line.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingActivityStripCard(
    medium: UtilityMedium,
    strip: ReadingActivityStripData,
    selectedMonthFilter: YearMonth?,
    onSelectYear: (Int) -> Unit,
    onToggleMonth: (YearMonth) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(medium)
    val activeLocale = LocalResources.current.activeLocale()
    val selectedContentColor = if (pair.accent.luminance() > 0.30f) DarkBackground else LightSurface

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val inlineYearChips = strip.availableYears.size in 2..3
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.meter_detail_activity_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (strip.availableYears.size == 1) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Text(
                            text = strip.selectedYear.toString(),
                            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                } else if (inlineYearChips) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        strip.availableYears.forEach { year ->
                            val isYearSelected = year == strip.selectedYear
                            val yearCd = stringResource(R.string.meter_detail_activity_year_cd, year)
                            // M3 FilterChip preserves the 48.dp minimum interactive touch target automatically
                            FilterChip(
                                selected = isYearSelected,
                                onClick = { onSelectYear(year) },
                                modifier = Modifier.semantics { contentDescription = yearCd },
                                label = {
                                    Text(
                                        text = year.toString(),
                                        style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            // Multi-year scrollable filter chips when readings span > 3 years
            if (strip.availableYears.size > 3) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = strip.availableYears, key = { it }) { year ->
                        val isYearSelected = year == strip.selectedYear
                        val yearCd = stringResource(R.string.meter_detail_activity_year_cd, year)
                        FilterChip(
                            selected = isYearSelected,
                            onClick = { onSelectYear(year) },
                            modifier = Modifier.semantics { contentDescription = yearCd },
                            label = {
                                Text(
                                    text = year.toString(),
                                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                        )
                    }
                }
            }

            // 12 overflow-safe vertical-stack tiles (J F M A M J J A S O N D)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                strip.months.forEach { cell ->
                    val isSelected = selectedMonthFilter == cell.yearMonth
                    val narrowLetter = GermanNumberFormat.formatNarrowMonth(cell.yearMonth, activeLocale)
                    val fullMonthName = GermanNumberFormat.formatYearMonthFull(cell.yearMonth, activeLocale)
                    val tileCd = when {
                        isSelected -> stringResource(R.string.meter_detail_activity_month_selected_cd, fullMonthName)
                        !cell.hasReadings -> stringResource(R.string.meter_detail_activity_month_empty_cd, fullMonthName)
                        cell.readingCount == 1 -> stringResource(R.string.meter_detail_activity_month_one_cd, fullMonthName)
                        else -> stringResource(
                            R.string.meter_detail_activity_month_many_cd,
                            fullMonthName,
                            cell.readingCount,
                        )
                    }

                    val tileBg = when {
                        isSelected -> pair.accent
                        cell.hasReadings -> pair.container
                        else -> MaterialTheme.colorScheme.surfaceContainer
                    }
                    val tileBorder = when {
                        isSelected -> null
                        cell.hasReadings -> BorderStroke(1.dp, pair.accent.copy(alpha = 0.42f))
                        else -> null
                    }
                    val tileContentColor = when {
                        isSelected -> selectedContentColor
                        cell.hasReadings -> pair.accent
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.60f)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .then(
                                if (cell.hasReadings) {
                                    Modifier.clickable(
                                        role = Role.Button,
                                        onClick = { onToggleMonth(cell.yearMonth) },
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .semantics { contentDescription = tileCd },
                        contentAlignment = Alignment.Center,
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            shape = RoundedCornerShape(8.dp),
                            color = tileBg,
                            border = tileBorder,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = narrowLetter,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.sp,
                                        lineHeight = 13.sp,
                                        fontWeight = if (cell.hasReadings) FontWeight.SemiBold else FontWeight.Normal,
                                    ).withTabularNumerals(),
                                    color = tileContentColor,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Box(
                                    modifier = Modifier.height(12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    when {
                                        cell.readingCount >= 2 -> {
                                            Text(
                                                text = if (cell.readingCount > 9) "9+" else cell.readingCount.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 9.sp,
                                                    lineHeight = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                ).withTabularNumerals(),
                                                color = tileContentColor,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                        cell.readingCount == 1 -> {
                                            Box(
                                                modifier = Modifier
                                                    .size(4.dp)
                                                    .clip(CircleShape)
                                                    .background(tileContentColor),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Reading rhythm summary line
            ReadingRhythmSummaryLine(rhythm = strip.rhythm)
        }
    }
}

@Composable
private fun ReadingRhythmSummaryLine(
    rhythm: ReadingRhythmSummary,
) {
    val countText = if (rhythm.totalReadingEvents == 1) {
        stringResource(R.string.meter_detail_rhythm_count_one)
    } else {
        stringResource(R.string.meter_detail_rhythm_count_many, rhythm.totalReadingEvents)
    }
    val lastText = rhythm.daysSinceLastReading?.let { days ->
        when (days) {
            0L -> stringResource(R.string.meter_detail_rhythm_last_today)
            1L -> stringResource(R.string.meter_detail_rhythm_last_yesterday)
            else -> stringResource(R.string.meter_detail_rhythm_last_days, days)
        }
    }
    val intervalText = rhythm.averageIntervalDays?.takeIf { it > 0 }?.let { avgDays ->
        if (avgDays == 1) {
            stringResource(R.string.meter_detail_rhythm_interval_one)
        } else {
            stringResource(R.string.meter_detail_rhythm_interval_many, avgDays)
        }
    }
    val parts = listOfNotNull(countText, lastText, intervalText)
    Text(
        text = parts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * History section header with optional active month filter reset chip (`>= 48.dp`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingHistorySectionHeader(
    visibleCount: Int,
    activeMonthFilter: YearMonth?,
    onClearMonthFilter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeLocale = LocalResources.current.activeLocale()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.meter_detail_history_header, visibleCount),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (activeMonthFilter != null) {
            val label = GermanNumberFormat.formatYearMonthFull(activeMonthFilter, activeLocale)
            val clearCd = stringResource(R.string.meter_detail_filter_clear_cd, label)
            FilterChip(
                selected = true,
                onClick = onClearMonthFilter,
                modifier = Modifier.semantics { contentDescription = clearCd },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                trailingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
        }
    }
}

/**
 * Compact month group header inside the reading timeline (`Dezember 2026`, `Oktober 2026`, …).
 */
@Composable
internal fun ReadingTimelineMonthHeader(
    yearMonth: YearMonth,
    entryCount: Int,
    modifier: Modifier = Modifier,
) {
    val activeLocale = LocalResources.current.activeLocale()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = GermanNumberFormat.formatYearMonthFull(yearMonth, activeLocale),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (entryCount >= 2) {
            Text(
                text = stringResource(R.string.meter_detail_timeline_month_count_many, entryCount),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
            )
        }
    }
}

/**
 * Subtle dashed rail gap hint rendered between month groups when reading intervals exceed 30 days.
 */
@Composable
internal fun ReadingTimelineGapRow(
    gapDays: Long,
    modifier: Modifier = Modifier,
) {
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(26.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight(),
        ) {
            val centerX = size.width * 0.5f
            drawLine(
                color = outlineColor.copy(alpha = 0.75f),
                start = Offset(centerX, 0f),
                end = Offset(centerX, size.height),
                strokeWidth = 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f),
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Text(
                text = stringResource(R.string.meter_detail_timeline_gap_days, gapDays),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/**
 * Compact visual timeline row (~78–92.dp high) with left semantic rail, reading + delta + Ø/day,
 * slim horizontal intensity bar, trailing photo icon badge (if photo exists), and overflow menu.
 */
@Composable
internal fun ReadingTimelineRowCard(
    row: TimelineReadingRow,
    showRegisterBadge: Boolean,
    isFirstInTimeline: Boolean,
    isLastInTimeline: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onViewPhoto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = row.item
    val reading = item.reading
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(item.register.medium)
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val surfaceColor = MaterialTheme.colorScheme.surface
    val trackColor = MaterialTheme.colorScheme.surfaceContainer
    val perDaySuffix = stringResource(R.string.unit_per_day)
    val isSpecialEvent = reading.kind != ReadingKind.REGULAR
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        // Left vertical timeline rail + semantic reading dot
        Canvas(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight(),
        ) {
            val centerX = size.width * 0.5f
            val dotY = 22.dp.toPx().coerceAtMost(size.height * 0.5f)
            val lineWidth = 1.5.dp.toPx()

            if (!isFirstInTimeline) {
                drawLine(
                    color = outlineColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, dotY),
                    strokeWidth = lineWidth,
                )
            }
            if (!isLastInTimeline) {
                drawLine(
                    color = outlineColor,
                    start = Offset(centerX, dotY),
                    end = Offset(centerX, size.height),
                    strokeWidth = lineWidth,
                )
            }

            if (isSpecialEvent) {
                drawCircle(
                    color = surfaceColor,
                    radius = 4.5.dp.toPx(),
                    center = Offset(centerX, dotY),
                )
                drawCircle(
                    color = pair.chartAccent,
                    radius = 4.5.dp.toPx(),
                    center = Offset(centerX, dotY),
                    style = Stroke(width = 2.dp.toPx()),
                )
            } else {
                drawCircle(
                    color = surfaceColor,
                    radius = 5.dp.toPx(),
                    center = Offset(centerX, dotY),
                )
                drawCircle(
                    color = pair.chartAccent,
                    radius = 3.5.dp.toPx(),
                    center = Offset(centerX, dotY),
                )
            }
        }

        Spacer(modifier = Modifier.width(6.dp))

        // Compact reading card (tap card = edit; trailing photo badge + overflow menu)
        Surface(
            onClick = onEdit,
            modifier = Modifier
                .weight(1f)
                .padding(bottom = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = surfaceColor,
            border = BorderStroke(1.dp, outlineColor),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    // Line 1: Date + optional register pill + compact status indicators
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = GermanNumberFormat.formatDate(reading.readingDate),
                            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                        if (showRegisterBadge) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = pair.container,
                            ) {
                                Text(
                                    text = item.register.obisCode
                                        ?: stringResource(item.register.role.shortLabelRes()),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp)
                                        .withTabularNumerals(),
                                    color = pair.accent,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                        if (reading.reportedToProvider) {
                            Icon(
                                imageVector = Icons.Rounded.Verified,
                                contentDescription = stringResource(R.string.meter_detail_badge_reported),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        val kindLabel = when (reading.kind) {
                            ReadingKind.INITIAL -> stringResource(R.string.meter_detail_kind_initial)
                            ReadingKind.REPLACEMENT_CLOSING -> stringResource(R.string.meter_detail_kind_closing)
                            ReadingKind.REPLACEMENT_OPENING -> stringResource(R.string.meter_detail_kind_opening)
                            ReadingKind.REGULAR -> null
                        }
                        val tagText = kindLabel ?: if (reading.isRollover) {
                            stringResource(R.string.meter_detail_badge_rollover)
                        } else {
                            null
                        }
                        if (tagText != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = trackColor,
                            ) {
                                Text(
                                    text = tagText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }

                    // Line 2: Prominent reading value
                    Text(
                        text = GermanNumberFormat.formatReading(reading.value, item.register.unit),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            .withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    // Line 3: Delta · Ø/day · compact days
                    if (item.deltaFromPrevious != null) {
                        val metricsParts = buildList {
                            item.dailyAverage?.let { avg ->
                                add(GermanNumberFormat.formatDailyAverage(avg, item.register.unit, perDaySuffix))
                            }
                            item.daysFromPrevious?.takeIf { it > 0L }?.let { days ->
                                add(stringResource(R.string.meter_detail_timeline_days_short, days))
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = GermanNumberFormat.formatDelta(item.deltaFromPrevious, item.register.unit),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                    .withTabularNumerals(),
                                color = pair.accent,
                                maxLines = 1,
                                softWrap = false,
                            )
                            if (metricsParts.isNotEmpty()) {
                                Text(
                                    text = "· ${metricsParts.joinToString(" · ")}",
                                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Line 4: Slim horizontal intensity bar (relative Ø/day vs meter peak)
                    row.intensityFraction?.let { fraction ->
                        val percent = (fraction * 100f).roundToInt().coerceIn(0, 100)
                        val barCd = stringResource(R.string.meter_detail_timeline_intensity_cd, percent)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp)
                                .height(4.dp)
                                .semantics { contentDescription = barCd },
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
                            val clamped = fraction.coerceIn(0f, 1f)
                            if (clamped > 0f) {
                                val fillW = (w * clamped).coerceAtLeast(h.coerceAtMost(w))
                                drawRoundRect(
                                    color = pair.chartAccent,
                                    topLeft = Offset.Zero,
                                    size = Size(fillW, h),
                                    cornerRadius = radius,
                                )
                            }
                        }
                    }

                    // Optional Line 5: Compact 1-line note preview
                    if (!reading.note.isNullOrBlank()) {
                        Text(
                            text = reading.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Trailing compact photo badge (only if photo exists) + overflow menu (both >= 48.dp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!reading.photoPath.isNullOrBlank()) {
                        IconButton(
                            onClick = onViewPhoto,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.size(32.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PhotoCamera,
                                        contentDescription = stringResource(R.string.photo_viewer_open_cd),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.meter_detail_timeline_more_cd),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.meter_detail_timeline_edit_action)) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onEdit()
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.meter_detail_timeline_delete_action),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onDelete()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
