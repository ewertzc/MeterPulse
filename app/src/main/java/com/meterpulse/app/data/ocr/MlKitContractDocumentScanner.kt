package com.meterpulse.app.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.meterpulse.app.domain.ocr.ContractDocumentScanner
import com.meterpulse.app.domain.ocr.DocumentExtractionOutcome
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 100% on-device, strictly ephemeral text extractor for utility contract letters, price notices,
 * and annual bills (PDF via native [PdfRenderer] + images via [BitmapFactory] & native [ExifInterface],
 * OCR via bundled ML Kit Text Recognition).
 *
 * Safety & privacy guarantees:
 * - Zero network calls, zero new permissions, zero persistent storage of scanned documents/photos.
 * - Strict file size cap (`20 MB`), max `3` PDF pages, bounded bitmap dimensions, immediate
 *   `bitmap.recycle()` in `finally` blocks to prevent OOM.
 * - Explicitly catches [SecurityException] on password-protected PDFs.
 * - Unconditionally deletes ephemeral camera files in `finally` and exposes [clearEphemeralCameraCache].
 */
@Singleton
class MlKitContractDocumentScanner @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ContractDocumentScanner {

    override suspend fun extractTextFromDocumentUri(uriString: String): DocumentExtractionOutcome =
        withContext(Dispatchers.IO) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull()
                ?: return@withContext DocumentExtractionOutcome.Error("Invalid document URI")

            val reportedSize = queryFileSize(uri)
            if (reportedSize != null && reportedSize > MAX_DOCUMENT_BYTES) {
                return@withContext DocumentExtractionOutcome.TooLarge
            }

            val isPdf = detectIsPdf(uri)
            if (isPdf) {
                extractFromPdfUri(uri)
            } else {
                extractFromImageUri(uri)
            }
        }

    override suspend fun extractTextFromEphemeralCameraFile(filePath: String): DocumentExtractionOutcome =
        withContext(Dispatchers.IO) {
            val file = File(filePath)
            try {
                if (!file.isFile || file.length() <= 0L) {
                    return@withContext DocumentExtractionOutcome.EmptyText
                }
                if (file.length() > MAX_DOCUMENT_BYTES) {
                    return@withContext DocumentExtractionOutcome.TooLarge
                }
                extractFromLocalImageFile(file)
            } finally {
                runCatching { file.delete() }
                clearEphemeralCameraCache()
            }
        }

    override fun clearEphemeralCameraCache() {
        val dir = File(context.cacheDir, SCAN_TMP_DIR_NAME)
        if (!dir.exists()) return
        runCatching {
            dir.listFiles()?.forEach { child ->
                runCatching { child.delete() }
            }
        }
    }

    private fun extractFromPdfUri(uri: Uri): DocumentExtractionOutcome {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (_: SecurityException) {
            return DocumentExtractionOutcome.PasswordProtected
        } catch (t: Throwable) {
            return DocumentExtractionOutcome.Error(t.message)
        } ?: return DocumentExtractionOutcome.Error("Could not open PDF document")

        return pfd.use { descriptor ->
            val renderer = try {
                PdfRenderer(descriptor)
            } catch (_: SecurityException) {
                return@use DocumentExtractionOutcome.PasswordProtected
            } catch (t: Throwable) {
                return@use DocumentExtractionOutcome.Error(t.message)
            }

            renderer.use { pdf ->
                val pageCount = pdf.pageCount.coerceAtMost(MAX_PDF_PAGES)
                if (pageCount <= 0) {
                    return@use DocumentExtractionOutcome.EmptyText
                }

                val activeRecognizer: TextRecognizer =
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val combined = StringBuilder()

                try {
                    for (pageIndex in 0 until pageCount) {
                        var bitmap: Bitmap? = null
                        val page = pdf.openPage(pageIndex)
                        try {
                            val (targetW, targetH) = computePdfRenderSize(page.width, page.height)
                            bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                            val image = InputImage.fromBitmap(bitmap, 0)
                            val recognized = Tasks.await(
                                activeRecognizer.process(image),
                                OCR_TIMEOUT_SECONDS,
                                TimeUnit.SECONDS,
                            )
                            val pageText = recognized.text.trim()
                            if (pageText.isNotEmpty()) {
                                if (combined.isNotEmpty()) combined.append('\n')
                                combined.append(pageText)
                            }
                        } finally {
                            page.close()
                            bitmap?.recycle()
                        }
                    }
                } catch (_: SecurityException) {
                    return@use DocumentExtractionOutcome.PasswordProtected
                } catch (t: Throwable) {
                    return@use DocumentExtractionOutcome.Error(t.message)
                } finally {
                    runCatching { activeRecognizer.close() }
                }

                val finalText = combined.toString().trim()
                if (finalText.isEmpty()) {
                    DocumentExtractionOutcome.EmptyText
                } else {
                    DocumentExtractionOutcome.Success(rawText = finalText, pageCount = pageCount)
                }
            }
        }
    }

    private fun extractFromImageUri(uri: Uri): DocumentExtractionOutcome {
        val rotationDegrees = readExifRotationFromUri(uri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
        }.onFailure {
            return DocumentExtractionOutcome.Error(it.message)
        }

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return DocumentExtractionOutcome.Error("Unsupported or unreadable image")
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_EDGE_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val bitmap = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }.getOrNull() ?: return DocumentExtractionOutcome.Error("Failed to decode image")

        return runOcrOnBitmapAndRecycle(bitmap, rotationDegrees)
    }

    private fun extractFromLocalImageFile(file: File): DocumentExtractionOutcome {
        val rotationDegrees = runCatching {
            exifOrientationToDegrees(
                ExifInterface(file.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                ),
            )
        }.getOrDefault(0)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return DocumentExtractionOutcome.Error("Unreadable camera image")
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, MAX_IMAGE_EDGE_PX)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            ?: return DocumentExtractionOutcome.Error("Failed to decode camera image")

        return runOcrOnBitmapAndRecycle(bitmap, rotationDegrees)
    }

    private fun runOcrOnBitmapAndRecycle(
        bitmap: Bitmap,
        rotationDegrees: Int,
    ): DocumentExtractionOutcome {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val image = InputImage.fromBitmap(bitmap, rotationDegrees)
            val recognized = Tasks.await(
                recognizer.process(image),
                OCR_TIMEOUT_SECONDS,
                TimeUnit.SECONDS,
            )
            val text = recognized.text.trim()
            if (text.isEmpty()) {
                DocumentExtractionOutcome.EmptyText
            } else {
                DocumentExtractionOutcome.Success(rawText = text, pageCount = 1)
            }
        } catch (t: Throwable) {
            DocumentExtractionOutcome.Error(t.message)
        } finally {
            bitmap.recycle()
            runCatching { recognizer.close() }
        }
    }

    private fun detectIsPdf(uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty()
        if (mime.equals("application/pdf", ignoreCase = true)) return true
        if (mime.startsWith("image/", ignoreCase = true)) return false

        val displayName = queryDisplayName(uri).orEmpty().lowercase()
        if (displayName.endsWith(".pdf")) return true
        if (displayName.endsWith(".jpg") || displayName.endsWith(".jpeg") || displayName.endsWith(".png") || displayName.endsWith(".webp")) {
            return false
        }

        // Magic-byte fallback: check "%PDF-" header
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val header = ByteArray(5)
                val read = stream.read(header)
                read == 5 &&
                    header[0] == '%'.code.toByte() &&
                    header[1] == 'P'.code.toByte() &&
                    header[2] == 'D'.code.toByte() &&
                    header[3] == 'F'.code.toByte() &&
                    header[4] == '-'.code.toByte()
            } ?: false
        }.getOrDefault(false)
    }

    private fun readExifRotationFromUri(uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val orientation = ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            exifOrientationToDegrees(orientation)
        } ?: 0
    }.getOrDefault(0)

    private fun exifOrientationToDegrees(orientation: Int): Int = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    private fun computePdfRenderSize(pageWidth: Int, pageHeight: Int): Pair<Int, Int> {
        val safeW = pageWidth.coerceAtLeast(1)
        val safeH = pageHeight.coerceAtLeast(1)
        // Render at ~2x PDF points (~144–200 DPI for A4) capped strictly at MAX_PDF_EDGE_PX against OOM
        val desiredScale = minOf(
            MAX_PDF_WIDTH_PX.toDouble() / safeW.toDouble(),
            MAX_PDF_HEIGHT_PX.toDouble() / safeH.toDouble(),
            2.4,
        )
        val w = (safeW * desiredScale).roundToInt().coerceIn(320, MAX_PDF_WIDTH_PX)
        val h = (safeH * desiredScale).roundToInt().coerceIn(320, MAX_PDF_HEIGHT_PX)
        return w to h
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= maxEdgePx) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()

    private fun queryFileSize(uri: Uri): Long? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0 && !cursor.isNull(idx)) cursor.getLong(idx) else null
            } else {
                null
            }
        }
    }.getOrNull()

    companion object {
        const val SCAN_TMP_DIR_NAME = "scan_tmp"
        const val EPHEMERAL_CAMERA_FILENAME = "doc_scan.jpg"
        const val MAX_PDF_PAGES = 3
        const val MAX_DOCUMENT_BYTES = 20L * 1024L * 1024L
        private const val MAX_PDF_WIDTH_PX = 1600
        private const val MAX_PDF_HEIGHT_PX = 2200
        private const val MAX_IMAGE_EDGE_PX = 2048
        private const val OCR_TIMEOUT_SECONDS = 20L

        /**
         * Wipes `cacheDir/scan_tmp/` and prepares a fresh ephemeral target file for
         * `ActivityResultContracts.TakePicture`.
         */
        fun prepareEphemeralCameraFile(context: Context): File {
            val dir = File(context.cacheDir, SCAN_TMP_DIR_NAME)
            if (dir.exists()) {
                dir.listFiles()?.forEach { runCatching { it.delete() } }
            } else {
                dir.mkdirs()
            }
            return File(dir, EPHEMERAL_CAMERA_FILENAME)
        }
    }
}
