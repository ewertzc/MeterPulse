package com.meterpulse.app.ui.contracts

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.RecommendationAction
import com.meterpulse.app.domain.math.RecommendationScope
import com.meterpulse.app.domain.model.ContractWithPeriods
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.TariffPeriod
import com.meterpulse.app.domain.usecase.ContractCardInsights
import com.meterpulse.app.domain.usecase.ContractCycleProgress
import com.meterpulse.app.domain.usecase.ContractsPrepaymentHeroSummary
import com.meterpulse.app.domain.usecase.PrepaymentScaleModel
import com.meterpulse.app.domain.usecase.PrepaymentScaleTone
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.math.BigDecimal

/**
 * Compact top hero card summarizing total monthly prepayments across active utility contracts
 * with a medium-colored stacked mix bar and dot legend (consistent with Overview visual language).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContractsPrepaymentHeroCard(
    hero: ContractsPrepaymentHeroSummary,
    modifier: Modifier = Modifier,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val totalMonthlyFormatted = GermanNumberFormat.formatCompactEuro(hero.totalMonthlyPrepaymentEur)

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.contracts_hero_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.contracts_hero_per_month, totalMonthlyFormatted),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)
                            .withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                    modifier = Modifier.padding(start = 8.dp),
                ) {
                    Text(
                        text = if (hero.activeContractCount == 1) {
                            stringResource(R.string.contracts_hero_active_one)
                        } else {
                            stringResource(R.string.contracts_hero_active_many, hero.activeContractCount)
                        },
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    if (hero.hasPositivePrepayments) {
                        Text(
                            text = stringResource(
                                R.string.contracts_hero_annual_total,
                                GermanNumberFormat.formatCompactEuro(hero.totalAnnualPrepaymentEur),
                            ),
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                        )
                    }
                }
            }

            if (hero.hasPositivePrepayments) {
                val barCd = stringResource(
                    R.string.contracts_hero_mix_bar_cd,
                    hero.segments.size,
                    totalMonthlyFormatted,
                )
                val segmentColors = hero.segments.map { semantic.forMedium(it.medium).chartAccent }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .semantics { contentDescription = barCd },
                ) {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@Canvas
                    val positiveSegments = hero.segments.filter { it.shareFraction > 0f }
                    if (positiveSegments.isEmpty()) return@Canvas

                    val gapPx = if (positiveSegments.size > 1) 2.5.dp.toPx() else 0f
                    val totalGap = gapPx * (positiveSegments.size - 1)
                    val usableWidth = (w - totalGap).coerceAtLeast(1f)
                    val radius = CornerRadius(h * 0.5f, h * 0.5f)
                    val sumFraction = positiveSegments.sumOf { it.shareFraction.toDouble() }
                        .toFloat()
                        .coerceAtLeast(1e-6f)

                    var cursorX = 0f
                    positiveSegments.forEachIndexed { idx, seg ->
                        val color = segmentColors[hero.segments.indexOf(seg)]
                        val segW = if (idx == positiveSegments.lastIndex) {
                            (w - cursorX).coerceAtLeast(0f)
                        } else {
                            (usableWidth * (seg.shareFraction / sumFraction)).coerceAtLeast(h.coerceAtMost(usableWidth))
                        }
                        if (segW > 0f) {
                            drawRoundRect(
                                color = color,
                                topLeft = Offset(cursorX, 0f),
                                size = Size(segW.coerceAtMost(w - cursorX), h),
                                cornerRadius = radius,
                            )
                        }
                        cursorX += segW + gapPx
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    hero.segments.forEach { seg ->
                        val accent = semantic.forMedium(seg.medium).chartAccent
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Text(
                                text = stringResource(
                                    R.string.contracts_hero_legend_item,
                                    stringResource(seg.medium.labelRes()),
                                    GermanNumberFormat.formatCompactEuro(seg.monthlyPrepaymentEur),
                                    seg.sharePercent,
                                ),
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.contracts_hero_zero_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Slim 1-line provider reporting & handover checklist strip (`48.dp`) replacing the tall card.
 */
@Composable
internal fun ProviderReportCompactStrip(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val openCd = stringResource(R.string.report_entry_open_cd)
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .semantics { contentDescription = openCd },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Checklist,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.contracts_report_strip_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Decluttered visual contract card with integrated meter badge header, single `⋮` menu,
 * billing-cycle progress bar, equal-height 3-column tariff grid, visual Ist-vs-Recommendation
 * prepayment scale, collapsible tariff periods (with upcoming period hint), and side-by-side CTAs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VisualContractCard(
    contractWithPeriods: ContractWithPeriods,
    meterType: MeterType,
    meterName: String,
    insights: ContractCardInsights,
    onEditContract: () -> Unit,
    onDeleteContract: () -> Unit,
    onAddTariffPeriod: () -> Unit,
    onEditTariffPeriod: (TariffPeriod) -> Unit,
    onDeleteTariffPeriod: (TariffPeriod) -> Unit,
    modifier: Modifier = Modifier,
    isExpired: Boolean = false,
    isArchived: Boolean = false,
    allowCompareTariff: Boolean = true,
    allowBillCheck: Boolean = false,
    onCompareTariff: () -> Unit = {},
    onCheckBill: () -> Unit = {},
) {
    val contract = contractWithPeriods.contract
    val isBalconySolar = meterType.isBalconySolar
    val mediumPair = MeterPulseThemeTokens.semanticColors.forMedium(meterType.primaryMedium)
    val sortedPeriods = remember(contractWithPeriods.tariffPeriods) {
        contractWithPeriods.tariffPeriods.sortedByDescending { it.validFrom }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    var periodsExpanded by rememberSaveable(contract.id) { mutableStateOf(false) }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            // Row 1: Integrated meter badge + optional status tag + single ⋮ menu
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MediumSemanticBadge(
                        medium = meterType.primaryMedium,
                        labelOverride = meterName,
                    )
                    if (isArchived) {
                        StatusMiniChip(text = stringResource(R.string.meter_detail_archived_badge))
                    } else if (isExpired) {
                        StatusMiniChip(text = stringResource(R.string.contracts_ended_chip))
                    } else if (!contract.isActive) {
                        StatusMiniChip(text = stringResource(R.string.contracts_inactive_chip))
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.contracts_card_more_cd),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        if (!isBalconySolar) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.contracts_card_menu_edit)) },
                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onEditContract()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.contracts_card_menu_add_period)) },
                            leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onAddTariffPeriod()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.contracts_card_menu_delete),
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
                                onDeleteContract()
                            },
                        )
                    }
                }
            }

            // Row 2: Provider · Tariff title + optional contract number subtitle
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isBalconySolar) {
                        stringResource(R.string.contracts_solar_custom_card_title)
                    } else {
                        "${contract.providerName} · ${contract.tariffName}"
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = if (isBalconySolar) {
                    stringResource(R.string.contracts_solar_custom_card_subtitle)
                } else {
                    contract.contractNumber?.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.common_nr_prefix, it)
                    }
                }
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Row 3: Running Billing Cycle Progress Bar (active utility contracts only)
            insights.cycleProgress?.let { cycle ->
                BillingCycleProgressRow(
                    progress = cycle,
                    accentColor = mediumPair.chartAccent,
                )
            }

            // Row 4: 3-Column Equal-Height Tariff Grid (or Balcony Solar single rate tile)
            insights.activePeriod?.let { activePeriod ->
                if (isBalconySolar) {
                    BalconySolarRateTile(period = activePeriod)
                } else {
                    ThreeColumnTariffGrid(
                        period = activePeriod,
                        meterType = meterType,
                        prepaymentMonthsPerYear = contract.prepaymentMonthsPerYear,
                    )
                }
            }

            // Row 5: Visual Prepayment Scale (Ist vs. Empfehlung — active utility contracts)
            insights.prepaymentScale?.let { scale ->
                PrepaymentComparisonScaleBlock(scale = scale)
            }

            // Row 6: Collapsible Tariff Periods (collapsed by default)
            if (sortedPeriods.isEmpty()) {
                Text(
                    text = stringResource(R.string.contracts_no_periods),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(
                    onClick = onAddTariffPeriod,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.contracts_add_first_period))
                }
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                val anchorDate = insights.activePeriod?.validFrom ?: sortedPeriods.first().validFrom
                val toggleLabel = if (sortedPeriods.size == 1) {
                    stringResource(
                        R.string.contracts_periods_toggle_single,
                        GermanNumberFormat.formatDate(anchorDate),
                    )
                } else {
                    stringResource(
                        R.string.contracts_periods_toggle_many,
                        GermanNumberFormat.formatDate(anchorDate),
                        sortedPeriods.size,
                    )
                }
                val toggleCd = stringResource(
                    if (periodsExpanded) R.string.contracts_periods_collapse_cd else R.string.contracts_periods_expand_cd,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { periodsExpanded = !periodsExpanded }
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = toggleLabel,
                            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        insights.upcomingPeriodStartDate?.let { upcomingDate ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.contracts_periods_upcoming_badge,
                                        GermanNumberFormat.formatShortDate(upcomingDate),
                                    ),
                                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Icon(
                        imageVector = if (periodsExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = toggleCd,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }

                AnimatedVisibility(visible = periodsExpanded) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sortedPeriods.forEach { period ->
                            CompactTariffPeriodItem(
                                period = period,
                                meterType = meterType,
                                onEdit = { onEditTariffPeriod(period) },
                                onDelete = { onDeleteTariffPeriod(period) },
                            )
                        }
                        TextButton(
                            onClick = onAddTariffPeriod,
                            modifier = Modifier
                                .align(Alignment.End)
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(
                                    if (isBalconySolar) {
                                        R.string.contracts_solar_add_period
                                    } else {
                                        R.string.contracts_card_menu_add_period
                                    },
                                ),
                            )
                        }
                    }
                }

                // Row 7: Bottom side-by-side CTAs (Check bill & Compare tariff)
                val showCompareAction = !isExpired && !isArchived && allowCompareTariff && contract.isActive
                val showBillCheckAction = allowBillCheck && !isBalconySolar
                if (showCompareAction && showBillCheckAction) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onCheckBill,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.contracts_check_bill_action),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = onCompareTariff,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.contracts_compare_tariff_action),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else if (showBillCheckAction) {
                    FilledTonalButton(
                        onClick = onCheckBill,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ReceiptLong,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.contracts_check_bill_action),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (showCompareAction) {
                    OutlinedButton(
                        onClick = onCompareTariff,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.contracts_compare_tariff_action),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BillingCycleProgressRow(
    progress: ContractCycleProgress,
    accentColor: Color,
) {
    val startStr = GermanNumberFormat.formatDayMonth(
        progress.cycleRange.startInclusive.monthValue,
        progress.cycleRange.startInclusive.dayOfMonth,
    )
    val endStr = GermanNumberFormat.formatDayMonth(
        progress.cycleRange.endInclusive.monthValue,
        progress.cycleRange.endInclusive.dayOfMonth,
    )
    val remainingText = when (progress.remainingDays) {
        0L -> stringResource(R.string.contracts_cycle_last_day)
        1L -> stringResource(R.string.contracts_cycle_days_left_one)
        else -> stringResource(R.string.contracts_cycle_days_left_many, progress.remainingDays)
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainer
    val barCd = stringResource(R.string.contracts_cycle_bar_cd, progress.progressPercent, remainingText)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.contracts_cycle_label, startStr, endStr),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = "${progress.progressPercent} % · $remainingText",
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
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
            val clamped = progress.progressFraction.coerceIn(0f, 1f)
            if (clamped > 0f) {
                val fillW = (w * clamped).coerceAtLeast(h.coerceAtMost(w))
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW, h),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun ThreeColumnTariffGrid(
    period: TariffPeriod,
    meterType: MeterType,
    prepaymentMonthsPerYear: Int,
) {
    val col1Label: String
    val col1Primary: String
    val col1Secondary: String?

    when (meterType) {
        MeterType.ELECTRICITY_SINGLE, MeterType.HEAT_KWH -> {
            col1Label = stringResource(R.string.contracts_grid_work_price)
            col1Primary = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatCtPerKwh(it) } ?: "–"
            col1Secondary = null
        }
        MeterType.ELECTRICITY_DUAL_HT_NT -> {
            col1Label = stringResource(R.string.contracts_grid_ht_nt)
            val ht = period.workPriceHtCtPerKwh?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 2) } ?: "–"
            val nt = period.workPriceNtCtPerKwh?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 2) } ?: "–"
            col1Primary = "HT $ht ct"
            col1Secondary = "NT $nt ct"
        }
        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
            col1Label = stringResource(R.string.contracts_grid_import_feed_in)
            val imp = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 2) } ?: "–"
            val feed = period.feedInTariffCtPerKwh?.let { GermanNumberFormat.formatReading(it, maxFractionDigits = 2) } ?: "–"
            col1Primary = "$imp ct"
            col1Secondary = "PV $feed ct"
        }
        MeterType.PV_FEED_IN_ONLY -> {
            col1Label = stringResource(R.string.contracts_grid_feed_in)
            col1Primary = period.feedInTariffCtPerKwh?.let { GermanNumberFormat.formatCtPerKwh(it) } ?: "–"
            col1Secondary = null
        }
        MeterType.GAS -> {
            col1Label = stringResource(R.string.contracts_grid_work_price)
            col1Primary = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatCtPerKwh(it) } ?: "–"
            col1Secondary = null
        }
        MeterType.WATER_COLD, MeterType.WATER_HOT, MeterType.WATER_GARDEN -> {
            col1Label = stringResource(R.string.contracts_grid_water)
            col1Primary = period.waterPriceEurPerM3?.let { GermanNumberFormat.formatEurPerM3(it) } ?: "–"
            col1Secondary = null
        }
        MeterType.BALCONY_SOLAR -> {
            col1Label = stringResource(R.string.contracts_grid_work_price)
            col1Primary = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatCtPerKwh(it) } ?: "–"
            col1Secondary = null
        }
    }

    val baseValue = stringResource(
        R.string.contracts_grid_per_month_short,
        GermanNumberFormat.formatCompactEuro(period.basePriceEurPerMonth),
    )
    val prepaymentValue = stringResource(
        R.string.contracts_grid_per_month_short,
        GermanNumberFormat.formatCompactEuro(period.monthlyPrepaymentEur),
    )
    val prepaymentSub = if (prepaymentMonthsPerYear != 12) {
        stringResource(R.string.contracts_grid_installments_suffix, prepaymentMonthsPerYear)
    } else {
        null
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TariffGridTile(
                label = col1Label,
                primaryValue = col1Primary,
                secondaryValue = col1Secondary,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            TariffGridTile(
                label = stringResource(R.string.contracts_grid_base_fee),
                primaryValue = baseValue,
                secondaryValue = null,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            TariffGridTile(
                label = stringResource(R.string.contracts_grid_prepayment),
                primaryValue = prepaymentValue,
                secondaryValue = prepaymentSub,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }

        // Concise secondary technical tariff metadata (Gas z/Hs, Water wastewater, Annual bonus)
        val extraParts = buildList {
            if (meterType == MeterType.GAS && period.gasZFactor != null && period.gasCalorificValueHs != null) {
                add(
                    "z=${GermanNumberFormat.formatInputDecimal(period.gasZFactor)} · Hs=${GermanNumberFormat.formatInputDecimal(period.gasCalorificValueHs)} kWh/m³",
                )
            }
            if (meterType.isWater) {
                if (period.excludeWastewater || meterType.excludeWastewaterByDefault) {
                    add(stringResource(R.string.contracts_tag_no_wastewater))
                } else {
                    period.wastewaterPriceEurPerM3?.let { ww ->
                        add(stringResource(R.string.contracts_grid_water_wastewater, GermanNumberFormat.formatEurPerM3(ww)))
                    }
                }
            }
            if (period.annualBonusEur > BigDecimal.ZERO) {
                add(
                    stringResource(
                        R.string.contracts_grid_bonus_year,
                        GermanNumberFormat.formatCompactEuro(period.annualBonusEur),
                    ),
                )
            }
        }
        if (extraParts.isNotEmpty()) {
            Text(
                text = extraParts.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TariffGridTile(
    label: String,
    primaryValue: String,
    secondaryValue: String?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = primaryValue,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    .withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondaryValue != null) {
                Text(
                    text = secondaryValue,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BalconySolarRateTile(
    period: TariffPeriod,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.contracts_solar_custom_card_title),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = period.workPriceCtPerKwh?.let { GermanNumberFormat.formatCtPerKwh(it) } ?: "–",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    .withTabularNumerals(),
                color = MeterPulseThemeTokens.semanticColors.pvFeedIn.accent,
            )
        }
    }
}

@Composable
private fun PrepaymentComparisonScaleBlock(
    scale: PrepaymentScaleModel,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val isDarkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.25f

    val accentColor: Color
    val containerColor: Color
    val icon: ImageVector

    when (scale.tone) {
        PrepaymentScaleTone.CREDIT_OR_ON_TRACK -> {
            accentColor = semantic.balanceCredit
            containerColor = semantic.balanceCreditContainer.copy(alpha = if (isDarkSurface) 0.55f else 0.65f)
            icon = if (scale.action == RecommendationAction.DECREASE && !scale.isAlreadyCovered) {
                Icons.AutoMirrored.Rounded.TrendingDown
            } else {
                Icons.Rounded.CheckCircle
            }
        }
        PrepaymentScaleTone.MILD_INCREASE -> {
            accentColor = semantic.balanceOnTrack
            containerColor = semantic.balanceOnTrackContainer.copy(alpha = if (isDarkSurface) 0.55f else 0.70f)
            icon = if (scale.action == RecommendationAction.SET_INITIAL) {
                Icons.Rounded.Info
            } else {
                Icons.AutoMirrored.Rounded.TrendingUp
            }
        }
        PrepaymentScaleTone.DEFICIT_INCREASE -> {
            accentColor = semantic.balanceDeficit
            containerColor = semantic.balanceDeficitContainer.copy(alpha = if (isDarkSurface) 0.60f else 0.68f)
            icon = Icons.Rounded.WarningAmber
        }
    }

    val scopeTitle = when {
        scale.scope == RecommendationScope.NEXT_CYCLE ->
            stringResource(R.string.contracts_scale_title_next)
        scale.remainingInstallments == 1 ->
            stringResource(R.string.contracts_scale_title_remaining_one)
        else ->
            stringResource(R.string.contracts_scale_title_remaining_many, scale.remainingInstallments)
    }

    val currentStr = GermanNumberFormat.formatCompactEuro(scale.currentMonthlyEur)
    val recommendedStr = GermanNumberFormat.formatCompactEuro(scale.recommendedMonthlyEur)
    val deltaStr = GermanNumberFormat.formatCompactEuro(scale.deltaEur, signed = true)

    val valueSummary = when {
        scale.isAlreadyCovered ->
            stringResource(R.string.contracts_scale_already_covered, currentStr)
        scale.action == RecommendationAction.ON_TRACK ->
            stringResource(R.string.contracts_scale_on_track, currentStr)
        scale.action == RecommendationAction.SET_INITIAL ->
            stringResource(R.string.contracts_scale_set_initial, recommendedStr)
        else ->
            stringResource(R.string.contracts_scale_arrow_delta, currentStr, recommendedStr, deltaStr)
    }

    val trackBg = MaterialTheme.colorScheme.surface.copy(alpha = if (isDarkSurface) 0.65f else 0.85f)
    val neutralCurrentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isDarkSurface) 0.55f else 0.42f)
    val surfaceHalo = MaterialTheme.colorScheme.surface
    val barCd = stringResource(R.string.contracts_scale_bar_cd, currentStr, recommendedStr)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = scopeTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = valueSummary,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        .withTabularNumerals(),
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }

            if (scale.hasVisualComparison) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .semantics { contentDescription = barCd },
                ) {
                    val w = size.width
                    val h = size.height
                    if (w <= 0f || h <= 0f) return@Canvas
                    val radius = CornerRadius(h * 0.5f, h * 0.5f)

                    drawRoundRect(
                        color = trackBg,
                        topLeft = Offset.Zero,
                        size = Size(w, h),
                        cornerRadius = radius,
                    )

                    val curF = scale.currentFraction.coerceIn(0f, 1f)
                    val recF = scale.recommendedFraction.coerceIn(0f, 1f)

                    when {
                        scale.action == RecommendationAction.ON_TRACK -> {
                            val fillW = (w * maxOf(curF, recF)).coerceAtLeast(h.coerceAtMost(w))
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset.Zero,
                                size = Size(fillW, h),
                                cornerRadius = radius,
                            )
                        }
                        recF >= curF -> {
                            // Need increase (or set initial): full recommended span tinted, current portion neutral
                            if (recF > 0f) {
                                drawRoundRect(
                                    color = accentColor,
                                    topLeft = Offset.Zero,
                                    size = Size((w * recF).coerceAtLeast(h.coerceAtMost(w)), h),
                                    cornerRadius = radius,
                                )
                            }
                            if (curF > 0f) {
                                drawRoundRect(
                                    color = neutralCurrentColor,
                                    topLeft = Offset.Zero,
                                    size = Size((w * curF).coerceAtLeast(h.coerceAtMost(w)), h),
                                    cornerRadius = radius,
                                )
                            }
                        }
                        else -> {
                            // Can decrease / savings headroom: current span softly tinted, target filled in green + tick
                            if (curF > 0f) {
                                drawRoundRect(
                                    color = accentColor.copy(alpha = 0.28f),
                                    topLeft = Offset.Zero,
                                    size = Size((w * curF).coerceAtLeast(h.coerceAtMost(w)), h),
                                    cornerRadius = radius,
                                )
                            }
                            if (recF > 0f) {
                                drawRoundRect(
                                    color = accentColor,
                                    topLeft = Offset.Zero,
                                    size = Size((w * recF).coerceAtLeast(h.coerceAtMost(w)), h),
                                    cornerRadius = radius,
                                )
                            }
                            val markerX = (w * recF).coerceIn(h * 0.5f, w - h * 0.5f)
                            drawCircle(color = surfaceHalo, radius = h * 0.6f, center = Offset(markerX, h * 0.5f))
                            drawCircle(color = accentColor, radius = h * 0.36f, center = Offset(markerX, h * 0.5f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactTariffPeriodItem(
    period: TariffPeriod,
    meterType: MeterType,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val rangeLabel = if (period.validUntil != null) {
                    stringResource(
                        R.string.contracts_period_from_to,
                        GermanNumberFormat.formatDate(period.validFrom),
                        GermanNumberFormat.formatDate(period.validUntil),
                    )
                } else {
                    stringResource(
                        R.string.contracts_period_from_open,
                        GermanNumberFormat.formatDate(period.validFrom),
                    )
                }
                Text(
                    text = rangeLabel,
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val summaryTags = buildList {
                    when (meterType) {
                        MeterType.ELECTRICITY_SINGLE, MeterType.HEAT_KWH -> {
                            period.workPriceCtPerKwh?.let { add(GermanNumberFormat.formatCtPerKwh(it)) }
                        }
                        MeterType.ELECTRICITY_DUAL_HT_NT -> {
                            period.workPriceHtCtPerKwh?.let { add("HT ${GermanNumberFormat.formatCtPerKwh(it)}") }
                            period.workPriceNtCtPerKwh?.let { add("NT ${GermanNumberFormat.formatCtPerKwh(it)}") }
                        }
                        MeterType.ELECTRICITY_BIDIRECTIONAL_PV -> {
                            period.workPriceCtPerKwh?.let { add(GermanNumberFormat.formatCtPerKwh(it)) }
                            period.feedInTariffCtPerKwh?.let { add("PV ${GermanNumberFormat.formatCtPerKwh(it)}") }
                        }
                        MeterType.PV_FEED_IN_ONLY -> {
                            period.feedInTariffCtPerKwh?.let { add(GermanNumberFormat.formatCtPerKwh(it)) }
                        }
                        MeterType.BALCONY_SOLAR -> {
                            period.workPriceCtPerKwh?.let { add(GermanNumberFormat.formatCtPerKwh(it)) }
                        }
                        MeterType.GAS -> {
                            period.workPriceCtPerKwh?.let { add(GermanNumberFormat.formatCtPerKwh(it)) }
                            if (period.gasZFactor != null && period.gasCalorificValueHs != null) {
                                add("z=${GermanNumberFormat.formatInputDecimal(period.gasZFactor)} · Hs=${GermanNumberFormat.formatInputDecimal(period.gasCalorificValueHs)}")
                            }
                        }
                        MeterType.WATER_COLD, MeterType.WATER_HOT, MeterType.WATER_GARDEN -> {
                            period.waterPriceEurPerM3?.let { add(GermanNumberFormat.formatEurPerM3(it)) }
                            if (period.excludeWastewater || meterType.excludeWastewaterByDefault) {
                                add(stringResource(R.string.contracts_tag_no_wastewater))
                            } else {
                                period.wastewaterPriceEurPerM3?.let {
                                    add(stringResource(R.string.contracts_grid_water_wastewater, GermanNumberFormat.formatEurPerM3(it)))
                                }
                            }
                        }
                    }
                    if (!meterType.isBalconySolar) {
                        add(
                            stringResource(
                                R.string.contracts_grid_per_month_short,
                                GermanNumberFormat.formatCompactEuro(period.basePriceEurPerMonth),
                            ),
                        )
                        add(
                            stringResource(
                                R.string.contracts_grid_per_month_short,
                                GermanNumberFormat.formatCompactEuro(period.monthlyPrepaymentEur),
                            ),
                        )
                    }
                }
                if (summaryTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = summaryTags.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.contracts_edit_period_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.contracts_delete_period_cd),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusMiniChip(
    text: String,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
