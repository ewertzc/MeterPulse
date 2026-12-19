package com.meterpulse.app.ui.dashboard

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.meterpulse.app.R
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.components.DateSelectorField
import com.meterpulse.app.ui.components.MediumSemanticBadge
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MeterFormSheet(
    formState: MeterFormSheetState,
    onDismiss: () -> Unit,
    onNameChange: (String) -> Unit,
    onTypeChange: (MeterType) -> Unit,
    onNumberChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onRolloverDigitsChange: (String) -> Unit,
    onInstalledOnChange: (LocalDate) -> Unit,
    onInitialReadingChange: (RegisterRole, String) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        if (formState.isEditMode) R.string.meter_form_title_edit else R.string.meter_form_title_create,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.common_close),
                    )
                }
            }

            // Meter Type Selection (all 9 MeterTypes)
            if (!formState.isEditMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.meter_form_type_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MeterType.entries.forEach { type ->
                            val selected = type == formState.meterType
                            FilterChip(
                                selected = selected,
                                onClick = { onTypeChange(type) },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                label = { Text(stringResource(type.labelRes())) },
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
                    val registerSummary = formState.meterType.defaultRegisterRoles
                        .map { stringResource(it.labelRes()) }
                        .joinToString(" + ")
                    MediumSemanticBadge(
                        medium = formState.meterType.primaryMedium,
                        labelOverride = stringResource(R.string.meter_form_registers_prefix, registerSummary),
                    )
                    if (formState.meterType.isBalconySolar) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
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
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.meter_form_balcony_solar_help),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = formState.name,
                onValueChange = onNameChange,
                label = { Text(stringResource(R.string.meter_form_name_label)) },
                placeholder = { Text(stringResource(R.string.meter_form_name_placeholder)) },
                isError = formState.nameError != null,
                supportingText = formState.nameError?.let { { Text(it) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = formState.meterNumber,
                onValueChange = onNumberChange,
                label = { Text(stringResource(R.string.meter_form_number_label)) },
                placeholder = {
                    Text(
                        stringResource(
                            if (formState.meterType.isBalconySolar) {
                                R.string.meter_form_balcony_solar_number_placeholder
                            } else {
                                R.string.meter_form_number_placeholder
                            },
                        ),
                    )
                },
                isError = formState.meterNumberError != null,
                supportingText = formState.meterNumberError?.let { { Text(it) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = formState.location,
                onValueChange = onLocationChange,
                label = { Text(stringResource(R.string.meter_form_location_label)) },
                placeholder = { Text(stringResource(R.string.meter_form_location_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = formState.rolloverDigitsText,
                onValueChange = onRolloverDigitsChange,
                label = { Text(stringResource(R.string.meter_form_rollover_label)) },
                placeholder = { Text(stringResource(R.string.meter_form_rollover_placeholder)) },
                isError = formState.rolloverError != null,
                supportingText = {
                    Text(
                        formState.rolloverError
                            ?: stringResource(R.string.meter_form_rollover_help),
                    )
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            DateSelectorField(
                label = stringResource(R.string.meter_form_installed_on_label),
                date = formState.installedOn,
                onDateSelected = onInstalledOnChange,
                maxDate = LocalDate.now(),
                errorText = formState.installedOnError,
            )

            // Optional initial readings per register (Create mode)
            if (!formState.isEditMode) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.meter_form_initial_reading_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    formState.meterType.defaultRegisterRoles.forEach { role ->
                        val text = formState.initialReadingTexts[role].orEmpty()
                        val err = formState.initialReadingErrors[role]
                        val roleLabel = stringResource(role.labelRes())
                        val label = buildString {
                            append(roleLabel)
                            if (role.defaultObisCode != null) {
                                append(" (${role.defaultObisCode})")
                            }
                            append(" (${role.unit.symbol})")
                        }
                        OutlinedTextField(
                            value = text,
                            onValueChange = { onInitialReadingChange(role, it) },
                            label = { Text(label) },
                            placeholder = { Text(stringResource(R.string.meter_form_initial_reading_placeholder)) },
                            suffix = { Text(role.unit.symbol) },
                            isError = err != null,
                            supportingText = err?.let { { Text(it) } },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge.withTabularNumerals(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next,
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            Button(
                onClick = onSave,
                enabled = !formState.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 52.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = stringResource(
                        when {
                            formState.isSaving -> R.string.common_saving
                            formState.isEditMode -> R.string.meter_form_save_changes
                            else -> R.string.action_create_meter
                        },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
