package com.meterpulse.app.ui.ocr

import kotlinx.serialization.Serializable

/**
 * Serializable hand-off payload passed back via `NavBackStackEntry.savedStateHandle`
 * from `OcrScannerScreen` to `DashboardViewModel` without losing any draft fields in
 * `QuickReadingBottomSheet`.
 */
@Serializable
data class OcrScanTransferResult(
    val meterId: Long,
    val valuesByRegisterId: Map<Long, String>,
    val pendingPhotoPath: String? = null,
    val forMeterRound: Boolean = false,
) {
    companion object {
        const val SAVED_STATE_KEY: String = "meterpulse_ocr_scan_result_json"
    }
}
