package com.meterpulse.app.ui.dashboard

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.usecase.MeterRoundEntryStatus
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.rememberTorchController
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.components.OutlierPreSaveConfirmationDialog
import com.meterpulse.app.ui.components.PlausibilityFindingsBanner
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeterRoundScreen(
    roundState: MeterRoundState?,
    activeMeters: List<MeterWithRegisters>,
    onDateChange: (LocalDate) -> Unit,
    onValueChange: (registerId: Long, value: String) -> Unit,
    onRolloverToggle: (registerId: Long, isRollover: Boolean) -> Unit,
    onNoteChange: (String) -> Unit,
    onRemovePhoto: () -> Unit,
    onOpenOcrScanner: (meterId: Long, initialRegisterId: Long?) -> Unit,
    onSaveAndNext: () -> Unit,
    onSkipCurrent: () -> Unit,
    onDismissOutlierDialog: () -> Unit,
    onConfirmSaveDespiteOutlier: () -> Unit,
    onFinishAndClose: () -> Unit,
) {
    val torch = rememberTorchController()
    val semantic = MeterPulseThemeTokens.semanticColors

    fun handleClose() {
        torch.turnOff()
        onFinishAndClose()
    }

    BackHandler {
        handleClose()
    }

    val session = roundState?.session
    val draft = roundState?.currentDraft
    val currentMeter = roundState?.currentMeterId?.let { id ->
        activeMeters.firstOrNull { it.meter.id == id }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.meter_round_title),
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (session != null && !session.isCompleted) {
                                Text(
                                    text = stringResource(
                                        R.string.meter_round_step_progress,
                                        session.currentStepNumber,
                                        session.totalCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = ::handleClose,
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.meter_round_back_cd),
                            )
                        }
                    },
                    actions = {
                        if (torch.isAvailable && roundState != null && !roundState.isCompleted) {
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
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
                if (session != null && session.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { session.progressFraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
    ) { innerPadding ->
        if (roundState == null || session == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                MeterPulseCard {
                    Text(
                        text = stringResource(R.string.meter_round_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = ::handleClose,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.meter_round_done_action))
                    }
                }
            }
            return@Scaffold
        }

        if (roundState.isCompleted) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                MeterPulseCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = semantic.balanceCredit,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.meter_round_done_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val summaryText = if (session.skippedCount == 0) {
                                stringResource(R.string.meter_round_done_summary_all_saved, session.savedCount)
                            } else {
                                stringResource(
                                    R.string.meter_round_done_summary,
                                    session.savedCount,
                                    session.skippedCount,
                                )
                            }
                            Text(
                                text = summaryText,
                                style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    session.entries.forEach { entry ->
                        val isSaved = entry.status == MeterRoundEntryStatus.SAVED
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.meterName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!entry.location.isNullOrBlank()) {
                                    Text(
                                        text = entry.location,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSaved) {
                                    semantic.balanceCreditContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                            ) {
                                Text(
                                    text = stringResource(
                                        if (isSaved) R.string.meter_round_status_saved else R.string.meter_round_status_skipped,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSaved) {
                                        semantic.balanceCredit
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    Button(
                        onClick = ::handleClose,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(stringResource(R.string.meter_round_done_action))
                    }
                }
            }
            return@Scaffold
        }

        if (draft == null || currentMeter == null) {
            return@Scaffold
        }

        val meter = currentMeter.meter
        val firstEmptyRegId = draft.registerInputs
            .firstOrNull { it.valueText.isBlank() }
            ?.registerId
            ?: draft.registerInputs.firstOrNull()?.registerId

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Current meter header + OCR shortcut
            MeterPulseCard {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MediumSemanticBadge(
                        medium = meter.meterType.primaryMedium,
                        labelOverride = stringResource(meter.meterType.labelRes()),
                    )
                    if (roundState.isCurrentAlreadyReadToday) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = semantic.balanceCreditContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = semantic.balanceCredit,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = stringResource(R.string.meter_round_already_read_today),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = semantic.balanceCredit,
                                )
                            }
                        }
                    }
                }

                Text(
                    text = meter.name,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                val metaParts = buildList {
                    add(stringResource(R.string.common_nr_prefix, meter.meterNumber))
                    meter.location?.takeIf { it.isNotBlank() }?.let(::add)
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Always turn off torch before launching CameraX OCR scanner
                FilledTonalButton(
                    onClick = {
                        torch.turnOff()
                        onOpenOcrScanner(meter.id, firstEmptyRegId)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.ocr_scan_button),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }

                if (draft.pendingPhotoPath != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.photo_attached_title),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            IconButton(
                                onClick = onRemovePhoto,
                                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.photo_remove_cd),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Register value inputs
            MeterPulseCard {
                draft.registerInputs.forEach { input ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (input.latestValue != null && input.latestDate != null) {
                            Text(
                                text = stringResource(
                                    R.string.quick_reading_last_hint,
                                    GermanNumberFormat.formatReading(input.latestValue, input.unit),
                                    GermanNumberFormat.formatDate(input.latestDate),
                                ),
                                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.quick_reading_first_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        val fieldLabel = if (draft.registerInputs.size > 1) {
                            "${stringResource(input.role.labelRes())} (${input.unit.symbol})"
                        } else {
                            stringResource(R.string.meter_detail_reading_value_label, input.unit.symbol)
                        }

                        OutlinedTextField(
                            value = input.valueText,
                            onValueChange = { onValueChange(input.registerId, it) },
                            label = { Text(fieldLabel) },
                            suffix = { Text(input.unit.symbol) },
                            trailingIcon = if (input.isOcrPrefilled) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = stringResource(R.string.ocr_detected_badge),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            isError = input.parseError != null || input.plausibilityReport?.hasErrors == true,
                            supportingText = input.parseError?.let { { Text(it) } },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ).withTabularNumerals(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Done,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )

                        PlausibilityFindingsBanner(
                            findings = input.plausibilityReport?.findings.orEmpty(),
                            unit = input.unit,
                            onConfirmRollover = { onRolloverToggle(input.registerId, true) },
                        )
                    }
                }

                DateSelectorField(
                    label = stringResource(R.string.quick_reading_date_label),
                    date = draft.readingDate,
                    onDateSelected = onDateChange,
                )

                OutlinedTextField(
                    value = draft.note,
                    onValueChange = onNoteChange,
                    label = { Text(stringResource(R.string.quick_reading_note_label)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (draft.formError != null) {
                    Text(
                        text = draft.formError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // Primary / Secondary step buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onSkipCurrent,
                    enabled = !draft.isSaving,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.meter_round_skip),
                        modifier = Modifier.padding(start = 6.dp),
                        maxLines = 1,
                    )
                }

                Button(
                    onClick = onSaveAndNext,
                    enabled = draft.canSave,
                    modifier = Modifier
                        .weight(1.4f)
                        .defaultMinSize(minHeight = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(
                        text = stringResource(
                            when {
                                draft.isSaving -> R.string.common_saving
                                roundState.isLastStep -> R.string.meter_round_save_finish
                                else -> R.string.meter_round_save_next
                            },
                        ),
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        if (draft.pendingOutliers.isNotEmpty()) {
            OutlierPreSaveConfirmationDialog(
                outliers = draft.pendingOutliers,
                showRegisterRole = draft.registerInputs.size > 1,
                onCorrect = onDismissOutlierDialog,
                onSaveAnyway = onConfirmSaveDespiteOutlier,
            )
        }
    }
}
