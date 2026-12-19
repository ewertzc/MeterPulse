package com.meterpulse.app.ui.qr

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.meterpulse.app.data.qr.MeterQrLabelExportRepository
import com.meterpulse.app.data.report.PdfExportResult
import com.meterpulse.app.domain.model.Meter
import com.meterpulse.app.domain.model.MeterWithRegisters
import com.meterpulse.app.domain.qr.MeterQrLabelItem
import com.meterpulse.app.domain.time.TimeProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface QrLabelExportEvent {
    data class LaunchSharePdf(val uri: Uri, val fileName: String) : QrLabelExportEvent
    data object NoActiveMeters : QrLabelExportEvent
    data class ExportFailed(val reason: String?) : QrLabelExportEvent
}

@HiltViewModel
class QrLabelExportViewModel @Inject constructor(
    private val exportRepository: MeterQrLabelExportRepository,
    private val timeProvider: TimeProvider,
) : ViewModel() {

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _events = MutableSharedFlow<QrLabelExportEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<QrLabelExportEvent> = _events.asSharedFlow()

    fun exportSingleMeterLabel(meter: Meter) {
        if (!meter.isActive || meter.id <= 0L) return
        exportLabels(listOf(meter.toQrLabelItem()))
    }

    fun exportAllActiveMeterLabels(activeMeters: List<MeterWithRegisters>) {
        val items = activeMeters
            .map { it.meter }
            .filter { it.isActive && it.id > 0L }
            .sortedWith(
                compareBy<Meter>(
                    { it.location?.trim().orEmpty().lowercase().ifEmpty { "\uFFFF" } },
                    { it.meterType.primaryMedium.ordinal },
                    { it.name.lowercase() },
                    { it.id },
                ),
            )
            .map { it.toQrLabelItem() }
        if (items.isEmpty()) {
            viewModelScope.launch { _events.emit(QrLabelExportEvent.NoActiveMeters) }
            return
        }
        exportLabels(items)
    }

    private fun exportLabels(items: List<MeterQrLabelItem>) {
        if (_isExporting.value) return
        viewModelScope.launch {
            _isExporting.value = true
            try {
                when (val result = exportRepository.prepareShareableQrPdf(items, timeProvider.today())) {
                    is PdfExportResult.ShareReady -> {
                        _events.emit(
                            QrLabelExportEvent.LaunchSharePdf(
                                uri = result.uri,
                                fileName = result.fileName,
                            ),
                        )
                    }
                    is PdfExportResult.Failure -> {
                        _events.emit(QrLabelExportEvent.ExportFailed(result.reason))
                    }
                    is PdfExportResult.SavedToSaf -> Unit
                }
            } finally {
                _isExporting.value = false
            }
        }
    }

    private fun Meter.toQrLabelItem(): MeterQrLabelItem = MeterQrLabelItem(
        meterId = id,
        meterName = name,
        meterType = meterType,
        meterNumber = meterNumber,
        location = location,
    )
}
