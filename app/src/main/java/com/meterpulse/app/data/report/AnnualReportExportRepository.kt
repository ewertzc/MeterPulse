package com.meterpulse.app.data.report

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.meterpulse.app.domain.report.AnnualReportData
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface PdfExportResult {
    data class SavedToSaf(val fileName: String) : PdfExportResult
    data class ShareReady(val uri: Uri, val fileName: String) : PdfExportResult
    data class Failure(val reason: String?) : PdfExportResult
}

interface AnnualReportPdfExporter {
    suspend fun exportToSafUri(
        destinationUri: Uri,
        report: AnnualReportData,
    ): PdfExportResult

    suspend fun prepareShareablePdf(report: AnnualReportData): PdfExportResult
}

/**
 * Handles saving generated PDF reports via Android SAF (`ACTION_CREATE_DOCUMENT`) and sharing
 * via a strictly isolated `FileProvider` directory (`cacheDir/shared_reports/`), automatically
 * pruning stale temporary PDFs on every share.
 */
@Singleton
class AnnualReportExportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val renderer: AnnualReportPdfRenderer,
) : AnnualReportPdfExporter {

    override suspend fun exportToSafUri(
        destinationUri: Uri,
        report: AnnualReportData,
    ): PdfExportResult = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(destinationUri, "wt")
                ?: context.contentResolver.openOutputStream(destinationUri)
                ?: error("Could not open destination PDF document for writing")
            stream.use { output ->
                renderer.renderToStream(report, output)
            }
            PdfExportResult.SavedToSaf(fileName = report.suggestedFileName)
        }.getOrElse { error ->
            PdfExportResult.Failure(error.message)
        }
    }

    override suspend fun prepareShareablePdf(report: AnnualReportData): PdfExportResult = withContext(Dispatchers.IO) {
        runCatching {
            val shareDir = File(context.cacheDir, SHARED_REPORTS_DIR).apply {
                if (!exists()) mkdirs()
            }
            cleanupOldTempPdfs(shareDir)

            val outFile = File(shareDir, report.suggestedFileName)
            FileOutputStream(outFile).use { output ->
                renderer.renderToStream(report, output)
            }
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, outFile)
            PdfExportResult.ShareReady(
                uri = contentUri,
                fileName = report.suggestedFileName,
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
