package com.meterpulse.app.data.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import com.meterpulse.app.domain.backup.BackupValidator
import com.meterpulse.app.domain.ocr.ReadingPhotoStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class ReadingPhotoStorage @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ReadingPhotoStore {

    private val pendingDir: File
        get() = File(context.cacheDir, PENDING_DIR_NAME).apply { mkdirs() }

    private val committedDir: File
        get() = File(context.filesDir, COMMITTED_DIR_NAME).apply { mkdirs() }

    /**
     * Compresses an upright [bitmap] into a private staged JPEG inside `cacheDir/ocr_pending/`.
     * Never writes to public MediaStore/Gallery and strips GPS/EXIF metadata by fresh JPEG encoding.
     */
    suspend fun savePendingBitmap(bitmap: Bitmap): String? = withContext(Dispatchers.IO) {
        runCatching {
            val scaled = downscaleIfNeeded(bitmap, MAX_EDGE_PX)
            val file = File(pendingDir, "pending_${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { out ->
                val ok = scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.flush()
                if (!ok) error("JPEG compression failed")
            }
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
            file.canonicalPath
        }.getOrNull()
    }

    override suspend fun commitPendingPhoto(pendingPhotoPath: String): String? = withContext(Dispatchers.IO) {
        val source = resolveSafeFile(pendingPhotoPath, pendingDir) ?: return@withContext null
        if (!source.exists() || !source.isFile) return@withContext null

        val targetDir = committedDir
        val finalName = "reading_${UUID.randomUUID()}.jpg"
        val finalFile = File(targetDir, finalName)

        // Fast path: atomic rename when cacheDir and filesDir share the same filesystem mount.
        if (source.renameTo(finalFile) && finalFile.exists()) {
            return@withContext finalFile.canonicalPath
        }

        // Cross-mount / OEM fallback: stream copy into temp file in targetDir, rename, then delete source.
        val tempTarget = File(targetDir, ".tmp_$finalName")
        val copied = runCatching {
            source.inputStream().use { input ->
                FileOutputStream(tempTarget).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            if (!tempTarget.renameTo(finalFile)) {
                error("Could not finalize proof photo rename")
            }
            true
        }.getOrDefault(false)

        if (!copied) {
            tempTarget.delete()
            return@withContext null
        }

        runCatching { source.delete() }
        finalFile.canonicalPath
    }

    override suspend fun discardPendingPhoto(pendingPhotoPath: String) = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(pendingPhotoPath, pendingDir) ?: return@withContext
        runCatching {
            if (file.exists() && file.isFile) {
                file.delete()
            }
        }
        Unit
    }

    override suspend fun deleteCommittedPhoto(photoPath: String) = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(photoPath, committedDir) ?: return@withContext
        runCatching {
            if (file.exists() && file.isFile) {
                file.delete()
            }
        }
        Unit
    }

    override suspend fun pruneStalePendingPhotos(maxAgeMillis: Long) = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, PENDING_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return@withContext
        val cutoff = System.currentTimeMillis() - maxAgeMillis.coerceAtLeast(0L)
        dir.listFiles()?.forEach { child ->
            if (child.isFile && child.lastModified() < cutoff) {
                runCatching { child.delete() }
            }
        }
    }

    override suspend fun committedPhotoExists(photoPath: String): Boolean = withContext(Dispatchers.IO) {
        resolveCommittedPhotoFile(photoPath) != null
    }

    /**
     * Resolves an existing committed proof photo strictly inside `filesDir/reading_photos/`
     * without creating missing directories. Enforces canonical path confinement against traversal.
     */
    internal fun resolveCommittedPhotoFile(photoPath: String?): File? {
        if (photoPath.isNullOrBlank()) return null
        val dir = File(context.filesDir, COMMITTED_DIR_NAME)
        if (!dir.isDirectory) return null
        val file = resolveSafeFile(photoPath, dir) ?: return null
        return file.takeIf { it.exists() && it.isFile }
    }

    /**
     * Extracts a safe single-segment filename for backup export if [photoPath] points inside
     * `filesDir/reading_photos/`. Never leaks absolute directory paths into backup JSON.
     */
    fun extractSafeCommittedFileName(photoPath: String?): String? {
        if (photoPath.isNullOrBlank()) return null
        val file = resolveSafeFile(photoPath, committedDir) ?: return null
        val fileName = file.name
        return fileName.takeIf { BackupValidator.isSafePhotoFileName(it) }
    }

    /**
     * Resolves a backed-up single-segment [photoFileName] strictly inside `filesDir/reading_photos/`.
     * Returns canonical path only when the file actually exists locally; otherwise returns `null`
     * so stale references are cleaned up on restore.
     */
    fun resolveExistingCommittedPhotoPath(photoFileName: String?): String? {
        if (photoFileName.isNullOrBlank() || !BackupValidator.isSafePhotoFileName(photoFileName)) {
            return null
        }
        val file = resolveSafeFile(photoFileName, committedDir) ?: return null
        return if (file.exists() && file.isFile) file.canonicalPath else null
    }

    /**
     * Safely decodes a proof photo for UI display (`filesDir/reading_photos/` or `cacheDir/ocr_pending/`),
     * enforcing strict directory confinement against path traversal.
     */
    suspend fun loadPhotoBitmap(
        photoPath: String,
        maxEdgePx: Int = VIEWER_MAX_EDGE_PX,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = resolveSafeFile(photoPath, committedDir)
            ?: resolveSafeFile(photoPath, pendingDir)
            ?: return@withContext null
        if (!file.exists() || !file.isFile) return@withContext null

        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.canonicalPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val sampleSize = computeInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxEdgePx = maxEdgePx,
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
            }
            BitmapFactory.decodeFile(file.canonicalPath, decodeOptions)
        }.getOrNull()
    }

    /**
     * Safely decodes a user-selected gallery image [uri] (Android Photo Picker `PickVisualMedia`)
     * into a software `ARGB_8888` upright [Bitmap] bounded to [maxEdgePx].
     *
     * Uses `ImageDecoder` (API 29+) so EXIF rotation is applied automatically without requiring
     * any external storage permissions or third-party EXIF libraries.
     */
    suspend fun decodeGalleryImage(
        uri: Uri,
        maxEdgePx: Int = GALLERY_MAX_EDGE_PX,
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val srcW = info.size.width
                val srcH = info.size.height
                val largest = max(srcW, srcH)
                if (largest > maxEdgePx && largest > 0) {
                    val scale = maxEdgePx.toFloat() / largest.toFloat()
                    val targetW = (srcW * scale).roundToInt().coerceAtLeast(1)
                    val targetH = (srcH * scale).roundToInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetW, targetH)
                }
            }
        }.getOrNull()
    }

    private fun resolveSafeFile(rawPath: String, allowedBaseDir: File): File? {
        if (rawPath.isBlank() || rawPath.length > MAX_PATH_LENGTH || rawPath.contains('\u0000')) {
            return null
        }
        return runCatching {
            val baseCanonical = allowedBaseDir.canonicalFile
            val candidate = if (File(rawPath).isAbsolute) {
                File(rawPath).canonicalFile
            } else {
                File(baseCanonical, rawPath).canonicalFile
            }
            val basePrefix = baseCanonical.path.trimEnd(File.separatorChar) + File.separatorChar
            if (candidate.path.startsWith(basePrefix)) candidate else null
        }.getOrNull()
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxEdge || largest <= 0) return bitmap
        val scale = maxEdge.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdgePx: Int): Int {
        var inSampleSize = 1
        var largest = max(width, height)
        while (largest / 2 >= maxEdgePx) {
            inSampleSize *= 2
            largest /= 2
        }
        return inSampleSize
    }

    companion object {
        const val PENDING_DIR_NAME = "ocr_pending"
        const val COMMITTED_DIR_NAME = "reading_photos"
        private const val MAX_EDGE_PX = 1600
        private const val GALLERY_MAX_EDGE_PX = 1920
        private const val VIEWER_MAX_EDGE_PX = 1600
        private const val JPEG_QUALITY = 82
        private const val MAX_PATH_LENGTH = 1024
    }
}
