package com.meterpulse.app.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.GaugeArcSegment
import com.meterpulse.app.domain.math.OutlierAssessment
import com.meterpulse.app.domain.math.OutlierLevel
import com.meterpulse.app.domain.math.PrepaymentGaugeCalculator
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.domain.usecase.AggregatedPrepaymentSummary
import com.meterpulse.app.domain.usecase.ArchivedMeterSummary
import com.meterpulse.app.domain.usecase.ContractAmpelItem
import com.meterpulse.app.domain.usecase.MeterCardSummary
import com.meterpulse.app.domain.usecase.MeterRoundQueue
import com.meterpulse.app.domain.usecase.RegisterSummary
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.activeLocale
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.AmpelStatusPill
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.components.MeterSparkline
import com.meterpulse.app.ui.components.OutlierInfoDialog
import com.meterpulse.app.ui.components.PrepaymentBudgetGauge
import com.meterpulse.app.ui.components.PrepaymentProgressBar
import com.meterpulse.app.ui.components.PrepaymentRecommendationLine
import com.meterpulse.app.ui.components.ampelVisualSpec
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal

private const val HERO_EXPAND_CONTRACT_THRESHOLD = 3

@Composable
fun OverviewScreen(
    uiState: DashboardUiState,
    privacyBadge: String,
    onToggleAmpelExpanded: () -> Unit,
    onToggleArchivedExpanded: () -> Unit,
    onCreateMeterClick: () -> Unit,
    onScanMeterClick: (meterId: Long) -> Unit,
    onOpenMeterDetailClick: (meterId: Long) -> Unit,
    onOpenCostAnalytics: () -> Unit,
    onRequestDeleteArchivedMeter: (ArchivedMeterSummary) -> Unit,
    onDismissDeleteArchivedMeter: () -> Unit,
    onConfirmDeleteArchivedMeter: () -> Unit,
    onNavigateToContracts: () -> Unit,
    onStartMeterRound: () -> Unit = {},
) {
    val snapshot = uiState.snapshot
    var inspectingOutlier by remember { mutableStateOf<Pair<String, OutlierAssessment>?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = 112.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Slim Visual Hero Card: Cost-Mix & Abschlags-Ampel (taps through to Analytics Total Cost)
        item(key = "ampel_summary") {
            AmpelSummaryCard(
                summary = snapshot.ampelSummary,
                hasMeters = snapshot.activeMeters.any { !it.meterWithRegisters.meter.meterType.isBalconySolar },
                expanded = uiState.ampelExpanded,
                onToggleExpanded = onToggleAmpelExpanded,
                onOpenCostAnalytics = onOpenCostAnalytics,
                onNavigateToContracts = onNavigateToContracts,
            )
        }

        // 2. Empty state or Active Meter Cards
        if (!uiState.isLoading && snapshot.activeMeters.isEmpty()) {
            item(key = "empty_meters") {
                EmptyMetersCard(
                    privacyBadge = privacyBadge,
                    onCreateMeterClick = onCreateMeterClick,
                )
            }
        } else {
            item(key = "meters_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.overview_active_meters_header, snapshot.activeMeters.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f),
                    )
                    if (snapshot.activeMeters.size >= MeterRoundQueue.MIN_METERS_FOR_ROUND) {
                        TextButton(
                            onClick = onStartMeterRound,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Checklist,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.meter_round_entry_action),
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }

            items(
                items = snapshot.activeMeters,
                key = { it.meterWithRegisters.meter.id },
            ) { summary ->
                MeterDashboardCard(
                    summary = summary,
                    onCardClick = { onOpenMeterDetailClick(summary.meterWithRegisters.meter.id) },
                    onScanClick = { onScanMeterClick(summary.meterWithRegisters.meter.id) },
                    onOutlierBadgeClick = { outlier ->
                        inspectingOutlier = summary.meterWithRegisters.meter.name to outlier
                    },
                )
            }
        }

        // 3. Collapsible Archived Meters section (with permanent deletion)
        if (snapshot.archivedMeters.isNotEmpty()) {
            item(key = "archived_meters") {
                ArchivedMetersCard(
                    archivedMeters = snapshot.archivedMeters,
                    expanded = uiState.archivedExpanded,
                    onToggleExpanded = onToggleArchivedExpanded,
                    onOpenMeterDetailClick = onOpenMeterDetailClick,
                    onRequestDeleteArchivedMeter = onRequestDeleteArchivedMeter,
                )
            }
        }
    }

    inspectingOutlier?.let { (meterName, outlier) ->
        OutlierInfoDialog(
            meterName = meterName,
            outlier = outlier,
            onDismiss = { inspectingOutlier = null },
        )
    }

    uiState.pendingDeleteArchivedMeter?.let { target ->
        val meter = target.meterWithRegisters.meter
        AlertDialog(
            onDismissRequest = onDismissDeleteArchivedMeter,
            title = { Text(stringResource(R.string.overview_archived_delete_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.overview_archived_delete_body,
                        meter.name,
                        target.readingCount,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirmDeleteArchivedMeter) {
                    Text(
                        text = stringResource(R.string.overview_archived_delete_confirm),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteArchivedMeter) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun ArchivedMetersCard(
    archivedMeters: List<ArchivedMeterSummary>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenMeterDetailClick: (Long) -> Unit,
    onRequestDeleteArchivedMeter: (ArchivedMeterSummary) -> Unit,
) {
    MeterPulseCard(onClick = onToggleExpanded) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.overview_archived_meters_header, archivedMeters.size),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.overview_archived_meters_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.overview_archived_collapse_cd else R.string.overview_archived_expand_cd,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                archivedMeters.forEachIndexed { index, summary ->
                    val meter = summary.meterWithRegisters.meter
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenMeterDetailClick(meter.id) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            MediumSemanticBadge(
                                medium = meter.meterType.primaryMedium,
                                labelOverride = stringResource(meter.meterType.labelRes()),
                            )
                            Text(
                                text = meter.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val numberText = stringResource(R.string.common_nr_prefix, meter.meterNumber)
                            val readingsText = stringResource(
                                R.string.overview_archived_readings_count,
                                summary.readingCount,
                            )
                            val removedText = meter.removedOn?.let {
                                stringResource(
                                    R.string.meter_detail_removed_part,
                                    GermanNumberFormat.formatDate(it),
                                )
                            }
                            Text(
                                text = listOfNotNull(numberText, removedText, readingsText).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { onRequestDeleteArchivedMeter(summary) },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = stringResource(
                                    R.string.overview_archived_delete_cd,
                                    meter.name,
                                ),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (index < archivedMeters.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AmpelSummaryCard(
    summary: AggregatedPrepaymentSummary,
    hasMeters: Boolean,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onOpenCostAnalytics: () -> Unit,
    onNavigateToContracts: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val projectedBalance = summary.projectedBalanceEur
    val projectedNetCost = summary.projectedNetCostEur
    val hasProjection = projectedNetCost != null && projectedBalance != null
    val showExpandableDrawer = summary.contractItems.size > HERO_EXPAND_CONTRACT_THRESHOLD

    val gaugeModel = remember(
        summary.costMixSegments,
        projectedNetCost,
        summary.projectedPrepaymentTotalEur,
    ) {
        PrepaymentGaugeCalculator.compute(
            rawSegments = summary.costMixSegments,
            projectedCycleCostEur = projectedNetCost,
            totalPrepaymentsEur = summary.projectedPrepaymentTotalEur,
        )
    }

    var selectedMedium by rememberSaveable { mutableStateOf<UtilityMedium?>(null) }
    val activeSelectedMedium = selectedMedium?.takeIf { sel ->
        gaugeModel.segments.any { it.medium == sel }
    }

    MeterPulseCard(
        onClick = if (hasProjection) onOpenCostAnalytics else null,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.ampel_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (hasProjection) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.ampel_open_cost_analytics_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                AmpelStatusPill(status = summary.status)
            }
        }

        if (hasProjection) {
            // 260-degree animated budget arc gauge with interactive medium breakdown
            PrepaymentBudgetGauge(
                model = gaugeModel,
                status = summary.status,
                projectedNetCostEur = projectedNetCost,
                projectedBalanceEur = projectedBalance,
                hasAnyPrepaymentConfigured = summary.hasAnyPrepaymentConfigured,
                selectedMedium = activeSelectedMedium,
                onClearSelection = { selectedMedium = null },
            )

            // Compact clickable medium legend chips (aggregated by UtilityMedium, max 4 chips)
            if (gaugeModel.segments.isNotEmpty()) {
                GaugeMediumChipRow(
                    segments = gaugeModel.segments,
                    selectedMedium = activeSelectedMedium,
                    onToggleMedium = { medium ->
                        selectedMedium = if (activeSelectedMedium == medium) null else medium
                    },
                )
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
            )

            if (summary.hasAnyPrepaymentConfigured && summary.projectedPrepaymentTotalEur != null) {
                val utilizationText = when {
                    gaugeModel.utilizationPercent == null -> null
                    gaugeModel.isDeficit && gaugeModel.utilizationPercent <= 100 ->
                        stringResource(R.string.ampel_gauge_budget_over_100)
                    else ->
                        stringResource(R.string.ampel_gauge_budget_utilization, gaugeModel.utilizationPercent)
                }
                val utilizationColor = if (gaugeModel.isDeficit) {
                    semantic.balanceDeficit
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.ampel_prepayments_total),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = GermanNumberFormat.formatCurrency(summary.projectedPrepaymentTotalEur),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ).withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (utilizationText != null) {
                        Text(
                            text = utilizationText,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (gaugeModel.isDeficit) FontWeight.SemiBold else FontWeight.Medium,
                            ).withTabularNumerals(),
                            color = utilizationColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.ampel_no_prepayment_set),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.ampel_gauge_mix_mode),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        } else {
            val emptyHint = stringResource(
                when {
                    !hasMeters -> R.string.ampel_empty_no_meters
                    summary.status == PrepaymentTrafficLight.NO_CONTRACT_DATA -> R.string.ampel_empty_no_contract
                    summary.status == PrepaymentTrafficLight.INSUFFICIENT_DATA -> R.string.ampel_empty_insufficient
                    summary.status == PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA -> R.string.ampel_empty_incomplete_tariff
                    else -> R.string.ampel_empty_ready
                },
            )
            Text(
                text = emptyHint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasMeters && summary.status != PrepaymentTrafficLight.INSUFFICIENT_DATA) {
                FilledTonalButton(
                    onClick = onNavigateToContracts,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.ampel_setup_contracts_cta))
                }
            }
        }

        // Only offer expandable per-contract list when > 3 contracts exist; for <= 3 meters
        // each meter card directly below carries its exact signed balance badge.
        if (showExpandableDrawer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(onClick = onToggleExpanded),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        R.string.ampel_contracts_projected,
                        summary.projectedContractCount,
                        summary.activeContractCount,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.ampel_collapse_cd else R.string.ampel_expand_cd,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    summary.contractItems.forEach { item ->
                        ContractAmpelRow(item = item)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GaugeMediumChipRow(
    segments: List<GaugeArcSegment>,
    selectedMedium: UtilityMedium?,
    onToggleMedium: (UtilityMedium) -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        segments.forEach { seg ->
            val pair = semantic.forMedium(seg.medium)
            val isSelected = selectedMedium == seg.medium
            val isDimmed = selectedMedium != null && !isSelected
            val label = stringResource(seg.medium.labelRes())
            val chipText = if (seg.sharePercent == 0 && seg.shareFraction > 0.0) {
                stringResource(R.string.ampel_gauge_chip_under_one, label)
            } else {
                stringResource(R.string.ampel_cost_mix_share_item, label, seg.sharePercent)
            }

            Box(
                modifier = Modifier
                    .alpha(if (isDimmed) 0.55f else 1f)
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .semantics { selected = isSelected }
                    .clickable(
                        role = Role.Button,
                        onClick = { onToggleMedium(seg.medium) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) pair.container else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) pair.accent else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(pair.chartAccent),
                        )
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ).withTabularNumerals(),
                            color = if (isSelected) pair.accent else MaterialTheme.colorScheme.onSurfaceVariant,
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

@Composable
private fun NeutralStatusPill(label: String) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = stringResource(R.string.ampel_status_cd, label),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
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

@Composable
private fun ContractAmpelRow(item: ContractAmpelItem) {
    val visual = ampelVisualSpec(item.projection.status)
    val mediumAccent = MeterPulseThemeTokens.semanticColors.forMedium(item.medium).chartAccent
    val projectedNetCost = item.projection.projectedNetCostEur
    val projectedPrepayment = item.projection.projectedPrepaymentTotalEur

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(mediumAccent),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.meterName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.providerName} · ${item.tariffName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier.padding(start = 8.dp),
            ) {
                if (item.hasPrepaymentConfigured) {
                    val balance = item.projection.projectedBalanceEur
                    Text(
                        text = if (balance != null) {
                            GermanNumberFormat.formatCurrency(balance, signed = true)
                        } else {
                            visual.label
                        },
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = visual.accent,
                    )
                    Text(
                        text = visual.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (projectedNetCost != null) {
                    Text(
                        text = stringResource(
                            R.string.ampel_projected_cost_short,
                            GermanNumberFormat.formatCurrency(projectedNetCost),
                        ),
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.ampel_no_prepayment_set),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        text = visual.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Compact prepayment progress bar (prepayments vs. projected cycle cost)
        if (
            item.hasPrepaymentConfigured &&
            item.prepaymentCoverageFraction != null &&
            projectedPrepayment != null &&
            projectedNetCost != null
        ) {
            val prepaymentFormatted = GermanNumberFormat.formatCurrency(projectedPrepayment)
            val costFormatted = GermanNumberFormat.formatCurrency(projectedNetCost)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PrepaymentProgressBar(
                    coverageFraction = item.prepaymentCoverageFraction,
                    fillColor = visual.accent,
                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                    contentDescriptionText = stringResource(
                        R.string.ampel_prepayment_progress_cd,
                        item.meterName,
                        prepaymentFormatted,
                        costFormatted,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = stringResource(
                        R.string.ampel_prepayment_progress_ratio,
                        prepaymentFormatted,
                        costFormatted,
                    ),
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }

        // Keep Overview calm: only surface the recommendation row when concrete action is needed
        item.projection.prepaymentRecommendation
            ?.takeIf { it.requiresAttention }
            ?.let { recommendation ->
                PrepaymentRecommendationLine(recommendation = recommendation)
            }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeterDashboardCard(
    summary: MeterCardSummary,
    onCardClick: () -> Unit,
    onScanClick: () -> Unit,
    onOutlierBadgeClick: (OutlierAssessment) -> Unit = {},
) {
    val meter = summary.meterWithRegisters.meter
    val mediumPair = MeterPulseThemeTokens.semanticColors.forMedium(meter.meterType.primaryMedium)
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.25f
    val activeLocale = LocalResources.current.activeLocale()
    val projection = summary.projection
    val hasPrepaymentConfigured =
        (projection?.projectedPrepaymentTotalEur ?: BigDecimal.ZERO) > BigDecimal.ZERO

    MeterPulseCard(onClick = onCardClick) {
        // Top Header: Badge + Concrete Balance Pill + Name (+ Location) + 1-Tap Camera Scan Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MediumSemanticBadge(
                        medium = meter.meterType.primaryMedium,
                        labelOverride = stringResource(meter.meterType.labelRes()),
                    )
                    if (meter.meterType.isBalconySolar) {
                        val solarSummary = summary.balconySolarSummary
                        val savedEur = solarSummary?.periodSavingsEur
                        if (savedEur != null) {
                            SolarSavingsPill(
                                savingsEur = savedEur,
                                isEstimated = solarSummary.isEstimatedViaElectricityTariff,
                            )
                        }
                    } else if (projection != null) {
                        val balanceEur = projection.projectedBalanceEur
                        when {
                            hasPrepaymentConfigured && balanceEur != null -> {
                                AmpelStatusPill(
                                    status = projection.status,
                                    labelOverride = GermanNumberFormat.formatCurrency(balanceEur, signed = true),
                                )
                            }
                            !hasPrepaymentConfigured && projection.projectedNetCostEur != null -> {
                                NeutralStatusPill(label = stringResource(R.string.ampel_no_prepayment_short))
                            }
                            else -> {
                                AmpelStatusPill(status = projection.status)
                            }
                        }
                    }
                    summary.latestOutlier?.let { outlier ->
                        OutlierWarningBadge(
                            outlier = outlier,
                            onClick = { onOutlierBadgeClick(outlier) },
                        )
                    }
                }
                Text(
                    text = meter.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!meter.location.isNullOrBlank()) {
                    Text(
                        text = meter.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FilledTonalIconButton(
                onClick = onScanClick,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = mediumPair.container,
                    contentColor = mediumPair.accent,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoCamera,
                    contentDescription = stringResource(R.string.overview_scan_meter_cd, meter.name),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Register rows (1 row for single-register, 2 rows for HT/NT or PV bidirectional)
        summary.registerSummaries.forEachIndexed { idx, regSummary ->
            RegisterDashboardRow(
                regSummary = regSummary,
                showRoleLabel = summary.registerSummaries.size > 1,
            )
            if (idx < summary.registerSummaries.lastIndex) {
                Spacer(modifier = Modifier.height(2.dp))
            }
        }

        // Native Compose Canvas sparkline (daily-average per month, no partial-month cliff)
        if (summary.sparkline.hasEnoughData) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MeterSparkline(
                    values = summary.sparkline.monthlyValues,
                    accentColor = mediumPair.chartAccent,
                    surfaceColor = MaterialTheme.colorScheme.surface,
                    contentDescriptionText = stringResource(
                        R.string.overview_sparkline_cd,
                        meter.name,
                        summary.sparkline.monthlyValues.size,
                    ),
                    height = 36.dp,
                    fillTopAlpha = if (isDarkSurface) 0.28f else 0.22f,
                )
                val firstMonth = summary.sparkline.firstMonth
                val lastMonth = summary.sparkline.lastMonth
                if (firstMonth != null && lastMonth != null) {
                    Text(
                        text = GermanNumberFormat.formatMonthSpan(firstMonth, lastMonth, activeLocale),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.Start),
                    )
                }
            }
        }

        // Calm consolidated metadata line below sparkline
        val metaParts = if (meter.meterType.isBalconySolar) {
            val solar = summary.balconySolarSummary
            buildList {
                summary.latestReadingDate?.let { date ->
                    add(stringResource(R.string.overview_meta_as_of, GermanNumberFormat.formatDate(date)))
                }
                if (solar != null && solar.coveredDays > 0L) {
                    val genText = GermanNumberFormat.formatReading(
                        value = solar.periodGenerationKwh,
                        unit = MeasurementUnit.KWH,
                        maxFractionDigits = 1,
                    )
                    add(
                        stringResource(
                            if (solar.isCurrentCalendarYear) {
                                R.string.balcony_solar_meta_ytd_generation
                            } else {
                                R.string.balcony_solar_meta_period_generation
                            },
                            genText,
                        ),
                    )
                    solar.projectedAnnualGenerationKwh?.let { projectedKwh ->
                        add(
                            stringResource(
                                R.string.balcony_solar_meta_projected_year,
                                GermanNumberFormat.formatReading(projectedKwh, MeasurementUnit.KWH, maxFractionDigits = 0),
                            ),
                        )
                    }
                    when (solar.rateSource) {
                        SavingsRateSource.AUTO_ELECTRICITY_RATE -> solar.effectiveRateCtPerKwh?.let { rate ->
                            add(
                                stringResource(
                                    R.string.balcony_solar_rate_auto_short,
                                    GermanNumberFormat.formatCtPerKwh(rate),
                                ),
                            )
                        }
                        SavingsRateSource.CUSTOM_RATE -> solar.effectiveRateCtPerKwh?.let { rate ->
                            add(
                                stringResource(
                                    R.string.balcony_solar_rate_custom_short,
                                    GermanNumberFormat.formatCtPerKwh(rate),
                                ),
                            )
                        }
                        SavingsRateSource.NONE -> Unit
                    }
                }
            }
        } else {
            val observedCost = summary.observedPeriodCost?.netCostEur
            buildList {
                summary.latestReadingDate?.let { date ->
                    add(stringResource(R.string.overview_meta_as_of, GermanNumberFormat.formatDate(date)))
                }
                observedCost?.let { cost ->
                    add(stringResource(R.string.overview_meta_cycle, GermanNumberFormat.formatCurrency(cost)))
                }
                summary.activeContractName?.let { contract ->
                    add(contract)
                }
            }
        }
        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (meter.meterType.isBalconySolar) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SolarSavingsPill(
    savingsEur: BigDecimal,
    isEstimated: Boolean,
) {
    val pair = MeterPulseThemeTokens.semanticColors.pvFeedIn
    val formatted = GermanNumberFormat.formatCurrency(savingsEur)
    val label = stringResource(
        if (isEstimated) R.string.balcony_solar_saved_badge_estimated else R.string.balcony_solar_saved_badge_custom,
        formatted,
    )
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = pair.container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Savings,
                contentDescription = label,
                tint = pair.accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                color = pair.accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun OutlierWarningBadge(
    outlier: OutlierAssessment,
    onClick: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val isExtreme = outlier.level == OutlierLevel.EXTREME_JUMP
    val accent = if (isExtreme) semantic.balanceDeficit else semantic.balanceOnTrack
    val container = if (isExtreme) semantic.balanceDeficitContainer else semantic.balanceOnTrackContainer
    val label = stringResource(R.string.outlier_badge_percent, outlier.percentAboveBaseline)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = container,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.outlier_badge_cd),
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = stringResource(R.string.outlier_badge_cd),
                tint = accent,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.SemiBold,
                ).withTabularNumerals(),
                color = accent,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun RegisterDashboardRow(
    regSummary: RegisterSummary,
    showRoleLabel: Boolean,
) {
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(regSummary.register.medium)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            if (showRoleLabel) {
                val roleLabel = stringResource(regSummary.register.role.labelRes())
                Text(
                    text = buildString {
                        append(roleLabel)
                        if (regSummary.register.obisCode != null) {
                            append(" (${regSummary.register.obisCode})")
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = pair.accent,
                )
            }
            Text(
                text = regSummary.latestReading?.let {
                    GermanNumberFormat.formatReading(it.value, regSummary.register.unit)
                } ?: stringResource(R.string.overview_no_reading_yet),
                style = if (showRoleLabel) {
                    MaterialTheme.typography.titleMedium.withTabularNumerals()
                } else {
                    MaterialTheme.typography.headlineSmall.withTabularNumerals()
                },
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            if (regSummary.deltaSincePrevious != null) {
                Text(
                    text = GermanNumberFormat.formatDelta(
                        value = regSummary.deltaSincePrevious,
                        unit = regSummary.register.unit,
                    ),
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = pair.accent,
                )
            }
            if (regSummary.dailyAverage != null) {
                Text(
                    text = GermanNumberFormat.formatDailyAverage(
                        value = regSummary.dailyAverage,
                        unit = regSummary.register.unit,
                        perDaySuffix = stringResource(R.string.unit_per_day),
                    ),
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (regSummary.latestReading == null) {
                Text(
                    text = stringResource(R.string.overview_tap_to_start),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyMetersCard(
    privacyBadge: String,
    onCreateMeterClick: () -> Unit,
) {
    MeterPulseCard {
        Text(
            text = stringResource(R.string.overview_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.overview_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UtilityMedium.entries.forEach { medium ->
                MediumSemanticBadge(medium = medium)
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.settings_privacy_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = privacyBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
        FilledTonalButton(
            onClick = onCreateMeterClick,
            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(text = stringResource(R.string.overview_empty_cta))
        }
    }
}
