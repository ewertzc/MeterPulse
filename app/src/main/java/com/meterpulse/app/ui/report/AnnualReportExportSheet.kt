package com.meterpulse.app.ui.report

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.report.ReportPeriodSpec
import com.meterpulse.app.domain.report.ReportScope
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.withTabularNumerals

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AnnualReportExportSheet(
    state: AnnualReportSheetState,
    onSelectPeriod: (ReportPeriodSpec) -> Unit,
    onToggleComparisonYear: (Int) -> Unit,
    onToggleAllComparisonYears: () -> Unit,
    onToggleComparePreviousCycle: (Boolean) -> Unit,
    onSelectScope: (ReportScope) -> Unit,
    onSaveViaSaf: () -> Unit,
    onSharePdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.pdf_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    enabled = !state.isExporting,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                    )
                }
            }

            Text(
                text = stringResource(R.string.pdf_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (state.isExporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (state.activeMeters.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.pdf_sheet_empty_meters),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                // 1. Period selection: Calendar years + Current billing cycle
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.pdf_sheet_period_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val isCycleSelected = state.selectedPeriod == ReportPeriodSpec.CurrentBillingCycle
                        FilterChip(
                            selected = isCycleSelected,
                            onClick = { onSelectPeriod(ReportPeriodSpec.CurrentBillingCycle) },
                            enabled = !state.isExporting,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(stringResource(R.string.pdf_sheet_period_billing_cycle)) },
                            leadingIcon = if (isCycleSelected) {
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

                        state.availableYears.forEach { year ->
                            val selected = state.selectedPeriod == ReportPeriodSpec.CalendarYear(year)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectPeriod(ReportPeriodSpec.CalendarYear(year)) },
                                enabled = !state.isExporting,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                label = {
                                    Text(
                                        text = year.toString(),
                                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                    )
                                },
                                leadingIcon = if (selected) {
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
                }

                // 1b. Optional multi-year / previous-cycle comparison selection
                when (state.selectedPeriod) {
                    is ReportPeriodSpec.CalendarYear -> {
                        if (state.availableComparisonYears.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.pdf_sheet_compare_years_label),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (state.availableComparisonYears.size >= 2) {
                                        TextButton(
                                            onClick = onToggleAllComparisonYears,
                                            enabled = !state.isExporting,
                                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    if (state.allComparisonYearsSelected) {
                                                        R.string.pdf_sheet_compare_none
                                                    } else {
                                                        R.string.pdf_sheet_compare_all
                                                    },
                                                ),
                                            )
                                        }
                                    }
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    state.availableComparisonYears.forEach { year ->
                                        val selected = year in state.selectedComparisonYears
                                        FilterChip(
                                            selected = selected,
                                            onClick = { onToggleComparisonYear(year) },
                                            enabled = !state.isExporting,
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                            label = {
                                                Text(
                                                    text = year.toString(),
                                                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                                )
                                            },
                                            leadingIcon = if (selected) {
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
                            }
                        }
                    }

                    ReportPeriodSpec.CurrentBillingCycle -> {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 52.dp)
                                    .toggleable(
                                        value = state.comparePreviousCycle,
                                        enabled = !state.isExporting,
                                        role = Role.Switch,
                                        onValueChange = onToggleComparePreviousCycle,
                                    )
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.pdf_sheet_compare_previous_cycle),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (!state.hasPreviousCycleData) {
                                        Text(
                                            text = stringResource(R.string.pdf_sheet_compare_previous_cycle_no_data),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Switch(
                                    checked = state.comparePreviousCycle,
                                    onCheckedChange = null,
                                    enabled = !state.isExporting,
                                    colors = MeterPulseSwitchDefaults.colors(),
                                )
                            }
                        }
                    }
                }

                // 2. Scope selection: All active meters or single meter
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.pdf_sheet_scope_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val allSelected = state.selectedScope == ReportScope.AllActiveMeters
                        FilterChip(
                            selected = allSelected,
                            onClick = { onSelectScope(ReportScope.AllActiveMeters) },
                            enabled = !state.isExporting,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(stringResource(R.string.pdf_sheet_scope_all)) },
                            leadingIcon = if (allSelected) {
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

                        state.activeMeters.forEach { meter ->
                            val selected = state.selectedScope == ReportScope.SingleMeter(meter.meterId)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectScope(ReportScope.SingleMeter(meter.meterId)) },
                                enabled = !state.isExporting,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                label = {
                                    Text(
                                        text = meter.meterName,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = if (selected) {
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
                }

                Text(
                    text = stringResource(R.string.pdf_sheet_filename_preview, state.suggestedFileName),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Export Actions: Save (SAF) + Share (FileProvider)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onSaveViaSaf,
                    enabled = state.canExport,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.pdf_sheet_save_action),
                        modifier = Modifier.padding(start = 6.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FilledTonalButton(
                    onClick = onSharePdf,
                    enabled = state.canExport,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.pdf_sheet_share_action),
                        modifier = Modifier.padding(start = 6.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
