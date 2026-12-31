package com.meterpulse.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.csv.CsvImportPreview
import com.meterpulse.app.domain.csv.CsvRowIssue
import com.meterpulse.app.domain.csv.CsvRowIssueCode
import com.meterpulse.app.domain.csv.CsvTargetMode
import com.meterpulse.app.domain.math.PlausibilityFinding
import com.meterpulse.app.ui.components.MeterPulseCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CsvImportScreen(
    onBack: () -> Unit,
    onImportCompleted: (String) -> Unit,
    viewModel: CsvImportViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    val openCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = viewModel::onCsvFileSelected,
    )

    val launchFilePicker: () -> Unit = {
        openCsvLauncher.launch(
            arrayOf(
                "text/csv",
                "text/comma-separated-values",
                "text/tab-separated-values",
                "text/plain",
                "*/*",
            ),
        )
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                CsvImportEvent.FileTooLarge ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.csv_import_error_too_large))
                CsvImportEvent.EmptyFile ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.csv_import_error_empty))
                is CsvImportEvent.ReadError ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.csv_import_error_read, event.reason ?: "I/O"),
                    )
                is CsvImportEvent.ImportCommitted -> {
                    val message = resources.getString(R.string.csv_import_commit_success, event.importedCount)
                    onImportCompleted(message)
                }
                is CsvImportEvent.ImportCommitFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.csv_import_commit_error, event.reason ?: "DB"),
                    )
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.csv_import_screen_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.csv_import_back_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            when (uiState.step) {
                CsvWizardStep.PICK_FILE -> Unit
                CsvWizardStep.MAPPING -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = launchFilePicker,
                                enabled = !uiState.isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.csv_import_change_file))
                            }
                            Button(
                                onClick = viewModel::buildPreview,
                                enabled = !uiState.isBusy && uiState.canBuildPreview,
                                modifier = Modifier
                                    .weight(1.3f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.csv_import_to_preview_action))
                            }
                        }
                    }
                }
                CsvWizardStep.PREVIEW -> {
                    val validCount = uiState.preview?.validReadings?.size ?: 0
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = viewModel::returnToMapping,
                                enabled = !uiState.isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(stringResource(R.string.csv_import_back_to_mapping_action))
                            }
                            Button(
                                onClick = viewModel::commitImport,
                                enabled = !uiState.isBusy && validCount > 0,
                                modifier = Modifier
                                    .weight(1.4f)
                                    .defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text(
                                    text = if (validCount > 0) {
                                        stringResource(R.string.csv_import_commit_action, validCount)
                                    } else {
                                        stringResource(R.string.csv_import_commit_none)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            WizardStepIndicator(
                currentStep = uiState.step,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (uiState.availableRegisters.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.csv_import_no_meters_warning),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }

                when (uiState.step) {
                    CsvWizardStep.PICK_FILE -> {
                        PickCsvFileStep(
                            hasMeters = uiState.availableRegisters.isNotEmpty(),
                            isBusy = uiState.isBusy,
                            onPickFile = launchFilePicker,
                        )
                    }

                    CsvWizardStep.MAPPING -> {
                        MappingStep(
                            uiState = uiState,
                            onSelectDelimiter = viewModel::selectDelimiter,
                            onToggleHeader = viewModel::toggleHasHeaderRow,
                            onSelectSingleMode = viewModel::selectSingleRegisterMode,
                            onSelectAutoMode = viewModel::selectAutoMatchMode,
                            onSelectRegister = viewModel::selectTargetRegister,
                            onDateColumn = viewModel::updateDateColumn,
                            onValueColumn = viewModel::updateValueColumn,
                            onMeterNameColumn = viewModel::updateMeterNameColumn,
                            onMeterNumberColumn = viewModel::updateMeterNumberColumn,
                            onObisColumn = viewModel::updateObisOrRoleColumn,
                            onNoteColumn = viewModel::updateNoteColumn,
                            onReportedColumn = viewModel::updateReportedColumn,
                        )
                    }

                    CsvWizardStep.PREVIEW -> {
                        uiState.preview?.let { preview ->
                            PreviewStep(preview = preview)
                        }
                    }
                }

                Spacer(modifier = Modifier.padding(bottom = 12.dp))
            }
        }
    }
}

@Composable
private fun WizardStepIndicator(
    currentStep: CsvWizardStep,
    modifier: Modifier = Modifier,
) {
    val steps = listOf(
        CsvWizardStep.PICK_FILE to stringResource(R.string.csv_import_step_pick),
        CsvWizardStep.MAPPING to stringResource(R.string.csv_import_step_map),
        CsvWizardStep.PREVIEW to stringResource(R.string.csv_import_step_preview),
    )
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        steps.forEach { (step, label) ->
            val isCurrent = step == currentStep
            val isCompleted = step.ordinal < currentStep.ordinal
            val containerColor = when {
                isCurrent -> MaterialTheme.colorScheme.primaryContainer
                isCompleted -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> MaterialTheme.colorScheme.surfaceContainer
            }
            val contentColor = when {
                isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                color = containerColor,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun PickCsvFileStep(
    hasMeters: Boolean,
    isBusy: Boolean,
    onPickFile: () -> Unit,
) {
    MeterPulseCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.csv_import_pick_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(R.string.csv_import_pick_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.csv_import_pick_limits),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp),
            )
        }

        Button(
            onClick = onPickFile,
            enabled = hasMeters && !isBusy,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
        ) {
            Icon(imageVector = Icons.Rounded.UploadFile, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.csv_import_pick_button))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MappingStep(
    uiState: CsvImportUiState,
    onSelectDelimiter: (CsvDelimiter) -> Unit,
    onToggleHeader: (Boolean) -> Unit,
    onSelectSingleMode: () -> Unit,
    onSelectAutoMode: () -> Unit,
    onSelectRegister: (Long) -> Unit,
    onDateColumn: (Int?) -> Unit,
    onValueColumn: (Int?) -> Unit,
    onMeterNameColumn: (Int?) -> Unit,
    onMeterNumberColumn: (Int?) -> Unit,
    onObisColumn: (Int?) -> Unit,
    onNoteColumn: (Int?) -> Unit,
    onReportedColumn: (Int?) -> Unit,
) {
    // File summary chip
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(
                R.string.csv_import_file_summary,
                uiState.fileDisplayName.orEmpty(),
                uiState.totalDataRows,
            ),
            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }

    // Format & Target Card
    MeterPulseCard {
        Text(
            text = stringResource(R.string.csv_import_format_card_title),
            style = MaterialTheme.typography.titleMedium,
        )

        Text(
            text = stringResource(R.string.csv_import_delimiter_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.delimiter == CsvDelimiter.SEMICOLON,
                onClick = { onSelectDelimiter(CsvDelimiter.SEMICOLON) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = { Text(stringResource(R.string.csv_export_delimiter_semicolon)) },
            )
            FilterChip(
                selected = uiState.delimiter == CsvDelimiter.COMMA,
                onClick = { onSelectDelimiter(CsvDelimiter.COMMA) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = { Text(stringResource(R.string.csv_export_delimiter_comma)) },
            )
            FilterChip(
                selected = uiState.delimiter == CsvDelimiter.TAB,
                onClick = { onSelectDelimiter(CsvDelimiter.TAB) },
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = { Text(stringResource(R.string.csv_import_delimiter_tab)) },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.csv_import_header_toggle_title),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = uiState.hasHeaderRow,
                onCheckedChange = onToggleHeader,
                colors = MeterPulseSwitchDefaults.colors(),
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Text(
            text = stringResource(R.string.csv_import_target_mode_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = uiState.targetMode is CsvTargetMode.SingleRegister,
                onClick = onSelectSingleMode,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = { Text(stringResource(R.string.csv_import_target_single)) },
            )
            FilterChip(
                selected = uiState.targetMode is CsvTargetMode.AutoMatchFromColumns,
                onClick = onSelectAutoMode,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                label = { Text(stringResource(R.string.csv_import_target_auto)) },
            )
        }

        val singleTarget = uiState.targetMode as? CsvTargetMode.SingleRegister
        if (singleTarget != null && uiState.availableRegisters.isNotEmpty()) {
            RegisterDropdownSelector(
                label = stringResource(R.string.csv_import_target_register_label),
                options = uiState.availableRegisters,
                selectedRegisterId = singleTarget.registerId,
                onSelected = onSelectRegister,
            )
        }
    }

    // Column Mapping Card
    MeterPulseCard {
        Text(
            text = stringResource(R.string.csv_import_mapping_card_title),
            style = MaterialTheme.typography.titleMedium,
        )
        ColumnDropdownSelector(
            label = stringResource(R.string.csv_import_col_date),
            columns = uiState.headerColumns,
            selectedIndex = uiState.mapping.dateColumn,
            allowNone = false,
            onSelect = onDateColumn,
        )
        ColumnDropdownSelector(
            label = stringResource(R.string.csv_import_col_value),
            columns = uiState.headerColumns,
            selectedIndex = uiState.mapping.valueColumn,
            allowNone = false,
            onSelect = onValueColumn,
        )

        if (uiState.targetMode is CsvTargetMode.AutoMatchFromColumns) {
            ColumnDropdownSelector(
                label = stringResource(R.string.csv_import_col_meter_name),
                columns = uiState.headerColumns,
                selectedIndex = uiState.mapping.meterNameColumn,
                allowNone = true,
                onSelect = onMeterNameColumn,
            )
            ColumnDropdownSelector(
                label = stringResource(R.string.csv_import_col_meter_number),
                columns = uiState.headerColumns,
                selectedIndex = uiState.mapping.meterNumberColumn,
                allowNone = true,
                onSelect = onMeterNumberColumn,
            )
            ColumnDropdownSelector(
                label = stringResource(R.string.csv_import_col_obis_role),
                columns = uiState.headerColumns,
                selectedIndex = uiState.mapping.obisOrRoleColumn,
                allowNone = true,
                onSelect = onObisColumn,
            )
        }

        ColumnDropdownSelector(
            label = stringResource(R.string.csv_import_col_note),
            columns = uiState.headerColumns,
            selectedIndex = uiState.mapping.noteColumn,
            allowNone = true,
            onSelect = onNoteColumn,
        )
        ColumnDropdownSelector(
            label = stringResource(R.string.csv_import_col_reported),
            columns = uiState.headerColumns,
            selectedIndex = uiState.mapping.reportedColumn,
            allowNone = true,
            onSelect = onReportedColumn,
        )
    }

    // Sample rows card
    if (uiState.sampleRows.isNotEmpty()) {
        MeterPulseCard {
            Text(
                text = stringResource(R.string.csv_import_sample_title),
                style = MaterialTheme.typography.titleMedium,
            )
            uiState.sampleRows.forEachIndexed { idx, row ->
                Text(
                    text = row.joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (idx < uiState.sampleRows.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
private fun PreviewStep(preview: CsvImportPreview) {
    // Summary metrics grid
    MeterPulseCard {
        Text(
            text = stringResource(R.string.csv_import_preview_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewMetricTile(
                icon = Icons.Rounded.CheckCircle,
                label = stringResource(R.string.csv_import_preview_valid),
                count = preview.validReadings.size,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            PreviewMetricTile(
                icon = Icons.Rounded.ContentCopy,
                label = stringResource(R.string.csv_import_preview_duplicates),
                count = preview.duplicateTotalCount,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewMetricTile(
                icon = Icons.Rounded.ErrorOutline,
                label = stringResource(R.string.csv_import_preview_invalid),
                count = preview.invalidCount,
                tint = if (preview.invalidCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            PreviewMetricTile(
                icon = Icons.Rounded.WarningAmber,
                label = stringResource(R.string.csv_import_preview_warnings),
                count = preview.plausibilityWarningCount,
                tint = if (preview.plausibilityWarningCount > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }

        if (preview.duplicateTotalCount > 0) {
            Text(
                text = stringResource(
                    R.string.csv_import_preview_dup_detail,
                    preview.duplicateDbCount,
                    preview.duplicateInFileCount,
                ),
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (preview.truncatedByRowLimit) {
            Text(
                text = stringResource(R.string.csv_import_preview_truncated),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    // Plausibility notices
    if (preview.plausibilityNotices.isNotEmpty()) {
        MeterPulseCard {
            Text(
                text = stringResource(R.string.csv_import_preview_warnings_title),
                style = MaterialTheme.typography.titleMedium,
            )
            val resources = LocalResources.current
            val displayed = preview.plausibilityNotices.take(15)
            displayed.forEachIndexed { idx, notice ->
                val summary = notice.findings.joinToString("; ") { finding ->
                    resources.getString(findingLabelRes(finding))
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${stringResource(R.string.csv_import_preview_line_prefix, notice.lineNumber)} · ${notice.meterName} · ${notice.readingDate} · ${notice.value.toPlainString()}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                if (idx < displayed.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (preview.plausibilityWarningCount > displayed.size) {
                Text(
                    text = stringResource(
                        R.string.csv_import_preview_more_items,
                        preview.plausibilityWarningCount - displayed.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // Invalid rows
    if (preview.invalidRows.isNotEmpty()) {
        MeterPulseCard {
            Text(
                text = stringResource(R.string.csv_import_preview_errors_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            val displayed = preview.invalidRows.take(20)
            displayed.forEachIndexed { idx, issue ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${stringResource(R.string.csv_import_preview_line_prefix, issue.lineNumber)}: ${issueLabel(issue)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        issue.rawDetail?.let { detail ->
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (idx < displayed.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (preview.invalidCount > displayed.size) {
                Text(
                    text = stringResource(
                        R.string.csv_import_preview_more_items,
                        preview.invalidCount - displayed.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // Valid sample preview
    if (preview.validReadings.isNotEmpty()) {
        MeterPulseCard {
            Text(
                text = stringResource(R.string.csv_import_preview_valid_sample_title),
                style = MaterialTheme.typography.titleMedium,
            )
            val displayed = preview.validReadings.take(10)
            displayed.forEachIndexed { idx, reading ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${reading.meterName} · ${reading.registerRole.displayNameDe}",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append(reading.readingDate.toString())
                                reading.note?.let { n ->
                                    append(" · ")
                                    append(n)
                                }
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${reading.value.toPlainString()} ${reading.registerRole.unit.symbol}",
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (idx < displayed.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
            if (preview.validReadings.size > displayed.size) {
                Text(
                    text = stringResource(
                        R.string.csv_import_preview_more_items,
                        preview.validReadings.size - displayed.size,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PreviewMetricTile(
    icon: ImageVector,
    label: String,
    count: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
            Column {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RegisterDropdownSelector(
    label: String,
    options: List<CsvRegisterTargetOption>,
    selectedRegisterId: Long,
    onSelected: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedOption = options.firstOrNull { it.registerId == selectedRegisterId }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = selectedOption?.displayLabel ?: "",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(imageVector = Icons.Rounded.KeyboardArrowDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.displayLabel) },
                        onClick = {
                            expanded = false
                            onSelected(option.registerId)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnDropdownSelector(
    label: String,
    columns: List<String>,
    selectedIndex: Int?,
    allowNone: Boolean,
    onSelect: (Int?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val noneLabel = stringResource(R.string.csv_import_col_none)
    val selectedText = if (selectedIndex != null && selectedIndex in columns.indices) {
        stringResource(R.string.csv_import_col_item, selectedIndex + 1, columns[selectedIndex])
    } else {
        noneLabel
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = selectedText,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(imageVector = Icons.Rounded.KeyboardArrowDown, contentDescription = null)
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                if (allowNone) {
                    DropdownMenuItem(
                        text = { Text(noneLabel) },
                        onClick = {
                            expanded = false
                            onSelect(null)
                        },
                    )
                }
                columns.forEachIndexed { idx, colName ->
                    DropdownMenuItem(
                        text = {
                            Text(stringResource(R.string.csv_import_col_item, idx + 1, colName))
                        },
                        onClick = {
                            expanded = false
                            onSelect(idx)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun issueLabel(issue: CsvRowIssue): String = when (issue.code) {
    CsvRowIssueCode.MALFORMED_CSV_ROW -> stringResource(R.string.csv_issue_malformed)
    CsvRowIssueCode.FIELD_TOO_LONG -> stringResource(R.string.csv_issue_field_too_long)
    CsvRowIssueCode.MISSING_DATE -> stringResource(R.string.csv_issue_missing_date)
    CsvRowIssueCode.INVALID_DATE -> stringResource(R.string.csv_issue_invalid_date)
    CsvRowIssueCode.MISSING_VALUE -> stringResource(R.string.csv_issue_missing_value)
    CsvRowIssueCode.INVALID_VALUE -> stringResource(R.string.csv_issue_invalid_value)
    CsvRowIssueCode.NEGATIVE_VALUE -> stringResource(R.string.csv_issue_negative_value)
    CsvRowIssueCode.EXCEEDS_ROLLOVER_CAPACITY -> stringResource(R.string.csv_issue_exceeds_rollover)
    CsvRowIssueCode.TARGET_REGISTER_NOT_FOUND -> stringResource(R.string.csv_issue_target_not_found)
    CsvRowIssueCode.AMBIGUOUS_TARGET_REGISTER -> stringResource(R.string.csv_issue_target_ambiguous)
    CsvRowIssueCode.DUPLICATE_IN_DATABASE,
    CsvRowIssueCode.DUPLICATE_IN_FILE,
    -> stringResource(R.string.csv_import_preview_duplicates)
}

private fun findingLabelRes(finding: PlausibilityFinding): Int = when (finding) {
    is PlausibilityFinding.BackwardsReading -> R.string.csv_notice_backwards
    is PlausibilityFinding.ImplausibleJump -> R.string.csv_notice_jump
    is PlausibilityFinding.DuplicateDate -> R.string.csv_notice_duplicate_date
    is PlausibilityFinding.FutureDate -> R.string.csv_notice_future_date
    is PlausibilityFinding.LikelyRolloverDetected -> R.string.csv_notice_likely_rollover
    is PlausibilityFinding.ExceedsNextReading -> R.string.csv_notice_exceeds_next
    else -> R.string.csv_notice_generic
}
