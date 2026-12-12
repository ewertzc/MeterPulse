package com.meterpulse.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.backup.BackupExportResult
import com.meterpulse.app.data.backup.BackupInspectResult
import com.meterpulse.app.data.backup.BackupRestoreResult
import com.meterpulse.app.data.backup.LocalBackupRepository
import com.meterpulse.app.data.csv.CsvExportResult
import com.meterpulse.app.data.csv.CsvPortabilityRepository
import com.meterpulse.app.data.homeassistant.HaSyncExecutionResult
import com.meterpulse.app.data.homeassistant.HomeAssistantSyncRepository
import com.meterpulse.app.domain.backup.BackupSummary
import com.meterpulse.app.domain.backup.MeterPulseBackupV1
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.csv.CsvExportOptions
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import com.meterpulse.app.domain.homeassistant.HomeAssistantConfig
import com.meterpulse.app.domain.model.MeterType
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.repository.MeterRepository
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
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
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    meterRepository: MeterRepository,
    private val csvRepository: CsvPortabilityRepository,
    private val backupRepository: LocalBackupRepository,
    private val haSyncRepository: HomeAssistantSyncRepository,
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
            ::Pair,
        ),
    ) { meters, busy, exportDialog, pendingRestore, (haConfig, haHasToken) ->
        SettingsUiState(
            supplyPointOptions = buildSupplyPointOptions(meters),
            isBusy = busy,
            csvExportDialog = exportDialog,
            pendingRestore = pendingRestore,
            haConfig = haConfig,
            haHasToken = haHasToken,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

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
