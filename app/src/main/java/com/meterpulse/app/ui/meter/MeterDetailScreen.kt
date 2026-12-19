package com.meterpulse.app.ui.meter

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.math.BalconySolarSummary
import com.meterpulse.app.domain.math.InstallationDateError
import com.meterpulse.app.domain.math.SavingsRateSource
import com.meterpulse.app.domain.model.MeasurementUnit
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.ReadingKind
import com.meterpulse.app.domain.usecase.ReadingHistoryItem
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.components.OutlierPreSaveConfirmationDialog
import com.meterpulse.app.ui.components.PlausibilityFindingsBanner
import com.meterpulse.app.ui.components.PrepaymentRecommendationLine
import com.meterpulse.app.ui.ocr.ProofPhotoViewerDialog
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeterDetailScreen(
    onBack: () -> Unit,
    onQuickReadClick: (meterId: Long) -> Unit,
    onReplacedWithNewMeter: (newMeterId: Long) -> Unit,
    onExportQrLabel: (Meter) -> Unit = {},
    viewModel: MeterDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var viewingPhotoItem by remember { mutableStateOf<ReadingHistoryItem?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is MeterDetailEvent.ShowSnackbar -> snackbarHostState.showSnackbar(event.message)
                is MeterDetailEvent.NavigateToReplacedMeter -> onReplacedWithNewMeter(event.newMeterId)
                MeterDetailEvent.NavigateBack -> onBack()
            }
        }
    }

    val meterWithRegisters = uiState.meterWithRegisters

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = meterWithRegisters?.meter?.name
                            ?: stringResource(R.string.meter_detail_title_fallback),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.meter_detail_back_cd),
                        )
                    }
                },
                actions = {
                    if (meterWithRegisters != null && meterWithRegisters.meter.isActive) {
                        IconButton(
                            onClick = { onExportQrLabel(meterWithRegisters.meter) },
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.QrCode2,
                                contentDescription = stringResource(R.string.qr_label_single_action_cd),
                            )
                        }
                        IconButton(
                            onClick = viewModel::openEditMeterSheet,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.meter_detail_edit_cd),
                            )
                        }
                        IconButton(
                            onClick = viewModel::requestArchiveMeter,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Archive,
                                contentDescription = stringResource(R.string.meter_detail_archive_cd),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        if (meterWithRegisters == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(
                        if (uiState.isLoading) R.string.meter_detail_loading else R.string.meter_detail_not_found,
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            val meter = meterWithRegisters.meter
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Meter info card + quick actions
                item(key = "meter_info") {
                    MeterPulseCard {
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
                            }
                        }

                        Text(
                            text = stringResource(R.string.meter_detail_number_line, meter.meterNumber),
                            style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        val locPart = meter.location?.takeIf { it.isNotBlank() }?.let {
                            stringResource(R.string.meter_detail_location_part, it)
                        }
                        val rolloverPart = meter.rolloverDigits?.let {
                            stringResource(R.string.meter_detail_rollover_part, it)
                        }
                        val installedPart = meter.installedOn?.let {
                            stringResource(R.string.meter_detail_installed_part, GermanNumberFormat.formatDate(it))
                        }
                        val removedPart = meter.removedOn?.let {
                            stringResource(R.string.meter_detail_removed_part, GermanNumberFormat.formatDate(it))
                        }
                        val details = listOfNotNull(locPart, rolloverPart, installedPart, removedPart)
                        if (details.isNotEmpty()) {
                            Text(
                                text = details.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        uiState.balconySolarSummary?.let { solarSummary ->
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            BalconySolarDetailSummaryBlock(summary = solarSummary)
                        }

                        uiState.prepaymentRecommendation?.let { recommendation ->
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            )
                            PrepaymentRecommendationLine(recommendation = recommendation)
                        }

                        if (meter.isActive) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { onQuickReadClick(meter.id) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(stringResource(R.string.action_add_reading))
                                }
                                OutlinedButton(
                                    onClick = viewModel::openReplacementWizard,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapHoriz,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(stringResource(R.string.meter_detail_replace_action))
                                }
                            }
                        }
                    }
                }

                // History Header
                item(key = "history_header") {
                    Text(
                        text = stringResource(R.string.meter_detail_history_header, uiState.history.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (uiState.history.isEmpty()) {
                    item(key = "history_empty") {
                        MeterPulseCard {
                            Text(
                                text = stringResource(R.string.meter_detail_history_empty_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.meter_detail_history_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(
                        items = uiState.history,
                        key = { it.reading.id },
                    ) { item ->
                        ReadingHistoryCard(
                            item = item,
                            showRegisterBadge = meterWithRegisters.registers.size > 1,
                            onEdit = { viewModel.openEditReading(item) },
                            onDelete = { viewModel.requestDeleteReading(item) },
                            onViewPhoto = { viewingPhotoItem = item },
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }

    // Edit Reading Sheet
    uiState.editReadingSheet?.let { sheet ->
        EditReadingSheet(
            sheet = sheet,
            onDismiss = viewModel::dismissEditReading,
            onValueChange = viewModel::updateEditReadingValue,
            onDateChange = viewModel::updateEditReadingDate,
            onRolloverToggle = viewModel::updateEditReadingRollover,
            onNoteChange = viewModel::updateEditReadingNote,
            onReportedToggle = viewModel::updateEditReadingReported,
            onSave = { viewModel.saveEditedReading() },
        )
        sheet.pendingOutlier?.let { outlier ->
            OutlierPreSaveConfirmationDialog(
                outliers = listOf(outlier),
                showRegisterRole = (uiState.meterWithRegisters?.registers?.size ?: 1) > 1,
                onCorrect = viewModel::dismissEditReadingOutlierDialog,
                onSaveAnyway = viewModel::confirmEditReadingSaveDespiteOutlier,
            )
        }
    }

    // Delete Reading Confirmation Dialog
    uiState.pendingDeleteReading?.let { target ->
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteReading,
            title = { Text(stringResource(R.string.meter_detail_delete_reading_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.meter_detail_delete_reading_body,
                        GermanNumberFormat.formatDate(target.reading.readingDate),
                        GermanNumberFormat.formatReading(target.reading.value, target.register.unit),
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeleteReading) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteReading) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // Edit Meter Sheet
    uiState.editMeterSheet?.let { sheet ->
        EditMeterSheet(
            sheet = sheet,
            onDismiss = viewModel::dismissEditMeterSheet,
            onNameChange = viewModel::updateEditMeterName,
            onNumberChange = viewModel::updateEditMeterNumber,
            onLocationChange = viewModel::updateEditMeterLocation,
            onRolloverChange = viewModel::updateEditMeterRollover,
            onInstalledOnChange = viewModel::updateEditMeterInstalledOn,
            onApplyEarliestReadingDate = viewModel::applyEarliestReadingAsInstalledOn,
            onSave = viewModel::saveEditedMeter,
        )
    }

    // Meter Replacement Wizard Sheet
    if (meterWithRegisters != null) {
        uiState.replacementSheet?.let { sheet ->
            MeterReplacementWizardSheet(
                oldMeter = meterWithRegisters,
                sheet = sheet,
                onDismiss = viewModel::dismissReplacementWizard,
                onUpdate = viewModel::updateReplacementState,
                onSubmit = viewModel::submitMeterReplacement,
            )
        }
    }

    // Archive Confirm Dialog
    if (uiState.showArchiveConfirmDialog) {
        AlertDialog(
            onDismissRequest = viewModel::dismissArchiveMeter,
            title = { Text(stringResource(R.string.meter_detail_archive_title)) },
            text = { Text(stringResource(R.string.meter_detail_archive_body)) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmArchiveMeter) {
                    Text(stringResource(R.string.meter_detail_archive_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissArchiveMeter) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }

    // Proof Photo Viewer Dialog (tapping the Foto badge on a reading card)
    viewingPhotoItem?.let { item ->
        val photoPath = item.reading.photoPath
        if (!photoPath.isNullOrBlank()) {
            ProofPhotoViewerDialog(
                photoPath = photoPath,
                captionTitle = GermanNumberFormat.formatReading(item.reading.value, item.register.unit),
                captionSubtitle = GermanNumberFormat.formatDate(item.reading.readingDate),
                onDismiss = { viewingPhotoItem = null },
            )
        }
    }
}

@Composable
private fun BalconySolarDetailSummaryBlock(
    summary: BalconySolarSummary,
) {
    val pair = MeterPulseThemeTokens.semanticColors.pvFeedIn
    val perDaySuffix = stringResource(R.string.unit_per_day)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.balcony_solar_detail_section_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (summary.coveredDays <= 0L) {
            Text(
                text = stringResource(R.string.balcony_solar_detail_no_readings),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (summary.isCurrentCalendarYear) {
                                R.string.balcony_solar_detail_generation_ytd
                            } else {
                                R.string.balcony_solar_detail_generation_total
                            },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = GermanNumberFormat.formatReading(
                            value = summary.periodGenerationKwh,
                            unit = MeasurementUnit.KWH,
                            maxFractionDigits = 1,
                        ),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold).withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    val subParts = buildList {
                        summary.dailyAverageKwh?.let { avg ->
                            add(GermanNumberFormat.formatDailyAverage(avg, MeasurementUnit.KWH, perDaySuffix))
                        }
                        summary.projectedAnnualGenerationKwh?.let { proj ->
                            add(
                                stringResource(
                                    R.string.balcony_solar_meta_projected_year,
                                    GermanNumberFormat.formatReading(proj, MeasurementUnit.KWH, maxFractionDigits = 0),
                                ),
                            )
                        }
                    }
                    if (subParts.isNotEmpty()) {
                        Text(
                            text = subParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (summary.periodSavingsEur != null) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    color = pair.container,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.balcony_solar_detail_savings_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = pair.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val formattedSavings = GermanNumberFormat.formatCurrency(summary.periodSavingsEur)
                        Text(
                            text = stringResource(
                                if (summary.isEstimatedViaElectricityTariff) {
                                    R.string.balcony_solar_saved_badge_estimated
                                } else {
                                    R.string.balcony_solar_saved_badge_custom
                                },
                                formattedSavings,
                            ),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold).withTabularNumerals(),
                            color = pair.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        summary.projectedAnnualSavingsEur?.let { projSavings ->
                            val projFormatted = GermanNumberFormat.formatCurrency(projSavings)
                            Text(
                                text = stringResource(R.string.balcony_solar_meta_projected_year, projFormatted),
                                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                color = pair.accent.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        val rateNote = when (summary.rateSource) {
            SavingsRateSource.AUTO_ELECTRICITY_RATE -> summary.effectiveRateCtPerKwh?.let { rate ->
                stringResource(R.string.balcony_solar_rate_auto_short, GermanNumberFormat.formatCtPerKwh(rate))
            }
            SavingsRateSource.CUSTOM_RATE -> summary.effectiveRateCtPerKwh?.let { rate ->
                stringResource(R.string.balcony_solar_rate_custom_short, GermanNumberFormat.formatCtPerKwh(rate))
            }
            SavingsRateSource.NONE -> stringResource(R.string.balcony_solar_rate_none_short)
        }
        if (rateNote != null) {
            Text(
                text = rateNote,
                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReadingHistoryCard(
    item: ReadingHistoryItem,
    showRegisterBadge: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onViewPhoto: () -> Unit,
) {
    val pair = MeterPulseThemeTokens.semanticColors.forMedium(item.register.medium)
    val reading = item.reading

    MeterPulseCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = GermanNumberFormat.formatDate(reading.readingDate),
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (showRegisterBadge) {
                        MediumSemanticBadge(
                            medium = item.register.medium,
                            labelOverride = item.register.obisCode ?: stringResource(item.register.role.labelRes()),
                        )
                    }
                }
                Text(
                    text = GermanNumberFormat.formatReading(reading.value, item.register.unit),
                    style = MaterialTheme.typography.titleLarge.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.meter_detail_edit_reading_cd),
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.meter_detail_delete_reading_cd),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        if (item.deltaFromPrevious != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = GermanNumberFormat.formatDelta(item.deltaFromPrevious, item.register.unit),
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = pair.accent,
                )
                if (item.dailyAverage != null) {
                    Text(
                        text = GermanNumberFormat.formatDailyAverage(
                            value = item.dailyAverage,
                            unit = item.register.unit,
                            perDaySuffix = stringResource(R.string.unit_per_day),
                        ),
                        style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.daysFromPrevious != null && item.daysFromPrevious > 0L) {
                    Text(
                        text = stringResource(R.string.meter_detail_days_parenthetical, item.daysFromPrevious),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Beleg-Badges: Gemeldet, Notiz, Foto, Überlauf, ReadingKind
        val hasBadges = reading.reportedToProvider ||
            !reading.note.isNullOrBlank() ||
            !reading.photoPath.isNullOrBlank() ||
            reading.isRollover ||
            reading.kind != ReadingKind.REGULAR

        if (hasBadges) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (reading.kind) {
                    ReadingKind.INITIAL -> BelegChip(text = stringResource(R.string.meter_detail_kind_initial))
                    ReadingKind.REPLACEMENT_CLOSING -> BelegChip(text = stringResource(R.string.meter_detail_kind_closing))
                    ReadingKind.REPLACEMENT_OPENING -> BelegChip(text = stringResource(R.string.meter_detail_kind_opening))
                    ReadingKind.REGULAR -> Unit
                }
                if (reading.reportedToProvider) {
                    BelegChip(text = stringResource(R.string.meter_detail_badge_reported), icon = Icons.Rounded.Verified)
                }
                if (!reading.note.isNullOrBlank()) {
                    BelegChip(text = stringResource(R.string.meter_detail_badge_note), icon = Icons.Rounded.Description)
                }
                if (!reading.photoPath.isNullOrBlank()) {
                    val openPhotoCd = stringResource(R.string.photo_viewer_open_cd)
                    Surface(
                        onClick = onViewPhoto,
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .semantics { contentDescription = openPhotoCd },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(R.string.meter_detail_badge_photo),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
                if (reading.isRollover) {
                    BelegChip(text = stringResource(R.string.meter_detail_badge_rollover))
                }
            }
        }

        if (!reading.note.isNullOrBlank()) {
            Text(
                text = reading.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BelegChip(
    text: String,
    icon: ImageVector? = null,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditReadingSheet(
    sheet: EditReadingSheetState,
    onDismiss: () -> Unit,
    onValueChange: (String) -> Unit,
    onDateChange: (java.time.LocalDate) -> Unit,
    onRolloverToggle: (Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onReportedToggle: (Boolean) -> Unit,
    onSave: () -> Unit,
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.meter_detail_edit_reading_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            OutlinedTextField(
                value = sheet.valueText,
                onValueChange = onValueChange,
                label = { Text(stringResource(R.string.meter_detail_reading_value_label, sheet.unit.symbol)) },
                suffix = { Text(sheet.unit.symbol) },
                isError = sheet.parseError != null || sheet.plausibilityReport?.hasErrors == true,
                supportingText = sheet.parseError?.let { { Text(it) } },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleMedium.withTabularNumerals(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            PlausibilityFindingsBanner(
                findings = sheet.plausibilityReport?.findings.orEmpty(),
                unit = sheet.unit,
                onConfirmRollover = { onRolloverToggle(true) },
            )

            DateSelectorField(
                label = stringResource(R.string.quick_reading_date_label),
                date = sheet.readingDate,
                onDateSelected = onDateChange,
            )

            OutlinedTextField(
                value = sheet.note,
                onValueChange = onNoteChange,
                label = { Text(stringResource(R.string.quick_reading_note_label)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                maxLines = 3,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.quick_reading_reported_title), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = sheet.reportedToProvider, onCheckedChange = onReportedToggle)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.quick_reading_rollover_toggle), style = MaterialTheme.typography.bodyMedium)
                Switch(checked = sheet.isRollover, onCheckedChange = onRolloverToggle)
            }

            Button(
                onClick = onSave,
                enabled = sheet.canSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        if (sheet.isSaving) R.string.common_saving else R.string.meter_form_save_changes,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditMeterSheet(
    sheet: EditMeterSheetState,
    onDismiss: () -> Unit,
    onNameChange: (String) -> Unit,
    onNumberChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onRolloverChange: (String) -> Unit,
    onInstalledOnChange: (LocalDate) -> Unit,
    onApplyEarliestReadingDate: () -> Unit,
    onSave: () -> Unit,
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.meter_form_title_edit), style = MaterialTheme.typography.titleLarge)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            OutlinedTextField(
                value = sheet.name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.meter_form_name_label)) },
                isError = sheet.nameError != null,
                supportingText = sheet.nameError?.let { { Text(it) } },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sheet.meterNumber,
                onValueChange = onNumberChange,
                label = { Text(stringResource(R.string.meter_form_number_label)) },
                isError = sheet.meterNumberError != null,
                supportingText = sheet.meterNumberError?.let { { Text(it) } },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sheet.location,
                onValueChange = onLocationChange,
                label = { Text(stringResource(R.string.meter_form_location_label)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sheet.rolloverDigitsText,
                onValueChange = onRolloverChange,
                label = { Text(stringResource(R.string.meter_detail_rollover_short_label)) },
                isError = sheet.rolloverError != null,
                supportingText = sheet.rolloverError?.let { { Text(it) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            val dateErrorText = when (val err = sheet.dateValidation.error) {
                is InstallationDateError.FutureDate ->
                    stringResource(R.string.meter_installed_on_err_future)
                is InstallationDateError.AfterRemovalDate ->
                    stringResource(
                        R.string.meter_installed_on_err_after_removal,
                        GermanNumberFormat.formatDate(err.removedOn),
                    )
                null -> null
            }

            DateSelectorField(
                label = stringResource(R.string.meter_form_installed_on_label),
                date = sheet.installedOn,
                onDateSelected = onInstalledOnChange,
                maxDate = sheet.maxSelectableDate,
                initialPickerDate = sheet.initialPickerDate,
                errorText = dateErrorText,
            )

            // Non-blocking comfort hint when historical readings predate installation date
            sheet.dateValidation.earliestReadingBeforeInstalledOn?.let { earliestDate ->
                val formattedEarliest = GermanNumberFormat.formatDate(earliestDate)
                val semantic = MeterPulseThemeTokens.semanticColors
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = semantic.balanceOnTrackContainer,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.meter_installed_on_hint_earliest_reading,
                                formattedEarliest,
                            ),
                            style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FilledTonalButton(
                            onClick = onApplyEarliestReadingDate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.meter_installed_on_set_to_date,
                                    formattedEarliest,
                                ),
                            )
                        }
                    }
                }
            }

            // Non-blocking warning when installation date precedes a replaced predecessor's removal date
            sheet.dateValidation.predecessorRemovedOnConflict?.let { predRemoved ->
                val semantic = MeterPulseThemeTokens.semanticColors
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = semantic.balanceOnTrackContainer,
                ) {
                    Text(
                        text = stringResource(
                            R.string.meter_installed_on_hint_predecessor_conflict,
                            GermanNumberFormat.formatDate(predRemoved),
                        ),
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Button(
                onClick = onSave,
                enabled = !sheet.isSaving && sheet.dateValidation.isValid,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        if (sheet.isSaving) R.string.common_saving else R.string.meter_detail_save_meter,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MeterReplacementWizardSheet(
    oldMeter: MeterWithRegisters,
    sheet: MeterReplacementSheetState,
    onDismiss: () -> Unit,
    onUpdate: ((MeterReplacementSheetState) -> MeterReplacementSheetState) -> Unit,
    onSubmit: () -> Unit,
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = modalState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.meter_replace_title), style = MaterialTheme.typography.titleLarge)
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            Text(
                text = stringResource(R.string.meter_replace_step1, oldMeter.meter.meterNumber),
                style = MaterialTheme.typography.titleSmall,
            )

            DateSelectorField(
                label = stringResource(R.string.meter_replace_removed_on),
                date = sheet.removedOn,
                onDateSelected = { d -> onUpdate { it.copy(removedOn = d) } },
            )

            oldMeter.registers.sortedBy { it.sortOrder }.forEach { reg ->
                val regRoleLabel = stringResource(reg.role.labelRes())
                OutlinedTextField(
                    value = sheet.oldClosingTexts[reg.id].orEmpty(),
                    onValueChange = { v ->
                        onUpdate { state ->
                            val updated = state.oldClosingTexts.toMutableMap().apply { put(reg.id, v) }
                            state.copy(oldClosingTexts = updated)
                        }
                    },
                    label = {
                        Text(stringResource(R.string.meter_replace_closing_label, regRoleLabel, reg.unit.symbol))
                    },
                    suffix = { Text(reg.unit.symbol) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = stringResource(R.string.meter_replace_step2),
                style = MaterialTheme.typography.titleSmall,
            )

            val compatibleTypes = if (oldMeter.meter.meterType.isBalconySolar) {
                listOf(MeterType.BALCONY_SOLAR)
            } else {
                MeterType.entries.filter {
                    !it.isBalconySolar && (
                        it.primaryMedium == oldMeter.meter.meterType.primaryMedium ||
                            (oldMeter.meter.meterType.primaryMedium.name.startsWith("ELECTRICITY") && it == MeterType.PV_FEED_IN_ONLY)
                        )
                }
            }
            if (compatibleTypes.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    compatibleTypes.forEach { type ->
                        val selected = type == sheet.newMeterType
                        FilterChip(
                            selected = selected,
                            onClick = { onUpdate { it.copy(newMeterType = type) } },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(stringResource(type.labelRes())) },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = sheet.newMeterName,
                onValueChange = { v -> onUpdate { it.copy(newMeterName = v) } },
                label = { Text(stringResource(R.string.meter_replace_new_name)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = sheet.newMeterNumber,
                onValueChange = { v -> onUpdate { it.copy(newMeterNumber = v) } },
                label = { Text(stringResource(R.string.meter_replace_new_number)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            DateSelectorField(
                label = stringResource(R.string.meter_replace_installed_on),
                date = sheet.installedOn,
                onDateSelected = { d -> onUpdate { it.copy(installedOn = d) } },
            )

            sheet.newMeterType.defaultRegisterRoles.forEach { role ->
                val roleLabel = stringResource(role.labelRes())
                OutlinedTextField(
                    value = sheet.newOpeningTexts[role].orEmpty(),
                    onValueChange = { v ->
                        onUpdate { state ->
                            val updated = state.newOpeningTexts.toMutableMap().apply { put(role, v) }
                            state.copy(newOpeningTexts = updated)
                        }
                    },
                    label = {
                        Text(stringResource(R.string.meter_replace_opening_label, roleLabel, role.unit.symbol))
                    },
                    suffix = { Text(role.unit.symbol) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = sheet.note,
                onValueChange = { v -> onUpdate { it.copy(note = v) } },
                label = { Text(stringResource(R.string.meter_replace_note_label)) },
                placeholder = { Text(stringResource(R.string.meter_replace_note_placeholder)) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.meter_replace_reported_toggle), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = sheet.reportedToProvider,
                    onCheckedChange = { checked -> onUpdate { it.copy(reportedToProvider = checked) } },
                )
            }

            if (sheet.errorMessage != null) {
                Text(
                    text = sheet.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = onSubmit,
                enabled = !sheet.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    stringResource(
                        if (sheet.isSaving) R.string.meter_replace_saving else R.string.meter_replace_submit,
                    ),
                )
            }
        }
    }
}
