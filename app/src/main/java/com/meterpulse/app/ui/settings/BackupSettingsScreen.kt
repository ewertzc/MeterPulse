package com.meterpulse.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupHealthStatus
import com.meterpulse.app.domain.backup.BackupQuickAction
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = viewModel::onBackupExportDestinationSelected,
    )
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = viewModel::onBackupRestoreSourceSelected,
    )
    val autoBackupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = viewModel::onAutoBackupFolderSelected,
    )

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.LaunchBackupExportDocument ->
                    backupExportLauncher.launch(event.suggestedFileName)

                is SettingsEvent.BackupExportSucceeded ->
                    snackbarHostState.showSnackbar(
                        resources.getString(
                            R.string.backup_export_success,
                            event.summary.meterCount,
                            event.summary.readingCount,
                            event.summary.contractCount,
                        ),
                    )

                is SettingsEvent.BackupExportFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.backup_export_error, event.reason ?: "I/O"),
                    )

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
                    snackbarHostState.showSnackbar(msg)
                }

                is SettingsEvent.BackupRestoreFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.backup_restore_error_generic, event.reason ?: "I/O"),
                    )

                SettingsEvent.BackupInspectTooLarge ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.backup_restore_error_too_large))

                SettingsEvent.BackupInspectEmpty ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.backup_restore_error_empty))

                is SettingsEvent.BackupInspectUnsupportedVersion ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.backup_restore_error_version, event.foundVersion),
                    )

                is SettingsEvent.BackupInspectMalformed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.backup_restore_error_malformed, event.reason),
                    )

                is SettingsEvent.BackupInspectIntegrityFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(
                            R.string.backup_restore_error_integrity,
                            event.issueCount,
                            event.firstDetail,
                        ),
                    )

                is SettingsEvent.AutoBackupFolderConnected ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.autobackup_toast_connected, event.folderName))

                SettingsEvent.AutoBackupFolderPermissionFailed ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.autobackup_toast_permission_failed))

                SettingsEvent.AutoBackupFolderDisconnected ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.autobackup_toast_disconnected))

                is SettingsEvent.AutoBackupRunSucceeded -> {
                    val msg = if (event.prunedCount > 0) {
                        resources.getString(
                            R.string.autobackup_toast_success_pruned,
                            event.fileName,
                            event.prunedCount,
                        )
                    } else {
                        resources.getString(R.string.autobackup_toast_success, event.fileName)
                    }
                    snackbarHostState.showSnackbar(msg)
                }

                SettingsEvent.AutoBackupRunPermissionRevoked ->
                    snackbarHostState.showSnackbar(resources.getString(R.string.autobackup_toast_permission_revoked))

                is SettingsEvent.AutoBackupRunFailed ->
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.autobackup_toast_failed, event.reason ?: "I/O"),
                    )

                else -> Unit
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_hub_backup_title),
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
                            contentDescription = stringResource(R.string.settings_back_cd),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (uiState.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (uiState.backupHealth.shouldShowBanner) {
                BackupHealthBanner(
                    assessment = uiState.backupHealth,
                    isBusy = uiState.isBusy,
                    onRunQuickAction = {
                        when (uiState.backupHealth.recommendedAction) {
                            BackupQuickAction.MANUAL_JSON_EXPORT -> viewModel.requestBackupExport()
                            BackupQuickAction.RUN_AUTO_BACKUP_NOW -> viewModel.triggerAutoBackupNow()
                            BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER -> autoBackupFolderLauncher.launch(null)
                            BackupQuickAction.NONE -> Unit
                        }
                    },
                )
            }

            // Manual Backup & Restore Card
            MeterPulseCard {
                Text(
                    text = stringResource(R.string.settings_hub_backup_manual_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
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

            // Automatic Folder Backup (SAF) Card
            MeterPulseCard {
                AutoBackupSettingsSection(
                    config = uiState.autoBackupConfig,
                    isBusy = uiState.isBusy,
                    showInlineErrorBanner = uiState.backupHealth.status != BackupHealthStatus.AUTO_BACKUP_ERROR,
                    onSelectFolder = { autoBackupFolderLauncher.launch(null) },
                    onBackupNow = viewModel::triggerAutoBackupNow,
                    onDisconnectFolder = viewModel::disconnectAutoBackupFolder,
                    onSelectMode = viewModel::setAutoBackupMode,
                    onSelectRetention = viewModel::setAutoBackupRetention,
                )
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoBackupSettingsSection(
    config: AutoBackupConfig,
    isBusy: Boolean,
    onSelectFolder: () -> Unit,
    onBackupNow: () -> Unit,
    onDisconnectFolder: () -> Unit,
    onSelectMode: (AutoBackupMode) -> Unit,
    onSelectRetention: (Int) -> Unit,
    showInlineErrorBanner: Boolean = true,
) {
    val lastBackupText = config.lastBackupEpochMillis?.let { epoch ->
        val formatted = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(epoch))
        if (config.lastBackupWasAutomatic) {
            stringResource(R.string.autobackup_last_auto, formatted)
        } else {
            stringResource(R.string.autobackup_last_manual, formatted)
        }
    } ?: stringResource(R.string.autobackup_last_none)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Backup,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.autobackup_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.autobackup_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (showInlineErrorBanner && (
                config.lastAutoBackupStatus == AutoBackupStatus.PERMISSION_REVOKED ||
                    config.lastAutoBackupStatus == AutoBackupStatus.WRITE_ERROR
                )
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (config.lastAutoBackupStatus == AutoBackupStatus.PERMISSION_REVOKED) {
                            stringResource(R.string.autobackup_status_permission_revoked)
                        } else {
                            stringResource(
                                R.string.autobackup_status_write_error,
                                config.lastAutoBackupErrorDetail ?: "I/O",
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Folder info + last backup status
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = if (config.hasFolderConfigured) {
                        stringResource(
                            R.string.autobackup_folder_selected,
                            config.folderDisplayName ?: "SAF",
                        )
                    } else {
                        stringResource(R.string.autobackup_folder_none)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = lastBackupText,
                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Action buttons: Choose/Change folder + Backup now + Disconnect
        if (!config.hasFolderConfigured) {
            FilledTonalButton(
                onClick = onSelectFolder,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.autobackup_choose_folder_action),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onBackupNow,
                    enabled = !isBusy,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Backup,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.autobackup_now_action),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                OutlinedButton(
                    onClick = onSelectFolder,
                    enabled = !isBusy,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text(stringResource(R.string.autobackup_change_folder_action))
                }
                TextButton(
                    onClick = onDisconnectFolder,
                    enabled = !isBusy,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.autobackup_disconnect_action),
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }

            Text(
                text = stringResource(R.string.autobackup_mode_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AutoBackupMode.entries.forEach { mode ->
                    val selected = config.mode == mode
                    val labelRes = when (mode) {
                        AutoBackupMode.OFF -> R.string.autobackup_mode_off
                        AutoBackupMode.ON_NEW_READING -> R.string.autobackup_mode_on_reading
                        AutoBackupMode.WEEKLY -> R.string.autobackup_mode_weekly
                    }
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectMode(mode) },
                        label = { Text(stringResource(labelRes)) },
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

            Text(
                text = stringResource(R.string.autobackup_retention_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AutoBackupPolicy.ALLOWED_RETENTION_COUNTS.forEach { count ->
                    val selected = config.retentionCount == count
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectRetention(count) },
                        label = {
                            Text(
                                text = stringResource(R.string.autobackup_retention_option, count),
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
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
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
                style = MaterialTheme.typography.titleMedium.withTabularNumerals(),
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
