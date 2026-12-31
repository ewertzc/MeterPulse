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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.report.HandoverReason
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HandoverProtocolExportSheet(
    state: HandoverProtocolSheetState,
    onSelectReason: (HandoverReason) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onAddressChange: (String) -> Unit,
    onFromNameChange: (String) -> Unit,
    onToNameChange: (String) -> Unit,
    onNotesChange: (String) -> Unit,
    onToggleShowArchived: (Boolean) -> Unit,
    onToggleMeter: (Long) -> Unit,
    onToggleIncludePhotos: (Boolean) -> Unit,
    onSaveViaSaf: () -> Unit,
    onSharePdf: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val focusManager = LocalFocusManager.current
    val addressFocus = remember { FocusRequester() }
    val fromFocus = remember { FocusRequester() }
    val toFocus = remember { FocusRequester() }
    val notesFocus = remember { FocusRequester() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Assignment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.handover_sheet_title),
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
                text = stringResource(R.string.handover_sheet_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (state.isExporting) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            // 1. Occasion chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.handover_sheet_reason_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HandoverReason.entries.forEach { reason ->
                        val selected = state.reason == reason
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectReason(reason) },
                            enabled = !state.isExporting,
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = {
                                Text(
                                    text = stringResource(reason.labelRes()),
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

            // 2. Handover date picker
            DateSelectorField(
                label = stringResource(R.string.handover_sheet_date_label),
                date = state.handoverDate,
                onDateSelected = onSelectDate,
            )

            // 3. Meters multi-select (+ optional archived meters toggle)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.handover_sheet_meters_label,
                        state.selectedMeterIds.size,
                    ),
                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (state.hasArchivedMeters) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .toggleable(
                                    value = state.showArchivedMeters,
                                    enabled = !state.isExporting,
                                    role = Role.Switch,
                                    onValueChange = onToggleShowArchived,
                                )
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.handover_sheet_show_archived),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = state.showArchivedMeters,
                                onCheckedChange = null,
                                enabled = !state.isExporting,
                                colors = MeterPulseSwitchDefaults.colors(),
                            )
                        }
                    }
                }

                if (state.visibleMeters.isNotEmpty()) {
                    val archivedTag = stringResource(R.string.handover_sheet_archived_badge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.visibleMeters.forEach { meter ->
                            val selected = meter.meterId in state.selectedMeterIds
                            val chipLabel = if (meter.isActive) {
                                meter.meterName
                            } else {
                                "${meter.meterName} ($archivedTag)"
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { onToggleMeter(meter.meterId) },
                                enabled = !state.isExporting,
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                label = {
                                    Text(
                                        text = chipLabel,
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

                if (state.selectedMeterIds.isEmpty()) {
                    Text(
                        text = stringResource(R.string.handover_sheet_select_meter_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // 4. Conditional proof-photo thumbnails toggle (only visible when at least one selected meter has a photo)
            if (state.hasAvailableProofPhotos) {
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
                                value = state.includePhotos,
                                enabled = !state.isExporting,
                                role = Role.Switch,
                                onValueChange = onToggleIncludePhotos,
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
                                text = stringResource(R.string.handover_sheet_include_photos_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.handover_sheet_include_photos_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.includePhotos,
                            onCheckedChange = null,
                            enabled = !state.isExporting,
                            colors = MeterPulseSwitchDefaults.colors(),
                        )
                    }
                }
            }

            // 5. Optional ephemeral property, parties & notes (blank fields become writing lines in PDF)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.handover_sheet_details_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                HandoverOptionalTextField(
                    value = state.propertyAddress,
                    onValueChange = onAddressChange,
                    label = stringResource(R.string.handover_sheet_address_label),
                    placeholder = stringResource(R.string.handover_sheet_address_placeholder),
                    enabled = !state.isExporting,
                    singleLine = true,
                    imeAction = ImeAction.Next,
                    onImeAction = { fromFocus.requestFocus() },
                    modifier = Modifier.focusRequester(addressFocus),
                )

                HandoverOptionalTextField(
                    value = state.handoverFromName,
                    onValueChange = onFromNameChange,
                    label = stringResource(R.string.handover_sheet_from_label),
                    placeholder = stringResource(R.string.handover_sheet_from_placeholder),
                    enabled = !state.isExporting,
                    singleLine = true,
                    imeAction = ImeAction.Next,
                    onImeAction = { toFocus.requestFocus() },
                    modifier = Modifier.focusRequester(fromFocus),
                )

                HandoverOptionalTextField(
                    value = state.handoverToName,
                    onValueChange = onToNameChange,
                    label = stringResource(R.string.handover_sheet_to_label),
                    placeholder = stringResource(R.string.handover_sheet_to_placeholder),
                    enabled = !state.isExporting,
                    singleLine = true,
                    imeAction = ImeAction.Next,
                    onImeAction = { notesFocus.requestFocus() },
                    modifier = Modifier.focusRequester(toFocus),
                )

                HandoverOptionalTextField(
                    value = state.notes,
                    onValueChange = onNotesChange,
                    label = stringResource(R.string.handover_sheet_notes_label),
                    placeholder = stringResource(R.string.handover_sheet_notes_placeholder),
                    enabled = !state.isExporting,
                    singleLine = false,
                    maxLines = 3,
                    imeAction = ImeAction.Done,
                    onImeAction = { focusManager.clearFocus() },
                    modifier = Modifier.focusRequester(notesFocus),
                )
            }

            Text(
                text = stringResource(R.string.pdf_sheet_filename_preview, state.suggestedFileName),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // 6. Export Actions: Save (SAF) + Share (FileProvider)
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
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.pdf_sheet_save_action),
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
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = stringResource(R.string.pdf_sheet_share_action),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}

@Composable
private fun HandoverOptionalTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    enabled: Boolean,
    singleLine: Boolean,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
    modifier: Modifier = Modifier,
    maxLines: Int = if (singleLine) 1 else 3,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = singleLine,
        maxLines = maxLines,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        trailingIcon = if (value.isNotEmpty() && enabled) {
            {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .focusProperties { canFocus = false },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.handover_sheet_clear_field_cd),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(
            onNext = { onImeAction() },
            onDone = { onImeAction() },
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth(),
    )
}
