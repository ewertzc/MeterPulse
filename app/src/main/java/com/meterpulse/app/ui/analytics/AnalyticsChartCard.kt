package com.meterpulse.app.ui.analytics

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.meterpulse.app.R
import com.meterpulse.app.domain.analytics.AnalyticsBucketPoint
import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsSnapshot
import com.meterpulse.app.domain.analytics.PvBalanceSummary
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.Axis
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisGuidelineComponent
import com.patrykandpatrick.vico.compose.cartesian.axis.rememberAxisLabelComponent
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnModel
import com.patrykandpatrick.vico.compose.cartesian.data.lineModel
import com.patrykandpatrick.vico.compose.cartesian.layer.CartesianLayerPadding
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.marker.DefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.marker.rememberDefaultCartesianMarker
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoScrollState
import com.patrykandpatrick.vico.compose.cartesian.rememberVicoZoomState
import com.patrykandpatrick.vico.compose.cartesian.Zoom
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.Insets
import com.patrykandpatrick.vico.compose.common.MarkerCornerBasedShape
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.common.component.rememberShapeComponent
import com.patrykandpatrick.vico.compose.common.component.rememberTextComponent
import com.patrykandpatrick.vico.compose.common.data.ExtraStore
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.roundToInt

private val PrimaryBottomAxisLabelsKey = ExtraStore.Key<List<String>>()
private val PvBottomAxisLabelsKey = ExtraStore.Key<List<String>>()
internal const val ANALYTICS_AXIS_LABEL_FALLBACK = "–"

internal fun resolveBottomAxisLabel(
    labels: List<String>?,
    x: Double,
): String {
    if (labels.isNullOrEmpty() || !x.isFinite()) return ANALYTICS_AXIS_LABEL_FALLBACK
    val index = x.roundToInt()
    val direct = labels.getOrNull(index)?.trim()
    if (!direct.isNullOrEmpty()) return direct
    val clamped = labels[index.coerceIn(0, labels.lastIndex)].trim()
    if (clamped.isNotEmpty()) return clamped
    return labels.firstOrNull { it.isNotBlank() }?.trim() ?: ANALYTICS_AXIS_LABEL_FALLBACK
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PrimaryAnalyticsChartCard(
    snapshot: AnalyticsSnapshot,
    overlayMode: AnalyticsOverlayMode,
    onSelectGranularity: (AnalyticsGranularity) -> Unit,
    onToggleOverlay: (AnalyticsOverlayMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val primaryAccent = snapshot.selectedMedium?.let { semantic.forMedium(it).chartAccent }
        ?: MaterialTheme.colorScheme.primary
    val secondaryBarAccent = primaryAccent.copy(alpha = 0.50f)
    val priorYearLineColor = MaterialTheme.colorScheme.onSurfaceVariant
    val dailyAvgLineColor = MaterialTheme.colorScheme.tertiary

    val buckets = snapshot.buckets
    val priorPoints = remember(buckets) {
        buckets.mapNotNull { b -> b.priorYearValue?.let { b.index to it.toDouble() } }
    }
    val dailyPoints = remember(buckets) {
        buckets.mapNotNull { b ->
            if (b.hasMeasuredData && b.dailyAverage != null) b.index to b.dailyAverage.toDouble() else null
        }
    }

    val isYearly = snapshot.granularity == AnalyticsGranularity.YEARLY
    val showPriorYearLine = !isYearly && overlayMode == AnalyticsOverlayMode.PRIOR_YEAR && priorPoints.isNotEmpty()
    val showDailyAvgLine = overlayMode == AnalyticsOverlayMode.DAILY_AVERAGE && dailyPoints.isNotEmpty()
    val hasLineOverlay = showPriorYearLine || showDailyAvgLine

    val resources = LocalResources.current
    val activeLocale = resources.activeLocale()
    val axisLabels = remember(buckets, activeLocale) {
        buckets.map { GermanNumberFormat.formatBucketAxisLabel(it.key, activeLocale) }
    }
    val unitHeaderText = when {
        snapshot.isBalconySolarScope && snapshot.usesCurrencyPrimary ->
            stringResource(R.string.chart_header_savings)
        snapshot.isBalconySolarScope && snapshot.primaryUnit != null ->
            stringResource(R.string.chart_header_generation, snapshot.primaryUnit.symbol)
        snapshot.usesCurrencyPrimary -> stringResource(R.string.chart_header_net_costs)
        snapshot.primaryUnit != null && snapshot.secondaryUnit != null ->
            stringResource(R.string.chart_header_usage_dual, snapshot.primaryUnit.symbol, snapshot.secondaryUnit.symbol)
        snapshot.primaryUnit != null -> stringResource(R.string.chart_header_usage, snapshot.primaryUnit.symbol)
        else -> stringResource(R.string.chart_header_trend)
    }

    val granularityLabel = stringResource(snapshot.granularity.labelRes())
    val fallbackScopeName = stringResource(R.string.tab_analytics)
    val chartContentDescription = buildString {
        append(snapshot.selectedSupplyPointName ?: fallbackScopeName)
        append(", ")
        append(unitHeaderText)
        append(", ")
        append(granularityLabel)
        snapshot.kpis?.let { kpis ->
            append(", ")
            append(formatPrimaryValue(kpis.totalValue, snapshot.usesCurrencyPrimary, snapshot.primaryUnit))
        }
    }

    MeterPulseCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = unitHeaderText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.chart_scrub_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showDailyAvgLine) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = if (snapshot.usesCurrencyPrimary) {
                            stringResource(R.string.chart_right_axis_eur)
                        } else {
                            stringResource(R.string.chart_right_axis_unit, snapshot.primaryUnit?.symbol ?: "")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = dailyAvgLineColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // Compact single-line granularity control integrated right in the chart header
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth(),
        ) {
            AnalyticsGranularity.entries.forEachIndexed { index, option ->
                val selected = snapshot.granularity == option
                SegmentedButton(
                    selected = selected,
                    onClick = { onSelectGranularity(option) },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = AnalyticsGranularity.entries.size,
                    ),
                    icon = {},
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    label = {
                        Text(
                            text = stringResource(option.labelRes()),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        // Key ensures Vico's CartesianChartModelProducer layer count and zoom always match current granularity/layers.
        val chartStructureKey = listOf(
            hasLineOverlay,
            showDailyAvgLine,
            snapshot.isDualTariffSplit,
            snapshot.granularity,
        )

        ProvideVicoTheme(rememberM3VicoTheme()) {
            key(chartStructureKey) {
                val modelProducer = remember { CartesianChartModelProducer() }

                LaunchedEffect(
                    buckets,
                    axisLabels,
                    activeLocale,
                    showPriorYearLine,
                    showDailyAvgLine,
                    snapshot.isDualTariffSplit,
                ) {
                    if (buckets.isNotEmpty()) {
                        modelProducer.runTransaction {
                            columnModel {
                                if (snapshot.isDualTariffSplit) {
                                    series(buckets.map { (it.htValue ?: BigDecimal.ZERO).toDouble() })
                                    series(buckets.map { (it.ntValue ?: BigDecimal.ZERO).toDouble() })
                                } else {
                                    series(buckets.map { (it.primaryValue ?: BigDecimal.ZERO).toDouble() })
                                }
                            }
                            if (showPriorYearLine) {
                                lineModel {
                                    series(
                                        x = priorPoints.map { it.first },
                                        y = priorPoints.map { it.second },
                                    )
                                }
                            } else if (showDailyAvgLine) {
                                lineModel {
                                    series(
                                        x = dailyPoints.map { it.first },
                                        y = dailyPoints.map { it.second },
                                    )
                                }
                            }
                            extras { extraStore ->
                                extraStore[PrimaryBottomAxisLabelsKey] = axisLabels
                            }
                        }
                    }
                }

                val axisTextStyle = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                )
                val endAxisTextStyle = MaterialTheme.typography.labelSmall.copy(
                    color = dailyAvgLineColor,
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                )

                val axisLabel = rememberAxisLabelComponent(style = axisTextStyle)
                val endAxisLabel = rememberAxisLabelComponent(style = endAxisTextStyle)
                val guideline = rememberAxisGuidelineComponent(
                    fill = Fill(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.70f)),
                )

                val columnThickness = when {
                    buckets.size <= 1 -> 36.dp
                    buckets.size <= 2 -> 34.dp
                    buckets.size <= 4 -> 26.dp
                    buckets.size <= 8 -> 18.dp
                    else -> 12.dp
                }
                val columnSpacing = when {
                    buckets.size <= 1 -> 110.dp
                    buckets.size <= 2 -> 120.dp
                    buckets.size <= 4 -> 48.dp
                    else -> 16.dp
                }
                val chartLayerPadding = when {
                    buckets.size <= 1 -> CartesianLayerPadding(
                        unscalableStart = 110.dp,
                        unscalableEnd = 110.dp,
                    )
                    buckets.size <= 2 -> CartesianLayerPadding(
                        unscalableStart = 56.dp,
                        unscalableEnd = 56.dp,
                    )
                    buckets.size <= 4 -> CartesianLayerPadding(
                        unscalableStart = 18.dp,
                        unscalableEnd = 18.dp,
                    )
                    else -> CartesianLayerPadding()
                }
                val targetZoom = when {
                    buckets.size <= 2 -> Zoom.min(Zoom.fixed(1.05f), Zoom.Content)
                    buckets.size <= 4 -> Zoom.min(Zoom.fixed(1.1f), Zoom.Content)
                    else -> Zoom.Content
                }

                val primaryColumn = rememberLineComponent(
                    fill = Fill(primaryAccent),
                    thickness = columnThickness,
                    shape = if (snapshot.isDualTariffSplit) {
                        RoundedCornerShape(2.dp)
                    } else {
                        RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
                    },
                )
                val secondaryColumn = rememberLineComponent(
                    fill = Fill(secondaryBarAccent),
                    thickness = columnThickness,
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp),
                )

                val columnLayer = rememberColumnCartesianLayer(
                    columnProvider = if (snapshot.isDualTariffSplit) {
                        ColumnCartesianLayer.ColumnProvider.series(primaryColumn, secondaryColumn)
                    } else {
                        ColumnCartesianLayer.ColumnProvider.series(primaryColumn)
                    },
                    groupSpacing = columnSpacing,
                    stackKeyProvider = if (snapshot.isDualTariffSplit) {
                        ColumnCartesianLayer.StackKeyProvider.Stacked
                    } else {
                        ColumnCartesianLayer.StackKeyProvider.Grouped
                    },
                    verticalAxisPosition = Axis.Position.Vertical.Start,
                )

                val overlayLineLayer = if (hasLineOverlay) {
                    val lineColor = if (showDailyAvgLine) dailyAvgLineColor else priorYearLineColor
                    val pointComponent = rememberShapeComponent(
                        fill = Fill(lineColor),
                        shape = CircleShape,
                        strokeFill = Fill(MaterialTheme.colorScheme.surface),
                        strokeThickness = 1.5.dp,
                    )
                    val lineSpec = LineCartesianLayer.rememberLine(
                        fill = LineCartesianLayer.LineFill.single(Fill(lineColor)),
                        stroke = if (showPriorYearLine) {
                            LineCartesianLayer.LineStroke.Dashed(
                                thickness = 2.dp,
                                dashLength = 6.dp,
                                gapLength = 4.dp,
                            )
                        } else {
                            LineCartesianLayer.LineStroke.Continuous(thickness = 2.5.dp)
                        },
                        pointProvider = LineCartesianLayer.PointProvider.single(
                            LineCartesianLayer.Point(component = pointComponent, size = 7.dp),
                        ),
                    )
                    rememberLineCartesianLayer(
                        lineProvider = LineCartesianLayer.LineProvider.series(lineSpec),
                        // Prior year shares Start Y-axis; Ø/Tag uses dedicated right End Y-axis!
                        verticalAxisPosition = if (showDailyAvgLine) {
                            Axis.Position.Vertical.End
                        } else {
                            Axis.Position.Vertical.Start
                        },
                    )
                } else {
                    null
                }

                val startAxisFormatter = remember(snapshot.usesCurrencyPrimary) {
                    CartesianValueFormatter { _, value, _ ->
                        GermanNumberFormat.formatCompactAxisValue(
                            value = value,
                            isCurrency = snapshot.usesCurrencyPrimary,
                        )
                    }
                }
                val endAxisFormatter = remember(snapshot.usesCurrencyPrimary) {
                    CartesianValueFormatter { _, value, _ ->
                        GermanNumberFormat.formatCompactAxisValue(
                            value = value,
                            isCurrency = snapshot.usesCurrencyPrimary,
                        )
                    }
                }
                val bottomAxisFormatter = remember {
                    CartesianValueFormatter { context, value, _ ->
                        resolveBottomAxisLabel(
                            labels = context.model.extraStore.getOrNull(PrimaryBottomAxisLabelsKey),
                            x = value,
                        )
                    }
                }

                val xSpacing = if (buckets.size >= 10) 2 else 1
                val bottomItemPlacer = remember(xSpacing) {
                    HorizontalAxis.ItemPlacer.aligned(
                        spacing = { xSpacing },
                        addExtremeLabelPadding = true,
                    )
                }
                val startItemPlacer = remember {
                    VerticalAxis.ItemPlacer.count(count = { 5 })
                }

                val marker = rememberAnalyticsMarker(
                    formatter = remember(resources, activeLocale, buckets, snapshot.usesCurrencyPrimary, snapshot.isBalconySolarScope, snapshot.primaryUnit, snapshot.secondaryUnit, snapshot.isDualTariffSplit, overlayMode) {
                        DefaultCartesianMarker.ValueFormatter { _, targets ->
                            val xIdx = targets.firstOrNull()?.x?.roundToInt()
                            val bucket = xIdx?.let { buckets.getOrNull(it) }
                            if (bucket != null) {
                                formatPrimaryBucketTooltip(
                                    resources = resources,
                                    locale = activeLocale,
                                    bucket = bucket,
                                    usesCurrency = snapshot.usesCurrencyPrimary,
                                    isBalconySolar = snapshot.isBalconySolarScope,
                                    primaryUnit = snapshot.primaryUnit,
                                    secondaryUnit = snapshot.secondaryUnit,
                                    isDualTariff = snapshot.isDualTariffSplit,
                                    overlayMode = overlayMode,
                                )
                            } else {
                                ""
                            }
                        }
                    },
                )

                val startAxis = VerticalAxis.rememberStart(
                    label = axisLabel,
                    valueFormatter = startAxisFormatter,
                    guideline = guideline,
                    itemPlacer = startItemPlacer,
                )
                val endAxis = if (showDailyAvgLine) {
                    VerticalAxis.rememberEnd(
                        label = endAxisLabel,
                        valueFormatter = endAxisFormatter,
                        guideline = null,
                        itemPlacer = startItemPlacer,
                    )
                } else {
                    null
                }
                val bottomAxis = HorizontalAxis.rememberBottom(
                    label = axisLabel,
                    valueFormatter = bottomAxisFormatter,
                    guideline = null,
                    itemPlacer = bottomItemPlacer,
                )

                val chart = if (overlayLineLayer != null) {
                    rememberCartesianChart(
                        columnLayer,
                        overlayLineLayer,
                        startAxis = startAxis,
                        endAxis = endAxis,
                        bottomAxis = bottomAxis,
                        marker = marker,
                        layerPadding = { chartLayerPadding },
                    )
                } else {
                    rememberCartesianChart(
                        columnLayer,
                        startAxis = startAxis,
                        bottomAxis = bottomAxis,
                        marker = marker,
                        layerPadding = { chartLayerPadding },
                    )
                }

                val scrollState = rememberVicoScrollState(scrollEnabled = false)
                val zoomState = rememberVicoZoomState(
                    zoomEnabled = false,
                    // Both initialZoom and minZoom must be capped so Vico never magnifies 1–2 yearly bars.
                    initialZoom = targetZoom,
                    minZoom = targetZoom,
                )

                CartesianChartHost(
                    chart = chart,
                    modelProducer = modelProducer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .semantics { contentDescription = chartContentDescription },
                    scrollState = scrollState,
                    zoomState = zoomState,
                )
            }
        }

        // Sleek grouped chart footer: compact legend + slim native M3 FilterChips (48.dp touch target preserved)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (snapshot.isDualTariffSplit) {
                    ChartLegendItem(color = primaryAccent, label = "HT (1.8.1)")
                    ChartLegendItem(color = secondaryBarAccent, label = "NT (1.8.2)")
                } else {
                    ChartLegendItem(
                        color = primaryAccent,
                        label = when {
                            snapshot.isBalconySolarScope && snapshot.usesCurrencyPrimary ->
                                stringResource(R.string.chart_header_savings)
                            snapshot.usesCurrencyPrimary ->
                                stringResource(R.string.chart_header_net_costs)
                            else ->
                                snapshot.selectedSupplyPointName ?: stringResource(R.string.analytics_metric_consumption)
                        },
                    )
                }
                if (showPriorYearLine) {
                    ChartLegendItem(color = priorYearLineColor, label = stringResource(R.string.chart_legend_prior_year), isLine = true)
                }
                if (showDailyAvgLine) {
                    ChartLegendItem(color = dailyAvgLineColor, label = stringResource(R.string.chart_legend_daily_avg), isLine = true)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (!isYearly) {
                    FilterChip(
                        selected = overlayMode == AnalyticsOverlayMode.PRIOR_YEAR,
                        onClick = { onToggleOverlay(AnalyticsOverlayMode.PRIOR_YEAR) },
                        label = {
                            Text(
                                text = stringResource(R.string.chart_overlay_prior_year),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        leadingIcon = if (overlayMode == AnalyticsOverlayMode.PRIOR_YEAR) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                FilterChip(
                    selected = overlayMode == AnalyticsOverlayMode.DAILY_AVERAGE,
                    onClick = { onToggleOverlay(AnalyticsOverlayMode.DAILY_AVERAGE) },
                    label = {
                        Text(
                            text = stringResource(R.string.chart_overlay_daily_avg),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    leadingIcon = if (overlayMode == AnalyticsOverlayMode.DAILY_AVERAGE) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }

        if (!isYearly && overlayMode == AnalyticsOverlayMode.PRIOR_YEAR && !snapshot.hasPriorYearData) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = stringResource(R.string.plausibility_severity_info),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.chart_no_prior_year_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PvBalanceChartCard(
    pvBalance: PvBalanceSummary,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val activeLocale = resources.activeLocale()
    val semantic = MeterPulseThemeTokens.semanticColors
    val importColor = semantic.electricity.chartAccent
    val feedInColor = semantic.pvFeedIn.chartAccent
    val importTextColor = semantic.electricity.accent
    val feedInTextColor = semantic.pvFeedIn.accent
    val buckets = pvBalance.buckets
    val pvAxisLabels = remember(buckets, activeLocale) {
        buckets.map { GermanNumberFormat.formatBucketAxisLabel(it.key, activeLocale) }
    }
    val pvChartCd = stringResource(R.string.chart_pv_cd)

    MeterPulseCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(
                    if (pvBalance.isBidirectional) R.string.chart_pv_title_bi else R.string.chart_pv_title_only,
                ),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.chart_pv_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // PV summary tiles
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (pvBalance.isBidirectional) {
                PvMetricMiniTile(
                    label = stringResource(R.string.chart_pv_import_label),
                    value = GermanNumberFormat.formatReading(pvBalance.totalGridImportKwh, MeasurementUnit.KWH, maxFractionDigits = 1),
                    accent = importTextColor,
                    modifier = Modifier.weight(1f),
                )
            }
            PvMetricMiniTile(
                label = stringResource(R.string.chart_pv_feed_in_label),
                value = GermanNumberFormat.formatReading(pvBalance.totalPvFeedInKwh, MeasurementUnit.KWH, maxFractionDigits = 1),
                accent = feedInTextColor,
                modifier = Modifier.weight(1f),
            )
            if (pvBalance.hasCostData && pvBalance.totalFeedInCreditEur != null) {
                PvMetricMiniTile(
                    label = stringResource(R.string.chart_pv_credit_label),
                    value = "−${GermanNumberFormat.formatCurrency(pvBalance.totalFeedInCreditEur)}",
                    accent = feedInTextColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (pvBalance.hasCostData && pvBalance.totalNetCostEur != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.chart_pv_net_after_credit),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = GermanNumberFormat.formatCurrency(pvBalance.totalNetCostEur),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        if (buckets.any { it.hasMeasuredData }) {
            ProvideVicoTheme(rememberM3VicoTheme()) {
                val modelProducer = remember { CartesianChartModelProducer() }
                LaunchedEffect(buckets, pvAxisLabels, activeLocale, pvBalance.isBidirectional) {
                    if (buckets.isNotEmpty()) {
                        modelProducer.runTransaction {
                            columnModel {
                                if (pvBalance.isBidirectional) {
                                    series(buckets.map { it.gridImportKwh.toDouble() })
                                }
                                series(buckets.map { it.pvFeedInKwh.toDouble() })
                            }
                            extras { extraStore ->
                                extraStore[PvBottomAxisLabelsKey] = pvAxisLabels
                            }
                        }
                    }
                }

                val axisTextStyle = MaterialTheme.typography.labelSmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontFeatureSettings = "tnum",
                )
                val axisLabel = rememberAxisLabelComponent(style = axisTextStyle)
                val guideline = rememberAxisGuidelineComponent(
                    fill = Fill(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.70f)),
                )

                val colWidth = if (buckets.size >= 10) 7.dp else 12.dp
                val importColumn = rememberLineComponent(
                    fill = Fill(importColor),
                    thickness = colWidth,
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                )
                val feedInColumn = rememberLineComponent(
                    fill = Fill(feedInColor),
                    thickness = colWidth,
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp),
                )

                val columnLayer = rememberColumnCartesianLayer(
                    columnProvider = if (pvBalance.isBidirectional) {
                        ColumnCartesianLayer.ColumnProvider.series(importColumn, feedInColumn)
                    } else {
                        ColumnCartesianLayer.ColumnProvider.series(feedInColumn)
                    },
                    stackKeyProvider = ColumnCartesianLayer.StackKeyProvider.Grouped,
                )

                val startFormatter = remember {
                    CartesianValueFormatter { _, value, _ ->
                        GermanNumberFormat.formatCompactAxisValue(value = value, isCurrency = false)
                    }
                }
                val bottomFormatter = remember {
                    CartesianValueFormatter { context, value, _ ->
                        resolveBottomAxisLabel(
                            labels = context.model.extraStore.getOrNull(PvBottomAxisLabelsKey),
                            x = value,
                        )
                    }
                }
                val xSpacing = if (buckets.size >= 10) 2 else 1

                val marker = rememberAnalyticsMarker(
                    formatter = remember(resources, activeLocale, buckets, pvBalance.isBidirectional) {
                        DefaultCartesianMarker.ValueFormatter { _, targets ->
                            val idx = targets.firstOrNull()?.x?.roundToInt()
                            val b = idx?.let { buckets.getOrNull(it) } ?: return@ValueFormatter ""
                            val header = GermanNumberFormat.formatBucketShortLabel(b.key, activeLocale)
                            if (!b.hasMeasuredData) {
                                "$header\n${resources.getString(R.string.chart_tooltip_no_data)}"
                            } else {
                                buildString {
                                    append(header)
                                    if (pvBalance.isBidirectional) {
                                        append("\n${resources.getString(R.string.chart_tooltip_import)} ")
                                        append(GermanNumberFormat.formatReading(b.gridImportKwh, MeasurementUnit.KWH, 1))
                                    }
                                    append("\n${resources.getString(R.string.chart_tooltip_feed_in)} ")
                                    append(GermanNumberFormat.formatReading(b.pvFeedInKwh, MeasurementUnit.KWH, 1))
                                    b.feedInCreditEur?.let { credit ->
                                        append(" (−")
                                        append(GermanNumberFormat.formatCurrency(credit))
                                        append(")")
                                    }
                                }
                            }
                        }
                    },
                )

                val chart = rememberCartesianChart(
                    columnLayer,
                    startAxis = VerticalAxis.rememberStart(
                        label = axisLabel,
                        valueFormatter = startFormatter,
                        guideline = guideline,
                        itemPlacer = remember { VerticalAxis.ItemPlacer.count(count = { 4 }) },
                    ),
                    bottomAxis = HorizontalAxis.rememberBottom(
                        label = axisLabel,
                        valueFormatter = bottomFormatter,
                        guideline = null,
                        itemPlacer = remember(xSpacing) {
                            HorizontalAxis.ItemPlacer.aligned(
                                spacing = { xSpacing },
                                addExtremeLabelPadding = true,
                            )
                        },
                    ),
                    marker = marker,
                )

                CartesianChartHost(
                    chart = chart,
                    modelProducer = modelProducer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .semantics {
                            contentDescription = pvChartCd
                        },
                    scrollState = rememberVicoScrollState(scrollEnabled = false),
                    zoomState = rememberVicoZoomState(zoomEnabled = false, initialZoom = Zoom.Content),
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (pvBalance.isBidirectional) {
                    ChartLegendItem(color = importColor, label = stringResource(R.string.chart_pv_legend_import))
                }
                ChartLegendItem(color = feedInColor, label = stringResource(R.string.chart_pv_legend_feed_in))
            }
        }
    }
}

@Composable
private fun rememberAnalyticsMarker(
    formatter: DefaultCartesianMarker.ValueFormatter,
): DefaultCartesianMarker {
    val labelBackground = rememberShapeComponent(
        fill = Fill(MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MarkerCornerBasedShape(RoundedCornerShape(10.dp)),
        strokeFill = Fill(MaterialTheme.colorScheme.outlineVariant),
        strokeThickness = 1.dp,
    )
    val label = rememberTextComponent(
        style = MaterialTheme.typography.labelSmall.copy(
            color = MaterialTheme.colorScheme.onSurface,
            fontFeatureSettings = "tnum",
            lineHeight = 15.sp,
        ),
        lineCount = 4,
        padding = Insets(horizontal = 10.dp, vertical = 6.dp),
        margins = Insets(bottom = 4.dp),
        background = labelBackground,
    )
    val guideline = rememberLineComponent(
        fill = Fill(MaterialTheme.colorScheme.outlineVariant),
        thickness = 1.dp,
    )
    return rememberDefaultCartesianMarker(
        label = label,
        valueFormatter = formatter,
        labelPosition = DefaultCartesianMarker.LabelPosition.AroundPoint,
        guideline = guideline,
    )
}

@Composable
private fun ChartLegendItem(
    color: Color,
    label: String,
    isLine: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (isLine) {
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(color),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PvMetricMiniTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = accent,
                maxLines = 1,
            )
        }
    }
}

private fun formatPrimaryBucketTooltip(
    resources: Resources,
    locale: Locale,
    bucket: AnalyticsBucketPoint,
    usesCurrency: Boolean,
    isBalconySolar: Boolean,
    primaryUnit: MeasurementUnit?,
    secondaryUnit: MeasurementUnit?,
    isDualTariff: Boolean,
    overlayMode: AnalyticsOverlayMode,
): String {
    val header = buildString {
        append(GermanNumberFormat.formatBucketShortLabel(bucket.key, locale))
        if (bucket.isPartialPeriod) {
            append(" (${bucket.coveredDays}/${bucket.totalPeriodDays}d)")
        }
    }
    if (!bucket.hasMeasuredData || bucket.primaryValue == null) {
        return "$header\n${resources.getString(R.string.chart_tooltip_no_data)}"
    }

    return buildString {
        append(header)
        append('\n')
        if (usesCurrency && isBalconySolar) {
            append("${resources.getString(R.string.chart_tooltip_savings)} ")
            append(GermanNumberFormat.formatCurrency(bucket.primaryValue))
        } else if (usesCurrency) {
            append("${resources.getString(R.string.chart_tooltip_net)} ")
            append(GermanNumberFormat.formatCurrency(bucket.primaryValue))
            bucket.costBreakdown?.let { bd ->
                append("\n${resources.getString(R.string.chart_tooltip_energy)} ")
                append(GermanNumberFormat.formatCurrency(bd.energyCostEur))
                append(" · ${resources.getString(R.string.chart_tooltip_base)} ")
                append(GermanNumberFormat.formatCurrency(bd.baseCostEur))
                if (bd.feedInCreditEur > BigDecimal.ZERO) {
                    append("\n${resources.getString(R.string.chart_tooltip_feed_in)} −")
                    append(GermanNumberFormat.formatCurrency(bd.feedInCreditEur))
                }
            }
        } else {
            append(formatPrimaryValue(bucket.primaryValue, false, primaryUnit))
            if (bucket.secondaryValue != null && secondaryUnit != null) {
                append(" · ")
                append(GermanNumberFormat.formatReading(bucket.secondaryValue, secondaryUnit, maxFractionDigits = 1))
            }
            if (isDualTariff && bucket.htValue != null && bucket.ntValue != null) {
                append("\nHT: ")
                append(GermanNumberFormat.formatReading(bucket.htValue, MeasurementUnit.KWH, maxFractionDigits = 1))
                append(" · NT: ")
                append(GermanNumberFormat.formatReading(bucket.ntValue, MeasurementUnit.KWH, maxFractionDigits = 1))
            }
        }

        if (overlayMode == AnalyticsOverlayMode.PRIOR_YEAR && bucket.priorYearValue != null) {
            append("\n${resources.getString(R.string.chart_tooltip_prior_year)} ")
            append(formatPrimaryValue(bucket.priorYearValue, usesCurrency, primaryUnit))
        } else if (overlayMode == AnalyticsOverlayMode.DAILY_AVERAGE && bucket.dailyAverage != null) {
            append("\n${resources.getString(R.string.chart_tooltip_daily_avg)} ")
            append(formatPrimaryValue(bucket.dailyAverage, usesCurrency, primaryUnit))
        }
    }
}

internal fun formatPrimaryValue(
    value: BigDecimal,
    usesCurrency: Boolean,
    unit: MeasurementUnit?,
    maxFractionDigits: Int = 1,
): String = if (usesCurrency) {
    GermanNumberFormat.formatCurrency(value)
} else {
    GermanNumberFormat.formatReading(value, unit = unit, maxFractionDigits = maxFractionDigits)
}
