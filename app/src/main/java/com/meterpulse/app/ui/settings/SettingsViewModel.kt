package com.meterpulse.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.backup.AutoBackupExecutionResult
import com.meterpulse.app.data.backup.AutoBackupWorkScheduler
import com.meterpulse.app.data.backup.BackupExportResult
import com.meterpulse.app.data.backup.BackupInspectResult
import com.meterpulse.app.data.backup.BackupRestoreResult
import com.meterpulse.app.data.backup.LocalBackupRepository
import com.meterpulse.app.data.backup.SafTreeBackupStore
import com.meterpulse.app.data.csv.CsvExportResult
import com.meterpulse.app.data.csv.CsvPortabilityRepository
import com.meterpulse.app.data.homeassistant.HaSyncExecutionResult
import com.meterpulse.app.data.homeassistant.HomeAssistantSyncRepository
import com.meterpulse.app.data.reminder.ReminderNotificationManager
import com.meterpulse.app.data.reminder.ReminderWorkScheduler
import com.meterpulse.app.domain.backup.AutoBackupConfig
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.backup.BackupHealthAssessment
import com.meterpulse.app.domain.backup.BackupHealthEvaluator
import com.meterpulse.app.domain.backup.BackupSummary
import com.meterpulse.app.domain.backup.MeterPulseBackupV1
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.csv.CsvExportOptions
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.reminder.ReminderConfig
import com.meterpulse.app.domain.reminder.ReminderDaySpec
import com.meterpulse.app.domain.repository.AutoBackupRepository
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.repository.ReadingRepository
import com.meterpulse.app.domain.repository.ReminderRepository
import com.meterpulse.app.domain.time.TimeProvider
import com.meterpulse.app.domain.usecase.BuildSettingsHubSummaryUseCase
import com.meterpulse.app.domain.usecase.SettingsHubSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExportSupplyPointOption(
    val supplyPointId: Long,
    val meterName: String,
    val meterType: MeterType,
)

data class CsvExportDialogState(
    val selectedSupplyPointId: Long? = null,
    val delimiter: CsvDelimiter = CsvDelimiter.SEMICOLON,
    val includeUtf8Bom: Boolean = true,
)

data class PendingBackupRestoreState(
    val backup: MeterPulseBackupV1,
    val summary: BackupSummary,
    val missingLocalPhotoCount: Int,
    val displayName: String?,
)

data class SettingsUiState(
    val supplyPointOptions: List<ExportSupplyPointOption> = emptyList(),
    val isBusy: Boolean = false,
    val csvExportDialog: CsvExportDialogState? = null,
    val pendingRestore: PendingBackupRestoreState? = null,
    val haConfig: HomeAssistantConfig = HomeAssistantConfig(),
    val haHasToken: Boolean = false,
    val reminderConfig: ReminderConfig = ReminderConfig(),
    val autoBackupConfig: AutoBackupConfig = AutoBackupConfig(),
    val backupHealth: BackupHealthAssessment = BackupHealthAssessment(),
    val hubSummary: SettingsHubSummary = SettingsHubSummary(),
)

sealed interface SettingsEvent {
    data class LaunchCsvExportDocument(val suggestedFileName: String) : SettingsEvent
    data class LaunchBackupExportDocument(val suggestedFileName: String) : SettingsEvent
    data class CsvExportSucceeded(val rowCount: Int) : SettingsEvent
    data class CsvExportFailed(val reason: String?) : SettingsEvent
    data class BackupExportSucceeded(val summary: BackupSummary) : SettingsEvent
    data class BackupExportFailed(val reason: String?) : SettingsEvent
    data class BackupRestoreSucceeded(
        val summary: BackupSummary,
        val clearedPhotoReferenceCount: Int,
    ) : SettingsEvent

    data class BackupRestoreFailed(val reason: String?) : SettingsEvent
    data object BackupInspectTooLarge : SettingsEvent
    data object BackupInspectEmpty : SettingsEvent
    data class BackupInspectUnsupportedVersion(val foundVersion: Int) : SettingsEvent
    data class BackupInspectMalformed(val reason: String) : SettingsEvent
    data class BackupInspectIntegrityFailed(val issueCount: Int, val firstDetail: String) : SettingsEvent
    data class HaSyncSucceeded(val importedCount: Int, val skippedCount: Int) : SettingsEvent
    data class HaSyncFailed(val errorCode: HaSyncErrorCode, val detail: String?) : SettingsEvent
    data object ReminderTestSent : SettingsEvent
    data object ReminderTestPermissionMissing : SettingsEvent
    data class AutoBackupFolderConnected(val folderName: String) : SettingsEvent
    data object AutoBackupFolderPermissionFailed : SettingsEvent
    data object AutoBackupFolderDisconnected : SettingsEvent
    data class AutoBackupRunSucceeded(val fileName: String, val prunedCount: Int) : SettingsEvent
    data object AutoBackupRunPermissionRevoked : SettingsEvent
    data class AutoBackupRunFailed(val reason: String?) : SettingsEvent
}

private data class SettingsAuxState(
    val haConfig: HomeAssistantConfig,
    val haHasToken: Boolean,
    val reminderConfig: ReminderConfig,
    val autoBackupConfig: AutoBackupConfig,
    val readingCount: Int,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    meterRepository: MeterRepository,
    readingRepository: ReadingRepository,
    private val csvRepository: CsvPortabilityRepository,
    private val backupRepository: LocalBackupRepository,
    private val haSyncRepository: HomeAssistantSyncRepository,
    private val reminderRepository: ReminderRepository,
    private val reminderWorkScheduler: ReminderWorkScheduler,
    private val reminderNotificationManager: ReminderNotificationManager,
    private val autoBackupRepository: AutoBackupRepository,
    private val autoBackupWorkScheduler: AutoBackupWorkScheduler,
    private val safTreeBackupStore: SafTreeBackupStore,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val isBusyFlow = MutableStateFlow(false)
    private val csvExportDialogFlow = MutableStateFlow<CsvExportDialogState?>(null)
    private val pendingRestoreFlow = MutableStateFlow<PendingBackupRestoreState?>(null)
    private var pendingCsvExportOptions: CsvExportOptions = CsvExportOptions()

    private val _events = MutableSharedFlow<SettingsEvent>()
    val events: SharedFlow<SettingsEvent> = _events.asSharedFlow()

    val uiState: StateFlow<SettingsUiState> = combine(
        meterRepository.observeAllMetersWithRegisters(),
        isBusyFlow,
        csvExportDialogFlow,
        pendingRestoreFlow,
        combine(
            haSyncRepository.observeConfig(),
            haSyncRepository.observeHasToken(),
            reminderRepository.observeConfig(),
            autoBackupRepository.observeConfig(),
            readingRepository.observeAllReadings(),
        ) { haConfig, haHasToken, reminderConfig, autoBackupConfig, readings ->
            SettingsAuxState(
                haConfig = haConfig,
                haHasToken = haHasToken,
                reminderConfig = reminderConfig,
                autoBackupConfig = autoBackupConfig,
                readingCount = readings.size,
            )
        },
    ) { meters, busy, exportDialog, pendingRestore, aux ->
        val backupHealth = BackupHealthEvaluator.evaluate(
            meterCount = meters.size,
            readingCount = aux.readingCount,
            config = aux.autoBackupConfig,
            nowEpochMillis = timeProvider.nowEpochMillis(),
        )
        val hubSummary = BuildSettingsHubSummaryUseCase.build(
            reminderConfig = aux.reminderConfig,
            autoBackupConfig = aux.autoBackupConfig,
            backupHealth = backupHealth,
            haConfig = aux.haConfig,
            haHasToken = aux.haHasToken,
            zoneId = ZoneId.systemDefault(),
        )
        SettingsUiState(
            supplyPointOptions = buildSupplyPointOptions(meters),
            isBusy = busy,
            csvExportDialog = exportDialog,
            pendingRestore = pendingRestore,
            haConfig = aux.haConfig,
            haHasToken = aux.haHasToken,
            reminderConfig = aux.reminderConfig,
            autoBackupConfig = aux.autoBackupConfig,
            backupHealth = backupHealth,
            hubSummary = hubSummary,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun setReadingReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            reminderRepository.setReadingReminderEnabled(enabled)
            val updated = reminderRepository.getConfig()
            reminderWorkScheduler.syncReadingReminder(updated)
        }
    }

    fun updateReadingSchedule(daySpec: ReminderDaySpec, hour: Int, minute: Int) {
        viewModelScope.launch {
            reminderRepository.setReadingSchedule(daySpec = daySpec, hour = hour, minute = minute)
            val updated = reminderRepository.getConfig()
            reminderWorkScheduler.syncReadingReminder(updated)
        }
    }

    fun setSmartSkipEnabled(enabled: Boolean) {
        viewModelScope.launch {
            reminderRepository.setSmartSkipEnabled(enabled)
        }
    }

    fun setContractReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            reminderRepository.setContractReminderEnabled(enabled)
            val updatedReminder = reminderRepository.getConfig()
            val backupConfig = autoBackupRepository.getConfig()
            reminderWorkScheduler.syncDailyMaintenanceCheck(
                contractReminderEnabled = updatedReminder.contractReminderEnabled,
                backupReminderEnabled = backupConfig.reminderEnabled,
            )
        }
    }

    fun updateContractLeadDays(leadDays: Int) {
        viewModelScope.launch {
            reminderRepository.setContractLeadDays(leadDays)
            val updatedReminder = reminderRepository.getConfig()
            val backupConfig = autoBackupRepository.getConfig()
            reminderWorkScheduler.syncDailyMaintenanceCheck(
                contractReminderEnabled = updatedReminder.contractReminderEnabled,
                backupReminderEnabled = backupConfig.reminderEnabled,
            )
        }
    }

    fun setBackupReminderEnabled(enabled: Boolean) {
        viewModelScope.launch {
            autoBackupRepository.setReminderEnabled(enabled)
            val reminderConfig = reminderRepository.getConfig()
            val updatedBackup = autoBackupRepository.getConfig()
            reminderWorkScheduler.syncDailyMaintenanceCheck(
                contractReminderEnabled = reminderConfig.contractReminderEnabled,
                backupReminderEnabled = updatedBackup.reminderEnabled,
            )
        }
    }

    fun onAutoBackupFolderSelected(treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            val previousUri = autoBackupRepository.getConfig().treeUri
            val granted = safTreeBackupStore.takePersistableTreePermission(treeUri)
            if (!granted) {
                _events.emit(SettingsEvent.AutoBackupFolderPermissionFailed)
                return@launch
            }
            val newUriString = treeUri.toString()
            if (previousUri != null && previousUri != newUriString) {
                safTreeBackupStore.releasePersistableTreePermissionSafely(previousUri)
            }
            val displayName = safTreeBackupStore.resolveFolderDisplayName(treeUri)
            autoBackupRepository.setFolder(treeUri = newUriString, displayName = displayName)
            val updated = autoBackupRepository.getConfig()
            autoBackupWorkScheduler.syncSchedule(updated)
            _events.emit(SettingsEvent.AutoBackupFolderConnected(displayName))
        }
    }

    fun disconnectAutoBackupFolder() {
        viewModelScope.launch {
            val previousUri = autoBackupRepository.getConfig().treeUri
            autoBackupWorkScheduler.cancelAll()
            autoBackupRepository.clearFolder()
            safTreeBackupStore.releasePersistableTreePermissionSafely(previousUri)
            _events.emit(SettingsEvent.AutoBackupFolderDisconnected)
        }
    }

    fun setAutoBackupMode(mode: AutoBackupMode) {
        viewModelScope.launch {
            autoBackupRepository.setMode(mode)
            val updated = autoBackupRepository.getConfig()
            autoBackupWorkScheduler.syncSchedule(updated)
        }
    }

    fun setAutoBackupRetention(retentionCount: Int) {
        viewModelScope.launch {
            autoBackupRepository.setRetentionCount(retentionCount)
        }
    }

    fun triggerAutoBackupNow() {
        viewModelScope.launch {
            val config = autoBackupRepository.getConfig()
            val uriString = config.treeUri ?: return@launch
            val treeUri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@launch
            isBusyFlow.value = true
            try {
                when (val result = backupRepository.exportAutoBackupToTree(treeUri, config.retentionCount)) {
                    is AutoBackupExecutionResult.Success ->
                        _events.emit(
                            SettingsEvent.AutoBackupRunSucceeded(
                                fileName = result.fileName,
                                prunedCount = result.prunedCount,
                            ),
                        )
                    is AutoBackupExecutionResult.PermissionRevoked ->
                        _events.emit(SettingsEvent.AutoBackupRunPermissionRevoked)
                    is AutoBackupExecutionResult.WriteError ->
                        _events.emit(SettingsEvent.AutoBackupRunFailed(result.reason))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun sendDebugTestReadingReminder() {
        viewModelScope.launch {
            val activeMeterNames = uiState.value.supplyPointOptions.map { it.meterName }
            val posted = reminderNotificationManager.showReadingReminder(activeMeterNames)
            if (posted) {
                _events.emit(SettingsEvent.ReminderTestSent)
            } else {
                _events.emit(SettingsEvent.ReminderTestPermissionMissing)
            }
        }
    }

    fun triggerHomeAssistantSyncNow() {
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                when (val result = haSyncRepository.syncNow(requireEnabled = true)) {
                    is HaSyncExecutionResult.Success -> {
                        _events.emit(
                            SettingsEvent.HaSyncSucceeded(
                                importedCount = result.importedCount,
                                skippedCount = result.skipped.size,
                            ),
                        )
                    }

                    is HaSyncExecutionResult.Failure -> {
                        _events.emit(
                            SettingsEvent.HaSyncFailed(
                                errorCode = result.errorCode,
                                detail = result.sanitizedDetail,
                            ),
                        )
                    }
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun openCsvExportDialog() {
        csvExportDialogFlow.value = CsvExportDialogState(
            selectedSupplyPointId = null,
            delimiter = CsvDelimiter.SEMICOLON,
            includeUtf8Bom = true,
        )
    }

    fun dismissCsvExportDialog() {
        csvExportDialogFlow.value = null
    }

    fun updateCsvExportScope(supplyPointId: Long?) {
        csvExportDialogFlow.update { it?.copy(selectedSupplyPointId = supplyPointId) }
    }

    fun updateCsvExportDelimiter(delimiter: CsvDelimiter) {
        csvExportDialogFlow.update { it?.copy(delimiter = delimiter) }
    }

    fun updateCsvExportBom(includeBom: Boolean) {
        csvExportDialogFlow.update { it?.copy(includeUtf8Bom = includeBom) }
    }

    fun confirmCsvExportDialogAndPickDestination() {
        val dialog = csvExportDialogFlow.value ?: return
        pendingCsvExportOptions = CsvExportOptions(
            supplyPointId = dialog.selectedSupplyPointId,
            delimiter = dialog.delimiter,
            includeUtf8Bom = dialog.includeUtf8Bom,
        )
        csvExportDialogFlow.value = null
        val today = timeProvider.today()
        viewModelScope.launch {
            _events.emit(SettingsEvent.LaunchCsvExportDocument("meterpulse_export_$today.csv"))
        }
    }

    fun onCsvExportDestinationSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                when (val result = csvRepository.exportCsvToUri(uri, pendingCsvExportOptions)) {
                    is CsvExportResult.Success ->
                        _events.emit(SettingsEvent.CsvExportSucceeded(result.exportedRowCount))
                    is CsvExportResult.Failure ->
                        _events.emit(SettingsEvent.CsvExportFailed(result.reason))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun requestBackupExport() {
        val today = timeProvider.today()
        viewModelScope.launch {
            _events.emit(SettingsEvent.LaunchBackupExportDocument("meterpulse_backup_$today.json"))
        }
    }

    fun onBackupExportDestinationSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                when (val result = backupRepository.exportBackupToUri(uri)) {
                    is BackupExportResult.Success ->
                        _events.emit(SettingsEvent.BackupExportSucceeded(result.summary))
                    is BackupExportResult.Failure ->
                        _events.emit(SettingsEvent.BackupExportFailed(result.reason))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun onBackupRestoreSourceSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                when (val result = backupRepository.inspectBackupFromUri(uri)) {
                    is BackupInspectResult.Ready -> {
                        pendingRestoreFlow.value = PendingBackupRestoreState(
                            backup = result.backup,
                            summary = result.summary,
                            missingLocalPhotoCount = result.missingLocalPhotoCount,
                            displayName = result.displayName,
                        )
                    }
                    is BackupInspectResult.FileTooLarge ->
                        _events.emit(SettingsEvent.BackupInspectTooLarge)
                    BackupInspectResult.EmptyFile ->
                        _events.emit(SettingsEvent.BackupInspectEmpty)
                    is BackupInspectResult.UnsupportedSchemaVersion ->
                        _events.emit(SettingsEvent.BackupInspectUnsupportedVersion(result.foundVersion))
                    is BackupInspectResult.MalformedJson ->
                        _events.emit(SettingsEvent.BackupInspectMalformed(result.reason))
                    is BackupInspectResult.ValidationFailed -> {
                        val first = result.issues.firstOrNull()
                        val detail = if (first != null) "${first.table}: ${first.detail}" else "integrity"
                        _events.emit(
                            SettingsEvent.BackupInspectIntegrityFailed(
                                issueCount = result.issues.size,
                                firstDetail = detail,
                            ),
                        )
                    }
                    is BackupInspectResult.ReadError ->
                        _events.emit(SettingsEvent.BackupRestoreFailed(result.reason))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun dismissRestoreConfirmation() {
        pendingRestoreFlow.value = null
    }

    fun confirmBackupRestore() {
        val pending = pendingRestoreFlow.value ?: return
        pendingRestoreFlow.value = null
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                when (val result = backupRepository.restoreBackup(pending.backup)) {
                    is BackupRestoreResult.Success -> {
                        _events.emit(
                            SettingsEvent.BackupRestoreSucceeded(
                                summary = result.summary,
                                clearedPhotoReferenceCount = result.clearedPhotoReferenceCount,
                            ),
                        )
                    }
                    is BackupRestoreResult.Failure -> {
                        _events.emit(SettingsEvent.BackupRestoreFailed(result.reason))
                    }
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    private fun buildSupplyPointOptions(meters: List<MeterWithRegisters>): List<ExportSupplyPointOption> {
        return meters
            .groupBy { it.meter.supplyPointId }
            .mapNotNull { (supplyPointId, group) ->
                val representative = group.firstOrNull { it.meter.isActive } ?: group.firstOrNull()
                    ?: return@mapNotNull null
                ExportSupplyPointOption(
                    supplyPointId = supplyPointId,
                    meterName = representative.meter.name,
                    meterType = representative.meter.meterType,
                )
            }
            .sortedBy { it.meterName.lowercase() }
    }
}
