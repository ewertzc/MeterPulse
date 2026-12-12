package com.meterpulse.app.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.csv.CsvPortabilityRepository
import com.meterpulse.app.data.csv.SafReadTextResult
import com.meterpulse.app.domain.csv.CsvColumnMapping
import com.meterpulse.app.domain.csv.CsvDelimiter
import com.meterpulse.app.domain.csv.CsvImportPlanner
import com.meterpulse.app.domain.csv.CsvImportPreview
import com.meterpulse.app.domain.csv.CsvLimits
import com.meterpulse.app.domain.csv.CsvParsedDocument
import com.meterpulse.app.domain.csv.CsvStreamParser
import com.meterpulse.app.domain.csv.CsvTargetMode
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.model.Reading
import com.meterpulse.app.domain.model.RegisterRole
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CsvWizardStep {
    PICK_FILE,
    MAPPING,
    PREVIEW,
}

data class CsvRegisterTargetOption(
    val registerId: Long,
    val meterName: String,
    val meterNumber: String,
    val role: RegisterRole,
    val obisCode: String?,
    val unitSymbol: String,
    val isActive: Boolean,
) {
    val displayLabel: String
        get() = buildString {
            append(meterName)
            append(" · ")
            if (!obisCode.isNullOrBlank()) {
                append(obisCode)
                append(" ")
            }
            append(role.displayNameDe)
            append(" (")
            append(unitSymbol)
            append(")")
        }
}

data class CsvImportUiState(
    val step: CsvWizardStep = CsvWizardStep.PICK_FILE,
    val isBusy: Boolean = false,
    val fileDisplayName: String? = null,
    val delimiter: CsvDelimiter = CsvDelimiter.SEMICOLON,
    val hasHeaderRow: Boolean = true,
    val headerColumns: List<String> = emptyList(),
    val sampleRows: List<List<String>> = emptyList(),
    val totalDataRows: Int = 0,
    val mapping: CsvColumnMapping = CsvColumnMapping(),
    val targetMode: CsvTargetMode? = null,
    val availableRegisters: List<CsvRegisterTargetOption> = emptyList(),
    val preview: CsvImportPreview? = null,
) {
    val canBuildPreview: Boolean
        get() = mapping.hasRequiredColumns && targetMode != null && availableRegisters.isNotEmpty()
}

sealed interface CsvImportEvent {
    data object FileTooLarge : CsvImportEvent
    data object EmptyFile : CsvImportEvent
    data class ReadError(val reason: String?) : CsvImportEvent
    data class ImportCommitted(val importedCount: Int) : CsvImportEvent
    data class ImportCommitFailed(val reason: String?) : CsvImportEvent
}

@HiltViewModel
class CsvImportViewModel @Inject constructor(
    private val csvRepository: CsvPortabilityRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CsvImportUiState())
    val uiState: StateFlow<CsvImportUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<CsvImportEvent>()
    val events: SharedFlow<CsvImportEvent> = _events.asSharedFlow()

    private var rawCsvText: String? = null
    private var parsedDocument: CsvParsedDocument? = null
    private var metersWithRegisters: List<MeterWithRegisters> = emptyList()
    private var existingReadings: List<Reading> = emptyList()

    init {
        refreshDatabaseContext()
    }

    private fun refreshDatabaseContext() {
        viewModelScope.launch {
            val snapshot = csvRepository.loadImportContext()
            metersWithRegisters = snapshot.metersWithRegisters
            existingReadings = snapshot.existingReadings
            val options = buildRegisterOptions(snapshot.metersWithRegisters)
            _uiState.update { current ->
                val defaultTarget = current.targetMode ?: options.firstOrNull()?.let {
                    CsvTargetMode.SingleRegister(it.registerId)
                }
                current.copy(
                    availableRegisters = options,
                    targetMode = defaultTarget,
                )
            }
        }
    }

    fun onCsvFileSelected(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                // Ensure DB snapshot is fresh before parsing/planning
                val snapshot = csvRepository.loadImportContext()
                metersWithRegisters = snapshot.metersWithRegisters
                existingReadings = snapshot.existingReadings
                val options = buildRegisterOptions(snapshot.metersWithRegisters)

                when (val result = csvRepository.readCsvDocumentText(uri)) {
                    is SafReadTextResult.TooLarge -> {
                        _events.emit(CsvImportEvent.FileTooLarge)
                    }
                    SafReadTextResult.Empty -> {
                        _events.emit(CsvImportEvent.EmptyFile)
                    }
                    is SafReadTextResult.Error -> {
                        _events.emit(CsvImportEvent.ReadError(result.message))
                    }
                    is SafReadTextResult.Success -> {
                        rawCsvText = result.text
                        val doc = withContext(Dispatchers.Default) {
                            CsvStreamParser.parse(result.text)
                        }
                        parsedDocument = doc
                        val autoMapping = CsvStreamParser.autoDetectColumnMapping(doc)
                        val hasMeterColumns = autoMapping.meterNameColumn != null ||
                            autoMapping.meterNumberColumn != null
                        val defaultTarget = when {
                            hasMeterColumns -> CsvTargetMode.AutoMatchFromColumns
                            options.isNotEmpty() -> CsvTargetMode.SingleRegister(options.first().registerId)
                            else -> null
                        }

                        _uiState.update {
                            it.copy(
                                step = CsvWizardStep.MAPPING,
                                fileDisplayName = result.displayName ?: "import.csv",
                                delimiter = doc.delimiter,
                                hasHeaderRow = doc.hasHeaderRow,
                                headerColumns = doc.headerColumns,
                                sampleRows = doc.rows.take(CsvLimits.MAX_SAMPLE_ROWS).map { row -> row.fields },
                                totalDataRows = doc.totalDataRows,
                                mapping = autoMapping,
                                targetMode = defaultTarget,
                                availableRegisters = options,
                                preview = null,
                            )
                        }
                    }
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun selectDelimiter(delimiter: CsvDelimiter) {
        reparseRawText(delimiterOverride = delimiter, hasHeaderOverride = _uiState.value.hasHeaderRow)
    }

    fun toggleHasHeaderRow(hasHeader: Boolean) {
        reparseRawText(delimiterOverride = _uiState.value.delimiter, hasHeaderOverride = hasHeader)
    }

    private fun reparseRawText(
        delimiterOverride: CsvDelimiter,
        hasHeaderOverride: Boolean,
    ) {
        val text = rawCsvText ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val doc = withContext(Dispatchers.Default) {
                    CsvStreamParser.parse(
                        text = text,
                        delimiterOverride = delimiterOverride,
                        hasHeaderOverride = hasHeaderOverride,
                    )
                }
                parsedDocument = doc
                val autoMapping = CsvStreamParser.autoDetectColumnMapping(doc)
                _uiState.update { current ->
                    current.copy(
                        delimiter = doc.delimiter,
                        hasHeaderRow = doc.hasHeaderRow,
                        headerColumns = doc.headerColumns,
                        sampleRows = doc.rows.take(CsvLimits.MAX_SAMPLE_ROWS).map { it.fields },
                        totalDataRows = doc.totalDataRows,
                        mapping = autoMapping,
                        preview = null,
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun selectSingleRegisterMode() {
        val firstRegisterId = _uiState.value.availableRegisters.firstOrNull()?.registerId ?: return
        _uiState.update { current ->
            val target = current.targetMode as? CsvTargetMode.SingleRegister
                ?: CsvTargetMode.SingleRegister(firstRegisterId)
            current.copy(targetMode = target, preview = null)
        }
    }

    fun selectAutoMatchMode() {
        _uiState.update { it.copy(targetMode = CsvTargetMode.AutoMatchFromColumns, preview = null) }
    }

    fun selectTargetRegister(registerId: Long) {
        _uiState.update {
            it.copy(targetMode = CsvTargetMode.SingleRegister(registerId), preview = null)
        }
    }

    fun updateDateColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(dateColumn = col), preview = null) }
    }

    fun updateValueColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(valueColumn = col), preview = null) }
    }

    fun updateMeterNameColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(meterNameColumn = col), preview = null) }
    }

    fun updateMeterNumberColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(meterNumberColumn = col), preview = null) }
    }

    fun updateObisOrRoleColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(obisOrRoleColumn = col), preview = null) }
    }

    fun updateNoteColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(noteColumn = col), preview = null) }
    }

    fun updateReportedColumn(col: Int?) {
        _uiState.update { it.copy(mapping = it.mapping.copy(reportedColumn = col), preview = null) }
    }

    fun buildPreview() {
        val doc = parsedDocument ?: return
        val state = _uiState.value
        val targetMode = state.targetMode ?: return
        if (!state.mapping.hasRequiredColumns) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val preview = withContext(Dispatchers.Default) {
                    CsvImportPlanner.buildPreview(
                        document = doc,
                        mapping = state.mapping,
                        targetMode = targetMode,
                        metersWithRegisters = metersWithRegisters,
                        existingReadings = existingReadings,
                        asOfDate = timeProvider.today(),
                    )
                }
                _uiState.update {
                    it.copy(
                        step = CsvWizardStep.PREVIEW,
                        preview = preview,
                    )
                }
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    fun returnToMapping() {
        _uiState.update { it.copy(step = CsvWizardStep.MAPPING) }
    }

    fun commitImport() {
        val planned = _uiState.value.preview?.validReadings ?: return
        if (planned.isEmpty()) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            try {
                val count = csvRepository.commitImportedReadings(planned)
                _events.emit(CsvImportEvent.ImportCommitted(count))
            } catch (error: Exception) {
                _events.emit(CsvImportEvent.ImportCommitFailed(error.message))
            } finally {
                _uiState.update { it.copy(isBusy = false) }
            }
        }
    }

    private fun buildRegisterOptions(meters: List<MeterWithRegisters>): List<CsvRegisterTargetOption> {
        return meters
            .sortedWith(compareByDescending<MeterWithRegisters> { it.meter.isActive }.thenBy { it.meter.name.lowercase() })
            .flatMap { mwr ->
                mwr.registers.map { reg ->
                    CsvRegisterTargetOption(
                        registerId = reg.id,
                        meterName = mwr.meter.name,
                        meterNumber = mwr.meter.meterNumber,
                        role = reg.role,
                        obisCode = reg.obisCode,
                        unitSymbol = reg.unit.symbol,
                        isActive = mwr.meter.isActive,
                    )
                }
            }
    }
}
