package com.meterpulse.app.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.toLocalizedMessage
import com.meterpulse.app.ui.components.MeterPulseCard
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    themePreferences: ThemePreferences,
    privacyBadge: String,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onOpenCsvImport: () -> Unit,
    onOpenHomeAssistant: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = viewModel::onCsvExportDestinationSelected,
    )
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = viewModel::onBackupExportDestinationSelected,
    )
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = viewModel::onBackupRestoreSourceSelected,
    )

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.LaunchCsvExportDocument ->
                    csvExportLauncher.launch(event.suggestedFileName)

                is SettingsEvent.LaunchBackupExportDocument ->
                    backupExportLauncher.launch(event.suggestedFileName)

                is SettingsEvent.CsvExportSucceeded -> {
                    val msg = if (event.rowCount == 0) {
                        resources.getString(R.string.csv_export_empty)
                    } else {
                        resources.getString(R.string.csv_export_success, event.rowCount)
                    }
                    onShowSnackbar(msg)
                }

                is SettingsEvent.CsvExportFailed -> {
                    onShowSnackbar(
                        resources.getString(R.string.csv_export_error, event.reason ?: "I/O"),
                    )
                }

                is SettingsEvent.BackupExportSucceeded -> {
                    onShowSnackbar(
                        resources.getString(
                            R.string.backup_export_success,
                            event.summary.meterCount,
                            event.summary.readingCount,
                            event.summary.contractCount,
                        ),
                    )
                }

                is SettingsEvent.BackupExportFailed -> {
                    onShowSnackbar(
                        resources.getString(R.string.backup_export_error, event.reason ?: "I/O"),
                    )
                }

                is SettingsEvent.BackupRestoreSucceeded -> {
                    val msg = if (event.clearedPhotoReferenceCount > 0) {
                        resources.getString(
                            R.string.backup_restore_success_cleared_photos,
                            event.summary.meterCount,
                            event.summary.readingCount,
                            event.clearedPhotoReferenceCount,
                        )
                    } else {
                        resources.getString(
                            R.string.backup_restore_success,
                            event.summary.meterCount,
                            event.summary.readingCount,
                            event.summary.contractCount,
                        )
                    }
                    onShowSnackbar(msg)
                }

                is SettingsEvent.BackupRestoreFailed -> {
                    onShowSnackbar(
                        resources.getString(R.string.backup_restore_error_generic, event.reason ?: "I/O"),
                    )
                }

                SettingsEvent.BackupInspectTooLarge ->
                    onShowSnackbar(resources.getString(R.string.backup_restore_error_too_large))

                SettingsEvent.BackupInspectEmpty ->
                    onShowSnackbar(resources.getString(R.string.backup_restore_error_empty))

                is SettingsEvent.BackupInspectUnsupportedVersion ->
                    onShowSnackbar(
                        resources.getString(R.string.backup_restore_error_version, event.foundVersion),
                    )

                is SettingsEvent.BackupInspectMalformed ->
                    onShowSnackbar(
                        resources.getString(R.string.backup_restore_error_malformed, event.reason),
                    )

                is SettingsEvent.BackupInspectIntegrityFailed ->
                    onShowSnackbar(
                        resources.getString(
                            R.string.backup_restore_error_integrity,
                            event.issueCount,
                            event.firstDetail,
                        ),
                    )

                is SettingsEvent.HaSyncSucceeded ->
                    onShowSnackbar(
                        resources.getString(
                            R.string.ha_toast_sync_completed,
                            event.importedCount,
                            event.skippedCount,
                        ),
                    )

                is SettingsEvent.HaSyncFailed ->
                    onShowSnackbar(event.errorCode.toLocalizedMessage(resources, event.detail))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // Appearance card
        MeterPulseCard {
            Text(
                text = stringResource(R.string.settings_appearance_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.settings_appearance_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeMode.entries.forEach { mode ->
                    val selected = mode == themePreferences.themeMode
                    FilterChip(
                        selected = selected,
                        onClick = { onThemeModeSelected(mode) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        label = { Text(stringResource(mode.labelRes())) },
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

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_dynamic_color_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.settings_dynamic_color_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = themePreferences.dynamicColor,
                        onCheckedChange = onDynamicColorToggled,
                    )
                }
            }
        }

        // Step 05: Data Portability & Local Backup Card
        MeterPulseCard {
            Text(
                text = stringResource(R.string.portability_section_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.portability_section_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            PortabilityActionRow(
                icon = Icons.Rounded.UploadFile,
                title = stringResource(R.string.portability_csv_import_title),
                subtitle = stringResource(R.string.portability_csv_import_subtitle),
                enabled = !uiState.isBusy,
                onClick = onOpenCsvImport,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.Rounded.Download,
                title = stringResource(R.string.portability_csv_export_title),
                subtitle = stringResource(R.string.portability_csv_export_subtitle),
                enabled = !uiState.isBusy,
                onClick = viewModel::openCsvExportDialog,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.Rounded.Archive,
                title = stringResource(R.string.portability_backup_create_title),
                subtitle = stringResource(R.string.portability_backup_create_subtitle),
                enabled = !uiState.isBusy,
                onClick = viewModel::requestBackupExport,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.Rounded.Restore,
                title = stringResource(R.string.portability_backup_restore_title),
                subtitle = stringResource(R.string.portability_backup_restore_subtitle),
                enabled = !uiState.isBusy,
                onClick = {
                    backupRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
            )
        }

        // Step 06: Opt-In Local Home Assistant Sync Card
        MeterPulseCard {
            val haConfig = uiState.haConfig
            val mappedCount = haConfig.sensorMappings.count { (_, entityId) -> entityId.isNotBlank() }
            val statusSubtitle = when {
                !haConfig.enabled -> stringResource(R.string.ha_settings_status_disabled)
                !uiState.haHasToken || haConfig.baseUrl.isBlank() ->
                    stringResource(R.string.ha_settings_status_setup_incomplete)
                else -> stringResource(R.string.ha_settings_status_enabled, mappedCount)
            }

            Text(
                text = stringResource(R.string.portability_smarthome_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.portability_smarthome_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            PortabilityActionRow(
                icon = Icons.Rounded.Home,
                title = stringResource(R.string.ha_screen_title),
                subtitle = statusSubtitle,
                enabled = !uiState.isBusy,
                onClick = onOpenHomeAssistant,
            )

            haConfig.lastSyncEpochMillis?.let { lastEpoch ->
                val formattedTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(lastEpoch))
                val lastDetail = if (haConfig.lastSyncStatus == HomeAssistantSyncStatus.ERROR &&
                    haConfig.lastSyncErrorCode != HaSyncErrorCode.NONE
                ) {
                    haConfig.lastSyncErrorCode.toLocalizedMessage(resources, haConfig.lastSyncErrorDetail)
                } else {
                    stringResource(
                        R.string.ha_last_sync_counts,
                        haConfig.lastSyncImportedCount,
                        haConfig.lastSyncSkippedCount,
                    )
                }
                Text(
                    text = "${stringResource(R.string.ha_last_sync_timestamp, formattedTime)} · $lastDetail",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = if (haConfig.lastSyncStatus == HomeAssistantSyncStatus.ERROR) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (haConfig.enabled && uiState.haHasToken && haConfig.baseUrl.isNotBlank() && mappedCount > 0) {
                FilledTonalButton(
                    onClick = viewModel::triggerHomeAssistantSyncNow,
                    enabled = !uiState.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.ha_sync_now_action),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.settings_privacy_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = privacyBadge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    // CSV Export Options Dialog
    uiState.csvExportDialog?.let { dialogState ->
        CsvExportOptionsDialog(
            state = dialogState,
            supplyPointOptions = uiState.supplyPointOptions,
            onSelectSupplyPoint = viewModel::updateCsvExportScope,
            onSelectDelimiter = viewModel::updateCsvExportDelimiter,
            onToggleBom = viewModel::updateCsvExportBom,
            onDismiss = viewModel::dismissCsvExportDialog,
            onConfirm = viewModel::confirmCsvExportDialogAndPickDestination,
        )
    }

    // Mandatory Backup Restore Preview & Destructive Confirmation Dialog
    uiState.pendingRestore?.let { pending ->
        BackupRestoreConfirmationDialog(
            state = pending,
            onDismiss = viewModel::dismissRestoreConfirmation,
            onConfirmOverwrite = viewModel::confirmBackupRestore,
        )
    }
}

@Composable
private fun PortabilityActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(8.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CsvExportOptionsDialog(
    state: CsvExportDialogState,
    supplyPointOptions: List<ExportSupplyPointOption>,
    onSelectSupplyPoint: (Long?) -> Unit,
    onSelectDelimiter: (CsvDelimiter) -> Unit,
    onToggleBom: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.csv_export_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.csv_export_scope_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.selectedSupplyPointId == null,
                        onClick = { onSelectSupplyPoint(null) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        label = { Text(stringResource(R.string.csv_export_scope_all)) },
                    )
                    supplyPointOptions.forEach { option ->
                        FilterChip(
                            selected = state.selectedSupplyPointId == option.supplyPointId,
                            onClick = { onSelectSupplyPoint(option.supplyPointId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = {
                                Text("${option.meterName} (${stringResource(option.meterType.labelRes())})")
                            },
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.csv_export_delimiter_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = state.delimiter == CsvDelimiter.SEMICOLON,
                        onClick = { onSelectDelimiter(CsvDelimiter.SEMICOLON) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        label = { Text(stringResource(R.string.csv_export_delimiter_semicolon)) },
                    )
                    FilterChip(
                        selected = state.delimiter == CsvDelimiter.COMMA,
                        onClick = { onSelectDelimiter(CsvDelimiter.COMMA) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        label = { Text(stringResource(R.string.csv_export_delimiter_comma)) },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.csv_export_bom_title),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.csv_export_bom_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.includeUtf8Bom,
                        onCheckedChange = onToggleBom,
                    )
                }

                Text(
                    text = stringResource(R.string.csv_export_formula_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.csv_export_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.csv_export_action))
            }
        },
    )
}

@Composable
private fun BackupRestoreConfirmationDialog(
    state: PendingBackupRestoreState,
    onDismiss: () -> Unit,
    onConfirmOverwrite: () -> Unit,
) {
    val formattedTimestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(state.summary.exportedAtEpochMillis))

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
            )
        },
        title = { Text(stringResource(R.string.backup_restore_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = stringResource(R.string.backup_restore_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                state.displayName?.let { name ->
                    Text(
                        text = stringResource(R.string.backup_restore_file_label, name),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = stringResource(
                        R.string.backup_restore_meta,
                        state.summary.schemaVersion,
                        state.summary.appVersionName,
                        formattedTimestamp,
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RestoreCountTile(
                        label = stringResource(R.string.backup_restore_count_meters),
                        count = state.summary.meterCount,
                        modifier = Modifier.weight(1f),
                    )
                    RestoreCountTile(
                        label = stringResource(R.string.backup_restore_count_readings),
                        count = state.summary.readingCount,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RestoreCountTile(
                        label = stringResource(R.string.backup_restore_count_contracts),
                        count = state.summary.contractCount,
                        modifier = Modifier.weight(1f),
                    )
                    RestoreCountTile(
                        label = stringResource(R.string.backup_restore_count_replacements),
                        count = state.summary.replacementCount,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (state.missingLocalPhotoCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.backup_restore_missing_photos_note,
                            state.missingLocalPhotoCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = stringResource(R.string.backup_restore_no_secrets_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(stringResource(R.string.backup_restore_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmOverwrite,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(R.string.backup_restore_confirm_destructive))
            }
        },
    )
}

@Composable
private fun RestoreCountTile(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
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
