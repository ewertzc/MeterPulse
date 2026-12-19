package com.meterpulse.app.ui.analytics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.analytics.AnalyticsEmptyState
import com.meterpulse.app.domain.analytics.AnalyticsFilterOption
import com.meterpulse.app.domain.analytics.AnalyticsGranularity
import com.meterpulse.app.domain.analytics.AnalyticsKpiSummary
import com.meterpulse.app.domain.analytics.AnalyticsMetric
import com.meterpulse.app.domain.analytics.AnalyticsScope
import com.meterpulse.app.domain.analytics.AnalyticsSnapshot
import com.meterpulse.app.domain.analytics.AnalyticsTimelineEvent
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.AmpelStatusPill
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.components.mediumIcon
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    uiState: AnalyticsUiState,
    onSelectScope: (AnalyticsScope) -> Unit,
    onSelectGranularity: (AnalyticsGranularity) -> Unit,
    onSelectMetric: (AnalyticsMetric) -> Unit,
    onToggleOverlay: (AnalyticsOverlayMode) -> Unit,
    onCreateMeterClick: () -> Unit,
    onQuickReadClick: (Long?) -> Unit,
    onNavigateToContracts: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }

    val snapshot = uiState.snapshot

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (snapshot.filterOptions.isNotEmpty()) {
            item(key = "scope_filter_row") {
                ScopeFilterChipRow(
                    options = snapshot.filterOptions,
                    selectedScope = snapshot.selectedScope,
                    onSelectScope = onSelectScope,
                )
            }

            item(key = "controls_row") {
                AnalyticsMetricToggleRow(
                    effectiveMetric = snapshot.effectiveMetric,
                    isCostOnlyScope = snapshot.isCostOnlyScope,
                    isBalconySolarScope = snapshot.isBalconySolarScope,
                    onSelectMetric = onSelectMetric,
                )
            }
        }

        if (
            snapshot.isBalconySolarScope &&
            snapshot.usesCurrencyPrimary &&
            snapshot.hasChartData &&
            snapshot.effectiveSavingsRateCtPerKwh != null &&
            (snapshot.savingsRateSource == SavingsRateSource.AUTO_ELECTRICITY_RATE ||
                snapshot.savingsRateSource == SavingsRateSource.CUSTOM_RATE)
        ) {
            item(key = "solar_rate_notice") {
                val rateText = GermanNumberFormat.formatCtPerKwh(snapshot.effectiveSavingsRateCtPerKwh)
                val bannerText = if (snapshot.savingsRateSource == SavingsRateSource.AUTO_ELECTRICITY_RATE) {
                    stringResource(R.string.analytics_solar_auto_rate_banner, rateText)
                } else {
                    stringResource(R.string.analytics_solar_custom_rate_banner, rateText)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MeterPulseThemeTokens.semanticColors.pvFeedIn.accent,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                        )
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (snapshot.isCostOnlyScope && snapshot.missingContractSupplyPointNames.isNotEmpty() && snapshot.hasChartData) {
            item(key = "missing_contracts_notice") {
                MissingContractsBanner(
                    includedCount = snapshot.includedSupplyPointsInTotalCosts,
                    missingNames = snapshot.missingContractSupplyPointNames,
                )
            }
        }

        if (snapshot.emptyState != null) {
            item(key = "empty_state") {
                AnalyticsEmptyStateCard(
                    emptyState = snapshot.emptyState,
                    supplyPointName = snapshot.selectedSupplyPointName,
                    isCostOnlyScope = snapshot.isCostOnlyScope,
                    isBalconySolarScope = snapshot.isBalconySolarScope,
                    granularity = snapshot.granularity,
                    onSelectGranularity = onSelectGranularity,
                    onCreateMeterClick = onCreateMeterClick,
                    onQuickReadClick = { onQuickReadClick(snapshot.selectedMeterId) },
                    onNavigateToContracts = onNavigateToContracts,
                    onSwitchToConsumption = { onSelectMetric(AnalyticsMetric.CONSUMPTION) },
                )
            }
        } else {
            item(key = "primary_chart") {
                PrimaryAnalyticsChartCard(
                    snapshot = snapshot,
                    overlayMode = uiState.overlayMode,
                    onSelectGranularity = onSelectGranularity,
                    onToggleOverlay = onToggleOverlay,
                )
            }

            snapshot.kpis?.let { kpis ->
                item(key = "kpi_grid") {
                    AnalyticsKpiGrid(
                        snapshot = snapshot,
                        kpis = kpis,
                    )
                }
            }
        }

        snapshot.pvBalance?.let { pvBalance ->
            if (pvBalance.buckets.any { it.hasMeasuredData }) {
                item(key = "pv_balance") {
                    PvBalanceChartCard(pvBalance = pvBalance)
                }
            }
        }

        if (snapshot.events.isNotEmpty()) {
            item(key = "timeline_events") {
                AnalyticsTimelineEventsCard(events = snapshot.events)
            }
        }
    }
}

@Composable
private fun ScopeFilterChipRow(
    options: List<AnalyticsFilterOption>,
    selectedScope: AnalyticsScope,
    onSelectScope: (AnalyticsScope) -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(
            items = options,
            key = { opt ->
                when (val s = opt.scope) {
                    is AnalyticsScope.SupplyPoint -> "sp_${s.supplyPointId}"
                    AnalyticsScope.AllTotalCosts -> "all_costs"
                }
            },
        ) { option ->
            val selected = option.scope == selectedScope
            val accentPair = option.medium?.let { semantic.forMedium(it) }
            val chipColors = if (accentPair != null) {
                FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accentPair.container,
                    selectedLabelColor = accentPair.accent,
                    selectedLeadingIconColor = accentPair.accent,
                )
            } else {
                FilterChipDefaults.filterChipColors()
            }

            FilterChip(
                selected = selected,
                onClick = { onSelectScope(option.scope) },
                colors = chipColors,
                label = {
                    Text(
                        text = if (option.scope == AnalyticsScope.AllTotalCosts) {
                            stringResource(R.string.analytics_scope_all_costs)
                        } else {
                            option.label
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    val icon = option.medium?.let { mediumIcon(it) } ?: Icons.Rounded.AccountBalanceWallet
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnalyticsMetricToggleRow(
    effectiveMetric: AnalyticsMetric,
    isCostOnlyScope: Boolean,
    isBalconySolarScope: Boolean,
    onSelectMetric: (AnalyticsMetric) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(
        modifier = Modifier.fillMaxWidth(),
    ) {
        AnalyticsMetric.entries.forEachIndexed { index, metric ->
            val selected = effectiveMetric == metric
            SegmentedButton(
                selected = selected,
                onClick = { onSelectMetric(metric) },
                shape = SegmentedButtonDefaults.itemShape(
                    index = index,
                    count = AnalyticsMetric.entries.size,
                ),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = {
                    val labelResId = when {
                        isBalconySolarScope && metric == AnalyticsMetric.CONSUMPTION ->
                            R.string.analytics_metric_generation
                        isBalconySolarScope && metric == AnalyticsMetric.COST ->
                            R.string.analytics_metric_savings
                        metric == AnalyticsMetric.CONSUMPTION && isCostOnlyScope ->
                            R.string.analytics_metric_consumption_single
                        else -> metric.labelRes()
                    }
                    Text(
                        text = stringResource(labelResId),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun AnalyticsKpiGrid(
    snapshot: AnalyticsSnapshot,
    kpis: AnalyticsKpiSummary,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val activeLocale = LocalResources.current.activeLocale()
    val perDaySuffix = stringResource(R.string.unit_per_day)
    val avgLabel = stringResource(
        when (snapshot.granularity) {
            AnalyticsGranularity.MONTHLY -> R.string.analytics_kpi_avg_month
            AnalyticsGranularity.QUARTERLY -> R.string.analytics_kpi_avg_quarter
            AnalyticsGranularity.YEARLY -> R.string.analytics_kpi_avg_year
        },
    )
    val bucketUnitPlural = stringResource(
        when (snapshot.granularity) {
            AnalyticsGranularity.MONTHLY ->
                if (kpis.measuredBucketCount == 1) R.string.analytics_unit_month_one else R.string.analytics_unit_month_many
            AnalyticsGranularity.QUARTERLY ->
                if (kpis.measuredBucketCount == 1) R.string.analytics_unit_quarter_one else R.string.analytics_unit_quarter_many
            AnalyticsGranularity.YEARLY ->
                if (kpis.measuredBucketCount == 1) R.string.analytics_unit_year_one else R.string.analytics_unit_year_many
        },
    )
    val measuredDaysText = stringResource(R.string.analytics_kpi_measured_days, kpis.totalCoveredDays)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Card 1: Total Period Value + YoY badge
            KpiStatCard(
                title = stringResource(R.string.analytics_kpi_total_title),
                primaryValue = formatPrimaryValue(
                    value = kpis.totalValue,
                    usesCurrency = snapshot.usesCurrencyPrimary,
                    unit = snapshot.primaryUnit,
                ),
                subtitle = buildString {
                    if (kpis.secondaryTotalValue != null && snapshot.secondaryUnit != null) {
                        append(
                            GermanNumberFormat.formatReading(
                                kpis.secondaryTotalValue,
                                snapshot.secondaryUnit,
                                maxFractionDigits = 1,
                            ),
                        )
                    } else if (kpis.htTotalValue != null && kpis.ntTotalValue != null) {
                        append("HT ")
                        append(GermanNumberFormat.formatReading(kpis.htTotalValue, MeasurementUnit.KWH, 0))
                        append(" · NT ")
                        append(GermanNumberFormat.formatReading(kpis.ntTotalValue, MeasurementUnit.KWH, 0))
                    } else {
                        append(measuredDaysText)
                    }
                },
                badge = {
                    val delta = kpis.priorYearDeltaPercent
                    if (delta != null) {
                        val isIncrease = delta > BigDecimal.ZERO
                        val isDecrease = delta < BigDecimal.ZERO
                        val higherIsBetter = snapshot.isBalconySolarScope
                        val isPositiveOutcome = if (higherIsBetter) isIncrease else isDecrease
                        val isNegativeOutcome = if (higherIsBetter) isDecrease else isIncrease
                        val badgeColor = when {
                            isPositiveOutcome -> semantic.balanceCredit
                            isNegativeOutcome -> semantic.balanceDeficit
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val badgeContainer = when {
                            isPositiveOutcome -> semantic.balanceCreditContainer
                            isNegativeOutcome -> semantic.balanceDeficitContainer
                            else -> MaterialTheme.colorScheme.surfaceContainer
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = badgeContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                if (isIncrease || isDecrease) {
                                    Icon(
                                        imageVector = if (isIncrease) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                                        contentDescription = stringResource(
                                            if (isIncrease) R.string.analytics_kpi_yoy_up_cd else R.string.analytics_kpi_yoy_down_cd,
                                        ),
                                        tint = badgeColor,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.analytics_kpi_yoy_suffix,
                                        GermanNumberFormat.formatSignedPercent(delta),
                                    ),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = badgeColor,
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.analytics_kpi_no_yoy),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            // Card 2: Average per measured bucket
            KpiStatCard(
                title = avgLabel,
                primaryValue = kpis.averagePerBucket?.let {
                    formatPrimaryValue(it, snapshot.usesCurrencyPrimary, snapshot.primaryUnit)
                } ?: "–",
                subtitle = stringResource(R.string.analytics_kpi_avg_basis, kpis.measuredBucketCount, bucketUnitPlural),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Card 3: Daily Average + Projection
            KpiStatCard(
                title = stringResource(R.string.analytics_kpi_avg_day),
                primaryValue = kpis.dailyAverage?.let {
                    if (snapshot.usesCurrencyPrimary) {
                        "${GermanNumberFormat.formatCurrency(it)}$perDaySuffix"
                    } else {
                        "${GermanNumberFormat.formatReading(it, snapshot.primaryUnit, maxFractionDigits = 2)}$perDaySuffix"
                    }
                } ?: "–",
                subtitle = kpis.projectedAnnualValue?.let { projected ->
                    stringResource(
                        R.string.analytics_kpi_projected_year,
                        formatPrimaryValue(projected, snapshot.usesCurrencyPrimary, snapshot.primaryUnit, maxFractionDigits = 0),
                    )
                } ?: stringResource(R.string.analytics_kpi_interpolated_days, kpis.totalCoveredDays),
                badge = kpis.prepaymentStatus?.let { status ->
                    { AmpelStatusPill(status = status) }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )

            // Card 4: Min & Max measured periods with horizontal Min-Avg-Max range bar
            val rangeAccent = snapshot.selectedMedium?.let { semantic.forMedium(it).accent }
                ?: MaterialTheme.colorScheme.primary
            MinMaxKpiCard(
                snapshot = snapshot,
                kpis = kpis,
                activeLocale = activeLocale,
                accentColor = rangeAccent,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun MinMaxKpiCard(
    snapshot: AnalyticsSnapshot,
    kpis: AnalyticsKpiSummary,
    activeLocale: java.util.Locale,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val minBucket = kpis.minBucket
    val maxBucket = kpis.maxBucket
    val minValue = minBucket?.primaryValue
    val maxValue = maxBucket?.primaryValue
    val avgValue = kpis.averagePerBucket

    val minValueText = minValue?.let {
        formatPrimaryValue(it, snapshot.usesCurrencyPrimary, snapshot.primaryUnit, maxFractionDigits = 0)
    } ?: "–"
    val maxValueText = maxValue?.let {
        formatPrimaryValue(it, snapshot.usesCurrencyPrimary, snapshot.primaryUnit, maxFractionDigits = 0)
    } ?: "–"
    val avgValueText = avgValue?.let {
        formatPrimaryValue(it, snapshot.usesCurrencyPrimary, snapshot.primaryUnit, maxFractionDigits = 0)
    } ?: "–"
    val minPeriodText = minBucket?.let { GermanNumberFormat.formatBucketShortLabel(it.key, activeLocale) }
    val maxPeriodText = maxBucket?.let { GermanNumberFormat.formatBucketShortLabel(it.key, activeLocale) }

    val maxLabelText = stringResource(R.string.analytics_kpi_max_label)
    val minLabelText = stringResource(R.string.analytics_kpi_min_label)
    val maxHeaderText = if (maxPeriodText != null) "$maxLabelText · $maxPeriodText" else maxLabelText
    val minHeaderText = if (minPeriodText != null) "$minLabelText · $minPeriodText" else minLabelText

    MeterPulseCard(modifier = modifier) {
        Text(
            text = stringResource(R.string.analytics_kpi_min_max),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = maxHeaderText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = maxValueText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = minHeaderText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = minValueText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Medium,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
        }

        if (minValue != null && maxValue != null) {
            MinMaxRangeBar(
                minValue = minValue.toDouble(),
                avgValue = avgValue?.toDouble(),
                maxValue = maxValue.toDouble(),
                accentColor = accentColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainer,
                surfaceColor = MaterialTheme.colorScheme.surface,
                contentDescriptionText = stringResource(
                    R.string.analytics_kpi_range_bar_cd,
                    minValueText,
                    maxValueText,
                    avgValueText,
                ),
            )
        }
    }
}

@Composable
private fun MinMaxRangeBar(
    minValue: Double,
    avgValue: Double?,
    maxValue: Double,
    accentColor: Color,
    trackColor: Color,
    surfaceColor: Color,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
) {
    val safeMin = if (minValue.isFinite()) minValue else 0.0
    val safeMax = if (maxValue.isFinite()) maxValue else safeMin
    val span = safeMax - safeMin
    val avgFraction = when {
        avgValue == null || !avgValue.isFinite() -> 0.5f
        span > 1e-9 -> ((avgValue - safeMin) / span).toFloat().coerceIn(0f, 1f)
        // Safe fallback for min == max without NaN or division by zero
        else -> 0.5f
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(14.dp)
            .semantics { contentDescription = contentDescriptionText },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val padX = 5.dp.toPx().coerceAtMost(w * 0.15f)
        val trackHeight = 6.dp.toPx().coerceAtMost(h)
        val trackTop = (h - trackHeight) * 0.5f
        val trackWidth = (w - padX * 2f).coerceAtLeast(1f)
        val corner = CornerRadius(trackHeight * 0.5f, trackHeight * 0.5f)

        // Neutral backdrop track
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(padX, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = corner,
        )

        // Semantic medium span fill (full Min..Max bar with gentle alpha)
        drawRoundRect(
            color = accentColor.copy(alpha = 0.35f),
            topLeft = Offset(padX, trackTop),
            size = Size(trackWidth, trackHeight),
            cornerRadius = corner,
        )

        // Min & Max endpoint ticks
        val endRadius = 2.5.dp.toPx()
        val centerY = h * 0.5f
        drawCircle(
            color = accentColor.copy(alpha = 0.7f),
            radius = endRadius,
            center = Offset(padX, centerY),
        )
        drawCircle(
            color = accentColor,
            radius = endRadius,
            center = Offset(padX + trackWidth, centerY),
        )

        // Avg marker dot with clean surface halo
        val avgX = padX + trackWidth * avgFraction
        drawCircle(
            color = surfaceColor,
            radius = 5.dp.toPx(),
            center = Offset(avgX, centerY),
        )
        drawCircle(
            color = accentColor,
            radius = 3.5.dp.toPx(),
            center = Offset(avgX, centerY),
        )
    }
}

@Composable
private fun KpiStatCard(
    title: String,
    primaryValue: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    badge: (@Composable () -> Unit)? = null,
) {
    MeterPulseCard(modifier = modifier) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = primaryValue,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (badge != null) {
            badge()
        }
    }
}

@Composable
private fun MissingContractsBanner(
    includedCount: Int,
    missingNames: List<String>,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = stringResource(R.string.analytics_missing_contracts_cd),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Text(
                text = stringResource(
                    R.string.analytics_missing_contracts_body,
                    includedCount,
                    missingNames.joinToString(", "),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AnalyticsTimelineEventsCard(
    events: List<AnalyticsTimelineEvent>,
) {
    MeterPulseCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.analytics_events_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    text = "${events.size}",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            events.forEachIndexed { index, event ->
                val (icon, tint) = eventVisual(event)
                val eventTitle = localizedEventTitle(event)
                val eventDetail = localizedEventDetail(event)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = eventTitle,
                            tint = tint,
                            modifier = Modifier
                                .padding(8.dp)
                                .size(18.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = eventTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = GermanNumberFormat.formatShortDate(event.date),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = eventDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (index < events.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }
            }
        }
    }
}

@Composable
private fun localizedEventTitle(event: AnalyticsTimelineEvent): String = when (event) {
    is AnalyticsTimelineEvent.ReadingNote ->
        stringResource(R.string.analytics_event_note_title, event.meterName)
    is AnalyticsTimelineEvent.MeterReplacementEvent ->
        stringResource(R.string.analytics_event_replacement_title)
    is AnalyticsTimelineEvent.TariffChangeEvent ->
        stringResource(R.string.analytics_event_tariff_start_title, event.providerName)
}

@Composable
private fun localizedEventDetail(event: AnalyticsTimelineEvent): String = when (event) {
    is AnalyticsTimelineEvent.ReadingNote -> event.note
    is AnalyticsTimelineEvent.MeterReplacementEvent -> {
        val oldName = event.oldMeterName ?: stringResource(R.string.analytics_event_old_meter_fallback)
        val newName = event.newMeterName ?: stringResource(R.string.analytics_event_new_meter_fallback)
        if (!event.note.isNullOrBlank()) {
            "$oldName → $newName · ${event.note}"
        } else {
            "$oldName → $newName"
        }
    }
    is AnalyticsTimelineEvent.TariffChangeEvent -> {
        val spName = event.supplyPointName ?: stringResource(R.string.analytics_event_supply_point_fallback)
        "$spName (${event.tariffName})"
    }
}

@Composable
private fun eventVisual(event: AnalyticsTimelineEvent): Pair<ImageVector, Color> = when (event) {
    is AnalyticsTimelineEvent.ReadingNote -> Icons.Rounded.EditNote to MaterialTheme.colorScheme.primary
    is AnalyticsTimelineEvent.MeterReplacementEvent -> Icons.Rounded.SwapHoriz to MeterPulseThemeTokens.semanticColors.balanceOnTrack
    is AnalyticsTimelineEvent.TariffChangeEvent -> Icons.Rounded.Description to MeterPulseThemeTokens.semanticColors.water.accent
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnalyticsEmptyStateCard(
    emptyState: AnalyticsEmptyState,
    supplyPointName: String?,
    isCostOnlyScope: Boolean,
    isBalconySolarScope: Boolean,
    granularity: AnalyticsGranularity,
    onSelectGranularity: (AnalyticsGranularity) -> Unit,
    onCreateMeterClick: () -> Unit,
    onQuickReadClick: () -> Unit,
    onNavigateToContracts: () -> Unit,
    onSwitchToConsumption: () -> Unit,
) {
    val resolvedName = supplyPointName ?: stringResource(R.string.analytics_empty_this_meter)
    MeterPulseCard {
        if (emptyState != AnalyticsEmptyState.NO_METERS) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                AnalyticsGranularity.entries.forEachIndexed { index, option ->
                    val selected = granularity == option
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
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp),
            )
            Text(
                text = stringResource(
                    when (emptyState) {
                        AnalyticsEmptyState.NO_METERS -> R.string.analytics_empty_no_meters_title
                        AnalyticsEmptyState.INSUFFICIENT_READINGS -> R.string.analytics_empty_readings_title
                        AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS -> if (isBalconySolarScope) {
                            R.string.analytics_solar_empty_savings_title
                        } else {
                            R.string.analytics_empty_no_contracts_title
                        }
                        AnalyticsEmptyState.INCOMPLETE_TARIFF -> R.string.analytics_empty_tariff_title
                    },
                ),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Text(
            text = when (emptyState) {
                AnalyticsEmptyState.NO_METERS ->
                    stringResource(R.string.analytics_empty_no_meters_body)

                AnalyticsEmptyState.INSUFFICIENT_READINGS ->
                    stringResource(R.string.analytics_empty_readings_body, resolvedName)

                AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS ->
                    when {
                        isBalconySolarScope -> stringResource(R.string.analytics_solar_empty_savings_body, resolvedName)
                        isCostOnlyScope -> stringResource(R.string.analytics_empty_all_costs_body)
                        else -> stringResource(R.string.analytics_empty_single_cost_body, resolvedName)
                    }

                AnalyticsEmptyState.INCOMPLETE_TARIFF ->
                    stringResource(R.string.analytics_empty_tariff_body, resolvedName)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        when (emptyState) {
            AnalyticsEmptyState.NO_METERS -> {
                Button(
                    onClick = onCreateMeterClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.overview_empty_cta),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            AnalyticsEmptyState.INSUFFICIENT_READINGS -> {
                Button(
                    onClick = onQuickReadClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.quick_reading_title),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }

            AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS,
            AnalyticsEmptyState.INCOMPLETE_TARIFF,
            -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onNavigateToContracts,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (emptyState == AnalyticsEmptyState.NO_CONTRACTS_FOR_COSTS) {
                                    R.string.contracts_create_action
                                } else {
                                    R.string.ampel_status_incomplete_tariff
                                },
                            ),
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = onSwitchToConsumption,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (isBalconySolarScope) {
                                    R.string.analytics_switch_to_generation
                                } else {
                                    R.string.analytics_switch_to_consumption
                                },
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
