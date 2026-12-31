package com.meterpulse.app.ui.dashboard

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.rememberTorchController
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.OutlierPreSaveConfirmationDialog
import com.meterpulse.app.ui.components.PlausibilityFindingsBanner
import com.meterpulse.app.ui.ocr.ProofPhotoViewerDialog
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickReadingBottomSheet(
    sheetState: QuickReadingSheetState,
    activeMeters: List<MeterWithRegisters>,
    onDismiss: () -> Unit,
    onSelectMeter: (Long) -> Unit,
    onDateChange: (LocalDate) -> Unit,
    onValueChange: (registerId: Long, value: String) -> Unit,
    onRolloverToggle: (registerId: Long, isRollover: Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onReportedToggle: (Boolean) -> Unit,
    onOpenOcrScanner: (meterId: Long, initialRegisterId: Long?) -> Unit,
    onRemovePhoto: () -> Unit,
    onSave: () -> Unit,
    onDismissOutlierDialog: () -> Unit = {},
    onConfirmSaveDespiteOutlier: () -> Unit = {},
) {
    val modalState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val selectedMeter = activeMeters.firstOrNull { it.meter.id == sheetState.selectedMeterId }
    var previewPhotoPath by remember { mutableStateOf<String?>(null) }
    val torch = rememberTorchController()

    fun dismissWithTorchOff() {
        torch.turnOff()
        onDismiss()
    }

    ModalBottomSheet(
        onDismissRequest = ::dismissWithTorchOff,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.quick_reading_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (selectedMeter != null) {
                        val nrText = stringResource(R.string.common_nr_prefix, selectedMeter.meter.meterNumber)
                        Text(
                            text = "${selectedMeter.meter.name} · $nrText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (torch.isAvailable) {
                        IconButton(
                            onClick = torch.toggle,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (torch.isTorchOn) {
                                    Icons.Rounded.FlashlightOn
                                } else {
                                    Icons.Rounded.FlashlightOff
                                },
                                contentDescription = stringResource(
                                    if (torch.isTorchOn) R.string.torch_turn_off_cd else R.string.torch_turn_on_cd,
                                ),
                                tint = if (torch.isTorchOn) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    IconButton(
                        onClick = ::dismissWithTorchOff,
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.quick_reading_close_cd),
                        )
                    }
                }
            }

            // Meter Selector Chips (when > 1 active meter)
            if (activeMeters.size > 1) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    activeMeters.forEach { mwr ->
                        val isSelected = mwr.meter.id == sheetState.selectedMeterId
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectMeter(mwr.meter.id) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = {
                                Text(
                                    text = mwr.meter.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = if (isSelected) {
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
            } else if (selectedMeter != null) {
                MediumSemanticBadge(
                    medium = selectedMeter.meter.meterType.primaryMedium,
                    labelOverride = stringResource(selectedMeter.meter.meterType.labelRes()),
                )
            }

            // On-Device Camera OCR Scanner Launcher
            val firstEmptyRegId = sheetState.registerInputs
                .firstOrNull { it.valueText.isBlank() }
                ?.registerId
                ?: sheetState.registerInputs.firstOrNull()?.registerId
            val ocrButtonCd = stringResource(R.string.ocr_scan_button_cd)
            FilledTonalButton(
                onClick = {
                    // Always release the flash before starting CameraX OCR
                    torch.turnOff()
                    onOpenOcrScanner(sheetState.selectedMeterId, firstEmptyRegId)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp)
                    .semantics { contentDescription = ocrButtonCd },
                shape = RoundedCornerShape(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.ocr_scan_button),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = stringResource(R.string.ocr_scan_badge_on_device),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Attached Proof Photo Preview Card (when captured by OCR scanner)
            val attachedPhoto = sheetState.pendingPhotoPath
            if (attachedPhoto != null) {
                AttachedProofPhotoCard(
                    photoPath = attachedPhoto,
                    onPreviewClick = { previewPhotoPath = attachedPhoto },
                    onRemoveClick = onRemovePhoto,
                )
            }

            // Multi-register hint when meter has >1 register
            if (sheetState.registerInputs.size > 1) {
                Text(
                    text = stringResource(R.string.quick_reading_multi_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Register Numeric Fields + Live Plausibility
            sheetState.registerInputs.forEachIndexed { index, regInput ->
                val isLastField = index == sheetState.registerInputs.lastIndex
                RegisterInputBlock(
                    input = regInput,
                    showRegisterHeader = sheetState.registerInputs.size > 1,
                    imeAction = if (isLastField) ImeAction.Done else ImeAction.Next,
                    onValueChange = { onValueChange(regInput.registerId, it) },
                    onRolloverToggle = { onRolloverToggle(regInput.registerId, it) },
                )
            }

            // Reading Date
            DateSelectorField(
                label = stringResource(R.string.quick_reading_date_label),
                date = sheetState.readingDate,
                onDateSelected = onDateChange,
            )

            // Optional Note
            OutlinedTextField(
                value = sheetState.note,
                onValueChange = onNoteChange,
                label = { Text(stringResource(R.string.quick_reading_note_label)) },
                placeholder = { Text(stringResource(R.string.quick_reading_note_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                minLines = 1,
                maxLines = 3,
            )

            // Reported to provider switch
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.quick_reading_reported_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.quick_reading_reported_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = sheetState.reportedToProvider,
                        onCheckedChange = onReportedToggle,
                        colors = MeterPulseSwitchDefaults.colors(),
                    )
                }
            }

            if (sheetState.formError != null) {
                Text(
                    text = sheetState.formError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Primary Save Action (always reachable above IME via scroll + imePadding)
            Button(
                onClick = onSave,
                enabled = sheetState.canSave,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = stringResource(
                        if (sheetState.isSaving) R.string.common_saving else R.string.quick_reading_save_action,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }

    previewPhotoPath?.let { path ->
        ProofPhotoViewerDialog(
            photoPath = path,
            captionTitle = selectedMeter?.meter?.name ?: stringResource(R.string.photo_viewer_title),
            captionSubtitle = GermanNumberFormat.formatDate(sheetState.readingDate),
            onDismiss = { previewPhotoPath = null },
        )
    }

    if (sheetState.pendingOutliers.isNotEmpty()) {
        OutlierPreSaveConfirmationDialog(
            outliers = sheetState.pendingOutliers,
            showRegisterRole = sheetState.registerInputs.size > 1,
            onCorrect = onDismissOutlierDialog,
            onSaveAnyway = onConfirmSaveDespiteOutlier,
        )
    }
}

@Composable
private fun AttachedProofPhotoCard(
    photoPath: String,
    onPreviewClick: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    val context = LocalContext.current
    val storage = remember(context) { ReadingPhotoStorage(context.applicationContext) }
    var thumb by remember(photoPath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photoPath) {
        thumb = storage.loadPhotoBitmap(photoPath, maxEdgePx = 240)
    }

    val openCd = stringResource(R.string.photo_viewer_open_cd)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClickLabel = openCd, onClick = onPreviewClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = stringResource(R.string.photo_viewer_open_cd),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(44.dp),
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoCamera,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.photo_attached_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.photo_attached_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(
                onClick = onRemoveClick,
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.photo_remove_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RegisterInputBlock(
    input: RegisterReadingInputState,
    showRegisterHeader: Boolean,
    imeAction: ImeAction,
    onValueChange: (String) -> Unit,
    onRolloverToggle: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val roleLabel = stringResource(input.role.labelRes())
        if (showRegisterHeader) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MediumSemanticBadge(
                    medium = input.role.medium,
                    labelOverride = buildString {
                        append(roleLabel)
                        if (input.obisCode != null) {
                            append(" · ")
                            append(input.obisCode)
                        }
                    },
                )
            }
        }

        if (input.isOcrPrefilled) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(R.string.ocr_detected_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        val lastHint = if (input.latestValue != null && input.latestDate != null) {
            stringResource(
                R.string.quick_reading_last_hint,
                GermanNumberFormat.formatReading(input.latestValue, input.unit),
                GermanNumberFormat.formatShortDate(input.latestDate),
            )
        } else {
            stringResource(R.string.quick_reading_first_hint)
        }

        val labelText = if (showRegisterHeader) {
            "$roleLabel (${input.unit.symbol})"
        } else {
            stringResource(R.string.quick_reading_new_value_label, input.unit.symbol)
        }

        OutlinedTextField(
            value = input.valueText,
            onValueChange = onValueChange,
            label = { Text(labelText) },
            placeholder = {
                Text(
                    text = input.latestValue?.let { GermanNumberFormat.formatInputDecimal(it) } ?: "0,0",
                    style = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                )
            },
            suffix = {
                Text(
                    text = input.unit.symbol,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            supportingText = {
                val report = input.plausibilityReport
                val text = when {
                    input.parseError != null -> input.parseError
                    report?.estimatedDelta != null && report.estimatedDailyRate != null ->
                        stringResource(
                            R.string.quick_reading_delta_with_avg,
                            lastHint,
                            GermanNumberFormat.formatDelta(report.estimatedDelta, input.unit),
                            GermanNumberFormat.formatDailyAverage(
                                value = report.estimatedDailyRate,
                                unit = input.unit,
                                perDaySuffix = stringResource(R.string.unit_per_day),
                            ),
                        )
                    report?.estimatedDelta != null ->
                        stringResource(
                            R.string.quick_reading_delta_only,
                            lastHint,
                            GermanNumberFormat.formatDelta(report.estimatedDelta, input.unit),
                        )
                    else -> lastHint
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                )
            },
            isError = input.parseError != null || input.plausibilityReport?.hasErrors == true,
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.withTabularNumerals(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Decimal,
                imeAction = imeAction,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        // Plausibility findings & 1-tap rollover confirmation
        val findings = input.plausibilityReport?.findings.orEmpty()
        if (findings.isNotEmpty()) {
            PlausibilityFindingsBanner(
                findings = findings,
                unit = input.unit,
                onConfirmRollover = { onRolloverToggle(true) },
            )
        }

        // Manual rollover toggle when rollover is already marked or rolloverDigits configured & value < previous
        val showManualRolloverToggle = input.isRollover ||
            (input.rolloverDigits != null && input.parsedValue != null && input.latestValue != null && input.parsedValue!! < input.latestValue)
        if (showManualRolloverToggle) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.quick_reading_rollover_toggle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Switch(
                    checked = input.isRollover,
                    onCheckedChange = onRolloverToggle,
                    colors = MeterPulseSwitchDefaults.colors(),
                )
            }
        }

        if (showRegisterHeader) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}
