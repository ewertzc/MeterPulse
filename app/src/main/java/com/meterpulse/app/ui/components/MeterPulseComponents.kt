package com.meterpulse.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingFlat
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.SolarPower
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.OutlierAssessment
import com.meterpulse.app.domain.math.OutlierLevel
import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.domain.math.PlausibilitySeverity
import com.meterpulse.app.domain.math.PrepaymentRecommendation
import com.meterpulse.app.domain.math.PrepaymentTrafficLight
import com.meterpulse.app.domain.math.RecommendationAction
import com.meterpulse.app.domain.math.RecommendationScope
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.UtilityMedium
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

fun mediumIcon(medium: UtilityMedium): ImageVector = when (medium) {
    UtilityMedium.ELECTRICITY -> Icons.Rounded.Bolt
    UtilityMedium.PV_FEED_IN -> Icons.Rounded.SolarPower
    UtilityMedium.GAS -> Icons.Rounded.LocalFireDepartment
    UtilityMedium.HEAT -> Icons.Rounded.Thermostat
    UtilityMedium.WATER -> Icons.Rounded.WaterDrop
}

@Composable
fun MediumSemanticBadge(
    medium: UtilityMedium,
    modifier: Modifier = Modifier,
    labelOverride: String? = null,
) {
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(medium)
    val labelText = labelOverride ?: stringResource(medium.labelRes())
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = pair.container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = mediumIcon(medium),
                contentDescription = labelText,
                tint = pair.accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = labelText,
                style = MaterialTheme.typography.labelMedium,
                color = pair.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

data class AmpelVisualSpec(
    val label: String,
    val icon: ImageVector,
    val accent: Color,
    val container: Color,
)

@Composable
fun ampelVisualSpec(status: PrepaymentTrafficLight): AmpelVisualSpec {
    val semantic = MeterPulseThemeTokens.semanticColors
    val neutralAccent = MaterialTheme.colorScheme.onSurfaceVariant
    val neutralContainer = MaterialTheme.colorScheme.surfaceContainer
    val label = stringResource(status.labelRes())
    return when (status) {
        PrepaymentTrafficLight.CREDIT -> AmpelVisualSpec(
            label = label,
            icon = Icons.Rounded.CheckCircle,
            accent = semantic.balanceCredit,
            container = semantic.balanceCreditContainer,
        )
        PrepaymentTrafficLight.ON_TRACK -> AmpelVisualSpec(
            label = label,
            icon = Icons.AutoMirrored.Rounded.TrendingFlat,
            accent = semantic.balanceOnTrack,
            container = semantic.balanceOnTrackContainer,
        )
        PrepaymentTrafficLight.DEFICIT -> AmpelVisualSpec(
            label = label,
            icon = Icons.Rounded.WarningAmber,
            accent = semantic.balanceDeficit,
            container = semantic.balanceDeficitContainer,
        )
        PrepaymentTrafficLight.INSUFFICIENT_DATA -> AmpelVisualSpec(
            label = label,
            icon = Icons.Rounded.Info,
            accent = neutralAccent,
            container = neutralContainer,
        )
        PrepaymentTrafficLight.NO_CONTRACT_DATA -> AmpelVisualSpec(
            label = label,
            icon = Icons.Rounded.Info,
            accent = neutralAccent,
            container = neutralContainer,
        )
        PrepaymentTrafficLight.INCOMPLETE_TARIFF_DATA -> AmpelVisualSpec(
            label = label,
            icon = Icons.Rounded.WarningAmber,
            accent = semantic.balanceOnTrack,
            container = semantic.balanceOnTrackContainer,
        )
    }
}

@Composable
fun AmpelStatusPill(
    status: PrepaymentTrafficLight,
    modifier: Modifier = Modifier,
    labelOverride: String? = null,
) {
    val spec = ampelVisualSpec(status)
    val displayText = labelOverride ?: spec.label
    val statusDescription = if (labelOverride != null) {
        "${spec.label}: $labelOverride"
    } else {
        spec.label
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = spec.container,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = stringResource(R.string.ampel_status_cd, statusDescription),
                tint = spec.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = displayText,
                style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                color = spec.accent,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MeterPulseCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            colors = colors,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            colors = colors,
            border = border,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateSelectorField(
    label: String,
    date: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    onClear: (() -> Unit)? = null,
    maxDate: LocalDate? = null,
    initialPickerDate: LocalDate? = null,
    errorText: String? = null,
) {
    var showPicker by remember { mutableStateOf(false) }
    val resolvedPlaceholder = placeholder ?: stringResource(R.string.date_picker_placeholder)
    val borderColor = if (errorText != null) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OutlinedCard(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp)
                .clickable { showPicker = true },
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, borderColor),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (errorText != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = date?.let { GermanNumberFormat.formatDate(it) } ?: resolvedPlaceholder,
                        style = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                        color = if (date != null) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onClear != null && date != null) {
                        TextButton(
                            onClick = onClear,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.common_open))
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.CalendarToday,
                        contentDescription = stringResource(R.string.date_picker_select_cd, label),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }

    if (showPicker) {
        val rawInitial = date ?: initialPickerDate ?: LocalDate.now()
        val boundedInitial = if (maxDate != null && rawInitial.isAfter(maxDate)) maxDate else rawInitial
        val initialMillis = boundedInitial
            .atStartOfDay(ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val selectableDates = remember(maxDate) {
            if (maxDate == null) {
                DatePickerDefaults.AllDates
            } else {
                val maxMillisUtc = maxDate
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
                val maxYear = maxDate.year
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= maxMillisUtc
                    override fun isSelectableYear(year: Int): Boolean = year <= maxYear
                }
            }
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = selectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onDateSelected(picked)
                        }
                        showPicker = false
                    },
                ) {
                    Text(stringResource(R.string.common_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
fun PlausibilityFindingsBanner(
    findings: List<PlausibilityFinding>,
    unit: MeasurementUnit,
    onConfirmRollover: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (findings.isEmpty()) return
    val semantic = MeterPulseThemeTokens.semanticColors

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        findings.forEach { finding ->
            val (accent, container, icon) = when (finding.severity) {
                PlausibilitySeverity.ERROR -> Triple(
                    semantic.balanceDeficit,
                    semantic.balanceDeficitContainer,
                    Icons.Rounded.ErrorOutline,
                )
                PlausibilitySeverity.WARNING -> Triple(
                    semantic.balanceOnTrack,
                    semantic.balanceOnTrackContainer,
                    Icons.Rounded.WarningAmber,
                )
                PlausibilitySeverity.INFO -> Triple(
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    MaterialTheme.colorScheme.surfaceContainer,
                    Icons.Rounded.Info,
                )
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = container,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = stringResource(
                                when (finding.severity) {
                                    PlausibilitySeverity.ERROR -> R.string.plausibility_severity_error
                                    PlausibilitySeverity.WARNING -> R.string.plausibility_severity_warning
                                    PlausibilitySeverity.INFO -> R.string.plausibility_severity_info
                                },
                            ),
                            tint = accent,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                        )
                        Text(
                            text = formatPlausibilityFinding(finding, unit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    if (finding is PlausibilityFinding.LikelyRolloverDetected && onConfirmRollover != null) {
                        FilledTonalButton(
                            onClick = onConfirmRollover,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.plausibility_confirm_rollover,
                                    GermanNumberFormat.formatDelta(finding.suggestedWrappedDelta, unit),
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun formatPlausibilityFinding(
    finding: PlausibilityFinding,
    unit: MeasurementUnit,
): String = when (finding) {
    is PlausibilityFinding.NegativeValue ->
        stringResource(R.string.plausibility_negative)

    is PlausibilityFinding.ExceedsRolloverCapacity ->
        stringResource(
            R.string.plausibility_exceeds_rollover,
            finding.rolloverDigits,
            GermanNumberFormat.formatReading(finding.capacityLimit, unit),
        )

    PlausibilityFinding.MissingRolloverDigits ->
        stringResource(R.string.plausibility_missing_rollover_digits)

    is PlausibilityFinding.FutureDate ->
        stringResource(R.string.plausibility_future_date, GermanNumberFormat.formatDate(finding.candidateDate))

    is PlausibilityFinding.DuplicateDate ->
        stringResource(R.string.plausibility_duplicate_date, GermanNumberFormat.formatDate(finding.date))

    is PlausibilityFinding.BackwardsReading ->
        stringResource(
            R.string.plausibility_backwards,
            GermanNumberFormat.formatDate(finding.previousDate),
            GermanNumberFormat.formatReading(finding.previousValue, unit),
        )

    is PlausibilityFinding.LikelyRolloverDetected ->
        stringResource(
            R.string.plausibility_likely_rollover,
            GermanNumberFormat.formatReading(finding.previousValue, unit),
            GermanNumberFormat.formatReading(finding.candidateValue, unit),
            GermanNumberFormat.formatDelta(finding.suggestedWrappedDelta, unit),
        )

    is PlausibilityFinding.RolloverFlagWithoutWrap ->
        stringResource(
            R.string.plausibility_rollover_no_wrap,
            GermanNumberFormat.formatReading(finding.previousValue, unit),
        )

    is PlausibilityFinding.ExceedsNextReading ->
        stringResource(
            R.string.plausibility_exceeds_next,
            GermanNumberFormat.formatDate(finding.nextDate),
            GermanNumberFormat.formatReading(finding.nextValue, unit),
        )

    is PlausibilityFinding.ImplausibleJump -> {
        val perDaySuffix = stringResource(R.string.unit_per_day)
        val currentRate = GermanNumberFormat.formatDailyAverage(finding.candidateDailyRate, unit, perDaySuffix)
        val baseline = finding.baselineDailyRate?.let { GermanNumberFormat.formatDailyAverage(it, unit, perDaySuffix) }
        if (baseline != null) {
            stringResource(R.string.plausibility_jump_with_baseline, currentRate, baseline)
        } else {
            stringResource(R.string.plausibility_jump_no_baseline, currentRate)
        }
    }

    is PlausibilityFinding.ZeroConsumption ->
        stringResource(R.string.plausibility_zero_consumption, finding.daysSincePrevious)
}

@Composable
fun OutlierPreSaveConfirmationDialog(
    outliers: List<OutlierAssessment>,
    showRegisterRole: Boolean,
    onCorrect: () -> Unit,
    onSaveAnyway: () -> Unit,
) {
    if (outliers.isEmpty()) return
    val semantic = MeterPulseThemeTokens.semanticColors
    val perDaySuffix = stringResource(R.string.unit_per_day)
    val isExtreme = outliers.any { it.level == OutlierLevel.EXTREME_JUMP }

    AlertDialog(
        onDismissRequest = onCorrect,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (isExtreme) semantic.balanceDeficit else semantic.balanceOnTrack,
            )
        },
        title = {
            Text(
                text = stringResource(
                    if (isExtreme) {
                        R.string.outlier_dialog_title_extreme
                    } else {
                        R.string.outlier_dialog_title_high
                    },
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                outliers.forEach { outlier ->
                    val currentRate = GermanNumberFormat.formatDailyAverage(
                        value = outlier.candidateDailyRate,
                        unit = outlier.unit,
                        perDaySuffix = perDaySuffix,
                    ).removePrefix("Ø ")
                    val medianRate = GermanNumberFormat.formatDailyAverage(
                        value = outlier.baselineMedianDailyRate,
                        unit = outlier.unit,
                        perDaySuffix = perDaySuffix,
                    )
                    val comparisonLine = stringResource(
                        R.string.outlier_dialog_comparison_line,
                        currentRate,
                        medianRate,
                        outlier.percentAboveBaseline,
                    )
                    val fullLine = if (showRegisterRole) {
                        "${stringResource(outlier.registerRole.labelRes())}: $comparisonLine"
                    } else {
                        comparisonLine
                    }
                    Text(
                        text = fullLine,
                        style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = stringResource(R.string.outlier_dialog_neutral_question),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSaveAnyway) {
                Text(stringResource(R.string.outlier_dialog_save_anyway))
            }
        },
        dismissButton = {
            FilledTonalButton(onClick = onCorrect) {
                Text(stringResource(R.string.outlier_dialog_correct))
            }
        },
    )
}

@Composable
fun OutlierInfoDialog(
    meterName: String,
    outlier: OutlierAssessment,
    onDismiss: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val perDaySuffix = stringResource(R.string.unit_per_day)
    val isExtreme = outlier.level == OutlierLevel.EXTREME_JUMP
    val currentRate = GermanNumberFormat.formatDailyAverage(
        value = outlier.candidateDailyRate,
        unit = outlier.unit,
        perDaySuffix = perDaySuffix,
    ).removePrefix("Ø ")
    val medianRate = GermanNumberFormat.formatDailyAverage(
        value = outlier.baselineMedianDailyRate,
        unit = outlier.unit,
        perDaySuffix = perDaySuffix,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (isExtreme) semantic.balanceDeficit else semantic.balanceOnTrack,
            )
        },
        title = { Text(text = meterName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.outlier_dialog_comparison_line,
                        currentRate,
                        medianRate,
                        outlier.percentAboveBaseline,
                    ),
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.outlier_badge_info_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}

/**
 * Compact single-line prepayment recommendation row used in Meter Detail, Contracts, and Overview.
 * Always pairs semantic icon + tint + explicit label (never conveys status by color alone).
 */
@Composable
fun PrepaymentRecommendationLine(
    recommendation: PrepaymentRecommendation,
    modifier: Modifier = Modifier,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val amountText = GermanNumberFormat.formatCompactEuro(recommendation.recommendedMonthlyEur)
    val deltaText = GermanNumberFormat.formatCompactEuro(recommendation.deltaEur, signed = true)

    val icon: ImageVector
    val tint: Color
    val textColor: Color
    val label: String

    when {
        recommendation.isAlreadyCovered -> {
            icon = Icons.Rounded.CheckCircle
            tint = semantic.balanceCredit
            textColor = semantic.balanceCredit
            label = stringResource(R.string.prepayment_rec_already_covered)
        }

        recommendation.action == RecommendationAction.ON_TRACK -> {
            icon = Icons.Rounded.CheckCircle
            tint = MaterialTheme.colorScheme.onSurfaceVariant
            textColor = MaterialTheme.colorScheme.onSurfaceVariant
            label = stringResource(R.string.prepayment_rec_on_track)
        }

        recommendation.action == RecommendationAction.SET_INITIAL -> {
            icon = Icons.Rounded.Info
            tint = MaterialTheme.colorScheme.onSurfaceVariant
            textColor = MaterialTheme.colorScheme.onSurfaceVariant
            label = when {
                recommendation.scope == RecommendationScope.NEXT_CYCLE ->
                    stringResource(R.string.prepayment_rec_initial_next_cycle, amountText)
                recommendation.remainingInstallments == 1 ->
                    stringResource(R.string.prepayment_rec_initial_remaining_one, amountText)
                else ->
                    stringResource(
                        R.string.prepayment_rec_initial_remaining,
                        amountText,
                        recommendation.remainingInstallments,
                    )
            }
        }

        recommendation.action == RecommendationAction.INCREASE -> {
            icon = Icons.AutoMirrored.Rounded.TrendingUp
            tint = semantic.balanceDeficit
            textColor = semantic.balanceDeficit
            label = when {
                recommendation.scope == RecommendationScope.NEXT_CYCLE ->
                    stringResource(R.string.prepayment_rec_next_cycle, amountText, deltaText)
                recommendation.remainingInstallments == 1 ->
                    stringResource(R.string.prepayment_rec_remaining_one, amountText, deltaText)
                else ->
                    stringResource(
                        R.string.prepayment_rec_remaining,
                        amountText,
                        deltaText,
                        recommendation.remainingInstallments,
                    )
            }
        }

        else -> {
            icon = Icons.AutoMirrored.Rounded.TrendingDown
            tint = semantic.balanceCredit
            textColor = semantic.balanceCredit
            label = when {
                recommendation.scope == RecommendationScope.NEXT_CYCLE ->
                    stringResource(R.string.prepayment_rec_next_cycle, amountText, deltaText)
                recommendation.remainingInstallments == 1 ->
                    stringResource(R.string.prepayment_rec_remaining_one, amountText, deltaText)
                else ->
                    stringResource(
                        R.string.prepayment_rec_remaining,
                        amountText,
                        deltaText,
                        recommendation.remainingInstallments,
                    )
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
            color = textColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
