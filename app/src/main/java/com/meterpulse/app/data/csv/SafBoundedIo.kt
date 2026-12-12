package com.meterpulse.app.data.csv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.io.Writer
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SafReadTextResult {
    data class Success(
        val text: String,
        val displayName: String?,
        val byteCount: Long,
    ) : SafReadTextResult

    data class TooLarge(val maxBytes: Long) : SafReadTextResult
    data object Empty : SafReadTextResult
    data class Error(val message: String?) : SafReadTextResult
}

@Singleton
class SafBoundedIo @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    suspend fun readUtf8Bounded(
        uri: Uri,
        maxBytes: Long,
    ): SafReadTextResult = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri)
        val reportedSize = queryFileSize(uri)
        if (reportedSize != null && reportedSize > maxBytes) {
            return@withContext SafReadTextResult.TooLarge(maxBytes)
        }

        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_CHUNK_SIZE)
                val out = ByteArrayOutputStream()
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        return@withContext SafReadTextResult.TooLarge(maxBytes)
                    }
                    out.write(buffer, 0, read)
                }
                if (total == 0L) {
                    return@withContext SafReadTextResult.Empty
                }
                val text = out.toString(StandardCharsets.UTF_8.name())
                if (text.isBlank()) {
                    SafReadTextResult.Empty
                } else {
                    SafReadTextResult.Success(
                        text = text,
                        displayName = displayName,
                        byteCount = total,
                    )
                }
            } ?: SafReadTextResult.Error("Could not open selected document")
        }.getOrElse { error ->
            SafReadTextResult.Error(error.message)
        }
    }

    suspend fun writeUtf8(
        uri: Uri,
        block: (Writer) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: context.contentResolver.openOutputStream(uri)
                ?: error("Could not open destination document for writing")
            stream.use { output ->
                OutputStreamWriter(output, StandardCharsets.UTF_8).buffered().use { writer ->
                    block(writer)
                    writer.flush()
                }
            }
        }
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
        private const val DEFAULT_CHUNK_SIZE = 8192
    }
}
