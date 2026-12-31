package com.meterpulse.app.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.BuildConfig
import com.meterpulse.app.R
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import com.meterpulse.app.domain.backup.BackupQuickAction
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.model.ThemeMode
import com.meterpulse.app.domain.model.ThemePreferences
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import com.meterpulse.app.domain.usecase.BackupHubState
import com.meterpulse.app.domain.usecase.BackupHubSummary
import com.meterpulse.app.domain.usecase.HomeAssistantHubState
import com.meterpulse.app.domain.usecase.HomeAssistantHubSummary
import com.meterpulse.app.domain.usecase.RemindersHubSummary
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.common.labelRes
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themePreferences: ThemePreferences,
    privacyBadge: String,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onDynamicColorToggled: (Boolean) -> Unit,
    onOpenCsvImport: () -> Unit,
    onOpenHomeAssistant: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    onOpenAnnualReport: () -> Unit = {},
    onOpenHandoverProtocol: () -> Unit = {},
    onPrintAllQrLabels: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    var showCsvSheet by rememberSaveable { mutableStateOf(false) }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = viewModel::onCsvExportDestinationSelected,
    )
    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = viewModel::onBackupExportDestinationSelected,
    )
    val autoBackupFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = viewModel::onAutoBackupFolderSelected,
    )

    // Strictly handles Hub-initiated actions (CSV export + conditional BackupHealthBanner 1-tap actions)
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

                is SettingsEvent.CsvExportFailed ->
                    onShowSnackbar(resources.getString(R.string.csv_export_error, event.reason ?: "I/O"))

                is SettingsEvent.BackupExportSucceeded ->
                    onShowSnackbar(
                        resources.getString(
                            R.string.backup_export_success,
                            event.summary.meterCount,
                            event.summary.readingCount,
                            event.summary.contractCount,
                        ),
                    )

                is SettingsEvent.BackupExportFailed ->
                    onShowSnackbar(resources.getString(R.string.backup_export_error, event.reason ?: "I/O"))

                is SettingsEvent.AutoBackupFolderConnected ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_connected, event.folderName))

                SettingsEvent.AutoBackupFolderPermissionFailed ->
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_permission_failed))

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
                    onShowSnackbar(resources.getString(R.string.autobackup_toast_failed, event.reason ?: "I/O"))

                else -> Unit
            }
        }
    }

    val hub = uiState.hubSummary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (uiState.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        // 1. Documents & Print: 3 equal-height tiles side by side
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_documents_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    DocumentQuickTile(
                        icon = Icons.Rounded.PictureAsPdf,
                        label = stringResource(R.string.settings_doc_tile_annual_pdf),
                        enabled = !uiState.isBusy,
                        onClick = onOpenAnnualReport,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    DocumentQuickTile(
                        icon = Icons.AutoMirrored.Rounded.Assignment,
                        label = stringResource(R.string.settings_doc_tile_handover_pdf),
                        enabled = !uiState.isBusy,
                        onClick = onOpenHandoverProtocol,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    DocumentQuickTile(
                        icon = Icons.Rounded.QrCode2,
                        label = stringResource(R.string.settings_doc_tile_qr_labels),
                        enabled = !uiState.isBusy,
                        onClick = onPrintAllQrLabels,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }

        // 2. Compact Inline Appearance Card (Single-line segmented theme + Dynamic Color switch)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_appearance_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ThemeMode.entries.forEachIndexed { index, mode ->
                        val selected = mode == themePreferences.themeMode
                        val fullLabel = stringResource(mode.labelRes())
                        val shortLabel = stringResource(
                            when (mode) {
                                ThemeMode.SYSTEM -> R.string.theme_mode_short_system
                                ThemeMode.LIGHT -> R.string.theme_mode_short_light
                                ThemeMode.DARK -> R.string.theme_mode_short_dark
                            },
                        )
                        SegmentedButton(
                            selected = selected,
                            onClick = { onThemeModeSelected(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ThemeMode.entries.size,
                            ),
                            icon = {},
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .semantics { contentDescription = fullLabel },
                            label = {
                                Text(
                                    text = shortLabel,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.settings_dynamic_color_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        )
                        Switch(
                            checked = themePreferences.dynamicColor,
                            onCheckedChange = onDynamicColorToggled,
                            colors = MeterPulseSwitchDefaults.colors(),
                        )
                    }
                }
            }
        }

        // 3. Conditional Backup Health Banner directly on Hub (only when NEVER_BACKED_UP / OVERDUE / ERROR)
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

        // 4. Settings Hub: 4 calm live-summary navigation rows
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                SettingsHubRow(
                    icon = Icons.Rounded.NotificationsActive,
                    title = stringResource(R.string.settings_hub_reminders_title),
                    summary = formatRemindersHubSummary(hub.reminders),
                    onClick = onOpenReminders,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                SettingsHubRow(
                    icon = Icons.Rounded.Backup,
                    title = stringResource(R.string.settings_hub_backup_title),
                    summary = formatBackupHubSummary(hub.backup),
                    tone = hub.backup.tone,
                    onClick = onOpenBackup,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                SettingsHubRow(
                    icon = Icons.Rounded.SwapVert,
                    title = stringResource(R.string.settings_hub_csv_title),
                    summary = stringResource(R.string.settings_hub_csv_subtitle),
                    enabled = !uiState.isBusy,
                    onClick = { showCsvSheet = true },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                SettingsHubRow(
                    icon = Icons.Rounded.Home,
                    title = stringResource(R.string.ha_screen_title),
                    summary = formatHomeAssistantHubSummary(hub.homeAssistant),
                    tone = hub.homeAssistant.tone,
                    enabled = !uiState.isBusy,
                    onClick = onOpenHomeAssistant,
                )
            }
        }

        // 5. Compact Privacy & App Version Footer
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = stringResource(R.string.settings_privacy_cd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text(
                        text = privacyBadge,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.settings_app_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                    )
                }
            }
        }
    }

    // CSV Import & Export Bottom Sheet
    if (showCsvSheet) {
        CsvPortabilityBottomSheet(
            isBusy = uiState.isBusy,
            onDismiss = { showCsvSheet = false },
            onImportCsv = {
                showCsvSheet = false
                onOpenCsvImport()
            },
            onExportCsv = {
                showCsvSheet = false
                viewModel.openCsvExportDialog()
            },
        )
    }

    // CSV Export Options Dialog (existing flow preserved 100%)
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
}

@Composable
private fun DocumentQuickTile(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = 68.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CsvPortabilityBottomSheet(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onImportCsv: () -> Unit,
    onExportCsv: () -> Unit,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_hub_csv_title),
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
            PortabilityActionRow(
                icon = Icons.Rounded.UploadFile,
                title = stringResource(R.string.portability_csv_import_title),
                subtitle = stringResource(R.string.portability_csv_import_subtitle),
                enabled = !isBusy,
                onClick = onImportCsv,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            PortabilityActionRow(
                icon = Icons.Rounded.Download,
                title = stringResource(R.string.portability_csv_export_title),
                subtitle = stringResource(R.string.portability_csv_export_subtitle),
                enabled = !isBusy,
                onClick = onExportCsv,
            )
        }
    }
}

@Composable
private fun formatRemindersHubSummary(summary: RemindersHubSummary): String {
    if (!summary.isAnyEnabled) return stringResource(R.string.settings_hub_reminders_off)

    val parts = mutableListOf<String>()
    if (summary.readingEnabled) {
        val dayStr = when (val spec = summary.readingDaySpec) {
            ReminderDaySpec.LastDayOfMonth -> stringResource(R.string.settings_hub_reminders_day_last_short)
            is ReminderDaySpec.FixedDay -> stringResource(R.string.settings_hub_reminders_day_fixed_short, spec.day)
        }
        val timeStr = String.format(Locale.US, "%02d:%02d", summary.readingHour, summary.readingMinute)
        parts.add(stringResource(R.string.settings_hub_reminders_monthly_part, dayStr, timeStr))
    }
    if (summary.contractEnabled) {
        parts.add(stringResource(R.string.settings_hub_reminders_deadlines_part, summary.contractLeadDays))
    }
    if (summary.backupReminderEnabled && parts.size < 2) {
        parts.add(stringResource(R.string.settings_hub_reminders_backup_part))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun formatBackupHubSummary(summary: BackupHubSummary): String {
    val folder = summary.folderDisplayName ?: "SAF"
    val dateStr = summary.lastBackupDate?.let { GermanNumberFormat.formatDate(it) }
    return when (summary.state) {
        BackupHubState.AUTO_BACKUP_ERROR_PERMISSION ->
            stringResource(R.string.settings_hub_backup_error_permission)
        BackupHubState.AUTO_BACKUP_ERROR_WRITE ->
            stringResource(R.string.settings_hub_backup_error_write)
        BackupHubState.AUTO_BACKUP_OVERDUE ->
            stringResource(R.string.settings_hub_backup_auto_overdue, folder)
        BackupHubState.AUTO_BACKUP_CONNECTED -> if (dateStr != null) {
            stringResource(R.string.settings_hub_backup_auto_with_date, folder, dateStr)
        } else {
            stringResource(R.string.settings_hub_backup_auto_folder_only, folder)
        }
        BackupHubState.MANUAL_BACKUP_OVERDUE ->
            stringResource(
                R.string.settings_hub_backup_overdue,
                summary.daysSinceLastBackup ?: AutoBackupPolicy.DEFAULT_REMINDER_MAX_AGE_DAYS,
            )
        BackupHubState.MANUAL_BACKUP_OK -> if (dateStr != null) {
            stringResource(R.string.settings_hub_backup_last_date, dateStr)
        } else {
            stringResource(R.string.settings_hub_backup_no_data)
        }
        BackupHubState.NEVER_BACKED_UP ->
            stringResource(R.string.settings_hub_backup_never)
        BackupHubState.NO_DATA ->
            stringResource(R.string.settings_hub_backup_no_data)
    }
}

@Composable
private fun formatHomeAssistantHubSummary(summary: HomeAssistantHubSummary): String = when (summary.state) {
    HomeAssistantHubState.DISABLED ->
        stringResource(R.string.ha_settings_status_disabled)
    HomeAssistantHubState.SETUP_INCOMPLETE ->
        stringResource(R.string.ha_settings_status_setup_incomplete)
    HomeAssistantHubState.SYNC_ERROR ->
        stringResource(R.string.settings_hub_ha_sync_error)
    HomeAssistantHubState.ENABLED_READY ->
        stringResource(R.string.ha_settings_status_enabled, summary.mappedSensorCount)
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
                        label = { Text(stringResource(R.string.csv_export_scope_all)) },
                    )
                    supplyPointOptions.forEach { option ->
                        FilterChip(
                            selected = state.selectedSupplyPointId == option.supplyPointId,
                            onClick = { onSelectSupplyPoint(option.supplyPointId) },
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
                        label = { Text(stringResource(R.string.csv_export_delimiter_semicolon)) },
                    )
                    FilterChip(
                        selected = state.delimiter == CsvDelimiter.COMMA,
                        onClick = { onSelectDelimiter(CsvDelimiter.COMMA) },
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
                        colors = MeterPulseSwitchDefaults.colors(),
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
