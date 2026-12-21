package com.meterpulse.app.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.BuildConfig
import com.meterpulse.app.R
import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.AutoBackupStatus
import com.meterpulse.app.domain.backup.BackupHealthAssessment
import com.meterpulse.app.domain.backup.BackupHealthStatus
import com.meterpulse.app.domain.backup.BackupQuickAction
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantSyncStatus
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.common.toLocalizedMessage
import com.meterpulse.app.ui.components.MeterPulseCard
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class PendingNotificationAction {
    ENABLE_READING_REMINDER,
    ENABLE_CONTRACT_REMINDER,
    ENABLE_BACKUP_REMINDER,
    SEND_DEBUG_TEST,
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themePreferences: ThemePreferences,
    privacyBadge: String,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onOpenCsvImport: () -> Unit,
    onOpenAnnualReport: () -> Unit = {},
    onOpenHandoverProtocol: () -> Unit = {},
    onPrintAllQrLabels: () -> Unit = {},
    onOpenHomeAssistant: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current

    var pendingNotificationAction by remember { mutableStateOf<PendingNotificationAction?>(null) }
    var showNotificationDeniedBanner by rememberSaveable { mutableStateOf(false) }
    var showReminderDayDialog by rememberSaveable { mutableStateOf(false) }
    var showReminderTimeDialog by rememberSaveable { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val action = pendingNotificationAction
        pendingNotificationAction = null
        if (granted) {
            showNotificationDeniedBanner = false
            when (action) {
                PendingNotificationAction.ENABLE_READING_REMINDER ->
                    viewModel.setReadingReminderEnabled(true)
                PendingNotificationAction.ENABLE_CONTRACT_REMINDER ->
                    viewModel.setContractReminderEnabled(true)
                PendingNotificationAction.ENABLE_BACKUP_REMINDER ->
                    viewModel.setBackupReminderEnabled(true)
                PendingNotificationAction.SEND_DEBUG_TEST ->
                    viewModel.sendDebugTestReadingReminder()
                null -> Unit
            }
        } else {
            showNotificationDeniedBanner = true
        }
    }

    fun ensureNotificationPermissionThen(
        action: PendingNotificationAction,
        onAllowed: () -> Unit,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingNotificationAction = action
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            showNotificationDeniedBanner = true
            return
        }
        showNotificationDeniedBanner = false
        onAllowed()
    }

    fun openSystemNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        runCatching { context.startActivity(intent) }
    }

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
    val autoBackupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = viewModel::onAutoBackupFolderSelected,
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

                SettingsEvent.ReminderTestSent ->
                    onShowSnackbar(resources.getString(R.string.reminder_debug_test_sent))

                SettingsEvent.ReminderTestPermissionMissing -> {
                    showNotificationDeniedBanner = true
                    onShowSnackbar(resources.getString(R.string.reminder_debug_test_permission_missing))
                }

                is SettingsEvent.AutoBackupFolderConnected ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_connected, event.folderName))

                SettingsEvent.AutoBackupFolderPermissionFailed ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_permission_failed))

                SettingsEvent.AutoBackupFolderDisconnected ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_disconnected))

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
                    onShowSnackbar(msg)
                }

                SettingsEvent.AutoBackupRunPermissionRevoked ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_permission_revoked))

                is SettingsEvent.AutoBackupRunFailed ->
                    onShowSnackbar(
                        resources.getString(R.string.autobackup_toast_failed, event.reason ?: "I/O"),
                    )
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

        // v1.1.0 Sprint 1 + Sprint 2: Offline Reminder Engine Card
        RemindersSettingsCard(
            config = uiState.reminderConfig,
            backupReminderEnabled = uiState.autoBackupConfig.reminderEnabled,
            showPermissionDeniedBanner = showNotificationDeniedBanner,
            onToggleReadingReminder = { enabled ->
                if (enabled) {
                    ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_READING_REMINDER) {
                        viewModel.setReadingReminderEnabled(true)
                    }
                } else {
                    viewModel.setReadingReminderEnabled(false)
                }
            },
            onOpenDayPicker = { showReminderDayDialog = true },
            onOpenTimePicker = { showReminderTimeDialog = true },
            onToggleContractReminder = { enabled ->
                if (enabled) {
                    ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_CONTRACT_REMINDER) {
                        viewModel.setContractReminderEnabled(true)
                    }
                } else {
                    viewModel.setContractReminderEnabled(false)
                }
            },
            onSelectContractLeadDays = viewModel::updateContractLeadDays,
            onToggleBackupReminder = { enabled ->
                if (enabled) {
                    ensureNotificationPermissionThen(PendingNotificationAction.ENABLE_BACKUP_REMINDER) {
                        viewModel.setBackupReminderEnabled(true)
                    }
                } else {
                    viewModel.setBackupReminderEnabled(false)
                }
            },
            onOpenNotificationSettings = ::openSystemNotificationSettings,
            onSendDebugTestReminder = if (BuildConfig.DEBUG) {
                {
                    ensureNotificationPermissionThen(PendingNotificationAction.SEND_DEBUG_TEST) {
                        viewModel.sendDebugTestReadingReminder()
                    }
                }
            } else {
                null
            },
        )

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

            PortabilityActionRow(
                icon = Icons.Rounded.PictureAsPdf,
                title = stringResource(R.string.portability_pdf_report_title),
                subtitle = stringResource(R.string.portability_pdf_report_subtitle),
                enabled = !uiState.isBusy,
                onClick = onOpenAnnualReport,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.AutoMirrored.Rounded.Assignment,
                title = stringResource(R.string.portability_handover_pdf_title),
                subtitle = stringResource(R.string.portability_handover_pdf_subtitle),
                enabled = !uiState.isBusy,
                onClick = onOpenHandoverProtocol,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.Rounded.QrCode2,
                title = stringResource(R.string.qr_labels_settings_title),
                subtitle = stringResource(R.string.qr_labels_settings_subtitle),
                enabled = !uiState.isBusy,
                onClick = onPrintAllQrLabels,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = privacyBadge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    )
                }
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

    if (showReminderDayDialog) {
        ReminderDayPickerDialog(
            currentDaySpec = uiState.reminderConfig.readingDaySpec,
            onSelectDaySpec = { selectedSpec ->
                showReminderDayDialog = false
                viewModel.updateReadingSchedule(
                    daySpec = selectedSpec,
                    hour = uiState.reminderConfig.readingHour,
                    minute = uiState.reminderConfig.readingMinute,
                )
            },
            onDismiss = { showReminderDayDialog = false },
        )
    }

    if (showReminderTimeDialog) {
        ReminderTimePickerDialog(
            initialHour = uiState.reminderConfig.readingHour,
            initialMinute = uiState.reminderConfig.readingMinute,
            onConfirmTime = { hour, minute ->
                showReminderTimeDialog = false
                viewModel.updateReadingSchedule(
                    daySpec = uiState.reminderConfig.readingDaySpec,
                    hour = hour,
                    minute = minute,
                )
            },
            onDismiss = { showReminderTimeDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindersSettingsCard(
    config: ReminderConfig,
    backupReminderEnabled: Boolean,
    showPermissionDeniedBanner: Boolean,
    onToggleReadingReminder: (Boolean) -> Unit,
    onOpenDayPicker: () -> Unit,
    onOpenTimePicker: () -> Unit,
    onToggleContractReminder: (Boolean) -> Unit,
    onSelectContractLeadDays: (Int) -> Unit,
    onToggleBackupReminder: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSendDebugTestReminder: (() -> Unit)?,
) {
    val daySummary = when (val spec = config.readingDaySpec) {
        ReminderDaySpec.LastDayOfMonth -> stringResource(R.string.reminder_reading_day_last)
        is ReminderDaySpec.FixedDay -> stringResource(R.string.reminder_reading_day_fixed, spec.day)
    }
    val timeSummary = String.format(Locale.US, "%02d:%02d", config.readingHour, config.readingMinute)

    MeterPulseCard {
        Text(
            text = stringResource(R.string.reminder_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.reminder_section_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (showPermissionDeniedBanner) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.reminder_permission_denied_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Text(
                        text = stringResource(R.string.reminder_permission_denied_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(
                        onClick = onOpenNotificationSettings,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.reminder_open_system_settings),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }

        // 1. Monthly Reading Reminder
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminder_reading_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reminder_reading_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = config.readingReminderEnabled,
                onCheckedChange = onToggleReadingReminder,
            )
        }

        AnimatedVisibility(visible = config.readingReminderEnabled) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReminderPickerChip(
                        icon = Icons.Rounded.CalendarToday,
                        label = stringResource(R.string.reminder_reading_day_label),
                        value = daySummary,
                        onClick = onOpenDayPicker,
                        modifier = Modifier.weight(1.35f),
                    )
                    ReminderPickerChip(
                        icon = Icons.Rounded.Schedule,
                        label = stringResource(R.string.reminder_reading_time_label),
                        value = timeSummary,
                        onClick = onOpenTimePicker,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = stringResource(R.string.reminder_smart_skip_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 2. Contract & Billing-Cycle Reminders
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminder_contract_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reminder_contract_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = config.contractReminderEnabled,
                onCheckedChange = onToggleContractReminder,
            )
        }

        AnimatedVisibility(visible = config.contractReminderEnabled) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminder_contract_lead_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ReminderConfig.ALLOWED_CONTRACT_LEAD_DAYS.forEach { leadDays ->
                        val selected = config.contractLeadDays == leadDays
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectContractLeadDays(leadDays) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = {
                                Text(
                                    text = stringResource(R.string.reminder_contract_lead_days, leadDays),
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

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // 3. Backup Reminder (> 30 days or auto-backup failure)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.reminder_backup_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.reminder_backup_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = backupReminderEnabled,
                onCheckedChange = onToggleBackupReminder,
            )
        }

        if (onSendDebugTestReminder != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FilledTonalButton(
                onClick = onSendDebugTestReminder,
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.reminder_debug_test_action),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun BackupHealthBanner(
    assessment: BackupHealthAssessment,
    isBusy: Boolean,
    onRunQuickAction: () -> Unit,
) {
    val semantic = MeterPulseThemeTokens.semanticColors
    val containerColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.errorContainer
        BackupHealthStatus.OVERDUE -> semantic.balanceOnTrackContainer
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val iconTint = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        BackupHealthStatus.OVERDUE -> semantic.balanceOnTrack
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val titleColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val bodyColor = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val icon = when (assessment.status) {
        BackupHealthStatus.AUTO_BACKUP_ERROR,
        BackupHealthStatus.OVERDUE,
        -> Icons.Rounded.Warning
        else -> Icons.Rounded.Info
    }

    val titleText = when (assessment.status) {
        BackupHealthStatus.NEVER_BACKED_UP -> stringResource(R.string.backup_banner_never_title)
        BackupHealthStatus.OVERDUE -> stringResource(
            R.string.backup_banner_overdue_title,
            assessment.daysSinceLastBackup ?: AutoBackupPolicy.DEFAULT_REMINDER_MAX_AGE_DAYS,
        )
        BackupHealthStatus.AUTO_BACKUP_ERROR -> stringResource(R.string.backup_banner_error_title)
        else -> ""
    }
    val bodyText = when (assessment.status) {
        BackupHealthStatus.NEVER_BACKED_UP -> stringResource(R.string.backup_banner_never_body)
        BackupHealthStatus.OVERDUE -> stringResource(R.string.backup_banner_overdue_body)
        BackupHealthStatus.AUTO_BACKUP_ERROR -> if (assessment.autoBackupErrorStatus == AutoBackupStatus.PERMISSION_REVOKED) {
            stringResource(R.string.autobackup_status_permission_revoked)
        } else {
            stringResource(
                R.string.autobackup_status_write_error,
                assessment.errorDetail ?: "I/O",
            )
        }
        else -> ""
    }
    val actionLabel = when (assessment.recommendedAction) {
        BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER -> stringResource(R.string.backup_banner_action_check_folder)
        else -> stringResource(R.string.backup_banner_action_backup_now)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = if (assessment.status == BackupHealthStatus.NEVER_BACKED_UP) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = titleText,
                    tint = iconTint,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(18.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                        color = titleColor,
                    )
                    Text(
                        text = bodyText,
                        style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                        color = bodyColor,
                    )
                }
            }

            if (assessment.recommendedAction != BackupQuickAction.NONE) {
                FilledTonalButton(
                    onClick = onRunQuickAction,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = if (assessment.recommendedAction == BackupQuickAction.RECONNECT_AUTO_BACKUP_FOLDER) {
                            Icons.Rounded.FolderOpen
                        } else {
                            Icons.Rounded.Backup
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = actionLabel,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoBackupSettingsSection(
    config: AutoBackupConfig,
    isBusy: Boolean,
    showInlineErrorBanner: Boolean = true,
    onSelectFolder: () -> Unit,
    onBackupNow: () -> Unit,
    onDisconnectFolder: () -> Unit,
    onSelectMode: (AutoBackupMode) -> Unit,
    onSelectRetention: (Int) -> Unit,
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
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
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
private fun ReminderPickerChip(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier
            .defaultMinSize(minHeight = 52.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium.withTabularNumerals(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderDayPickerDialog(
    currentDaySpec: ReminderDaySpec,
    onSelectDaySpec: (ReminderDaySpec) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_reading_day_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilterChip(
                    selected = currentDaySpec == ReminderDaySpec.LastDayOfMonth,
                    onClick = { onSelectDaySpec(ReminderDaySpec.LastDayOfMonth) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    label = { Text(stringResource(R.string.reminder_reading_day_last)) },
                    leadingIcon = if (currentDaySpec == ReminderDaySpec.LastDayOfMonth) {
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
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (ReminderDaySpec.MIN_FIXED_DAY..ReminderDaySpec.MAX_FIXED_DAY).forEach { day ->
                        val isSelected = currentDaySpec == ReminderDaySpec.FixedDay(day)
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectDaySpec(ReminderDaySpec.FixedDay(day)) },
                            modifier = Modifier.defaultMinSize(minWidth = 52.dp, minHeight = 48.dp),
                            label = {
                                Text(
                                    text = day.toString(),
                                    style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                )
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_close))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onConfirmTime: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reminder_reading_time_dialog_title)) },
        text = {
            TimePicker(state = timePickerState)
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirmTime(timePickerState.hour, timePickerState.minute) },
            ) {
                Text(stringResource(R.string.common_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )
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
