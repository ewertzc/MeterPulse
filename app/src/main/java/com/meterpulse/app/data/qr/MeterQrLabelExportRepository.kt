package com.meterpulse.app.data.qr

import android.content.Context
import androidx.core.content.FileProvider
import com.meterpulse.app.data.report.PdfExportResult
import com.meterpulse.app.domain.qr.MeterQrLabelItem
import com.meterpulse.app.domain.qr.MeterQrLabelSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Generates ephemeral A4 QR sticker PDFs into the strictly isolated `cacheDir/shared_reports/`
 * `FileProvider` directory, automatically pruning previous temporary PDFs on every export.
 */
@Singleton
class MeterQrLabelExportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val renderer: MeterQrLabelPdfRenderer,
) {

    suspend fun prepareShareableQrPdf(
        labels: List<MeterQrLabelItem>,
        asOfDate: LocalDate,
    ): PdfExportResult = withContext(Dispatchers.IO) {
        if (labels.isEmpty()) {
            return@withContext PdfExportResult.Failure("No active meters to export")
        }
        runCatching {
            val shareDir = File(context.cacheDir, SHARED_REPORTS_DIR).apply {
                if (!exists()) mkdirs()
            }
            cleanupOldTempPdfs(shareDir)

            val fileName = MeterQrLabelSpec.buildSuggestedFileName(
                singleMeterName = labels.singleOrNull()?.meterName,
                asOfDate = asOfDate,
            )
            val outFile = File(shareDir, fileName)
            FileOutputStream(outFile).use { output ->
                renderer.renderToStream(
                    labels = labels,
                    asOfDate = asOfDate,
                    outputStream = output,
                )
            }
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, outFile)
            PdfExportResult.ShareReady(
                uri = contentUri,
                fileName = fileName,
            )
        }.getOrElse { error ->
            PdfExportResult.Failure(error.message)
        }
    }

    private fun cleanupOldTempPdfs(shareDir: File) {
        val now = System.currentTimeMillis()
        shareDir.listFiles()?.forEach { file ->
            if (file.isFile && (now - file.lastModified() > TEMP_PDF_MAX_AGE_MS || file.extension.equals("pdf", ignoreCase = true))) {
                runCatching { file.delete() }
            }
        }
    }

    companion object {
        private const val SHARED_REPORTS_DIR = "shared_reports"
        private const val TEMP_PDF_MAX_AGE_MS = 60L * 60L * 1000L
    }
}
