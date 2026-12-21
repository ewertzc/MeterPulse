package com.meterpulse.app.data.report

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.meterpulse.app.domain.report.HandoverProtocolData
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Contract for exporting a [HandoverProtocolData] to SAF or a temporary `FileProvider` URI.
 * Reuses [PdfExportResult] and the existing `cacheDir/shared_reports/` FileProvider path.
 */
interface HandoverProtocolPdfExporter {
    suspend fun exportToSafUri(destinationUri: Uri, protocol: HandoverProtocolData): PdfExportResult
    suspend fun prepareShareablePdf(protocol: HandoverProtocolData): PdfExportResult
}

@Singleton
class HandoverProtocolExportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val renderer: HandoverProtocolPdfRenderer,
) : HandoverProtocolPdfExporter {

    override suspend fun exportToSafUri(
        destinationUri: Uri,
        protocol: HandoverProtocolData,
    ): PdfExportResult = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(destinationUri, "w")
                ?: error("Unable to open target document for writing.")
            stream.use { output ->
                renderer.renderToStream(protocol, output)
            }
            PdfExportResult.SavedToSaf(fileName = protocol.suggestedFileName)
        }.getOrElse { err ->
            PdfExportResult.Failure(err.message)
        }
    }

    override suspend fun prepareShareablePdf(protocol: HandoverProtocolData): PdfExportResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val shareDir = File(context.cacheDir, SHARED_REPORTS_DIR).apply { mkdirs() }
                cleanupOldTempPdfs(shareDir)

                val safeName = protocol.suggestedFileName
                    .replace(Regex("[^A-Za-z0-9._-]"), "_")
                    .ifBlank { "MeterPulse-Handover.pdf" }
                val targetFile = File(shareDir, safeName)
                targetFile.outputStream().use { out ->
                    renderer.renderToStream(protocol, out)
                }

                val authority = "${context.packageName}.fileprovider"
                val contentUri = FileProvider.getUriForFile(context, authority, targetFile)
                PdfExportResult.ShareReady(uri = contentUri, fileName = safeName)
            }.getOrElse { err ->
                PdfExportResult.Failure(err.message)
            }
        }

    private fun cleanupOldTempPdfs(shareDir: File) {
        shareDir.listFiles()?.forEach { child ->
            if (child.isFile && child.name.endsWith(".pdf", ignoreCase = true)) {
                runCatching { child.delete() }
            }
        }
    }

    companion object {
        private const val SHARED_REPORTS_DIR = "shared_reports"
    }
}
