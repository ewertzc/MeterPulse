package com.meterpulse.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.meterpulse.app.data.csv.SafBoundedIo
import com.meterpulse.app.domain.backup.AutoBackupFileEntry
import com.meterpulse.app.domain.backup.AutoBackupPolicy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SafTreeWriteResult {
    data class Success(
        val fileName: String,
        val prunedCount: Int,
    ) : SafTreeWriteResult

    data class PermissionRevoked(val reason: String?) : SafTreeWriteResult
    data class WriteError(val reason: String?) : SafTreeWriteResult
}

/**
 * Android SAF document-tree helper built directly on [DocumentsContract] (minSdk 29+).
 *
 * Guarantees:
 * - **Write-before-Prune:** Writes the complete JSON backup first; only after the new file is
 *   flushed and closed does it run [AutoBackupPolicy.selectFilesToPrune] and delete strictly
 *   whitelisted excess `MeterPulse-AutoBackup-*.json` files.
 * - **Safe Permission Lifecycle:** Always wraps `releasePersistableUriPermission` in `runCatching`
 *   so externally removed/revoked folders never crash the app.
 */
@Singleton
class SafTreeBackupStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val safIo: SafBoundedIo,
) {

    fun takePersistableTreePermission(treeUri: Uri): Boolean = runCatching {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(treeUri, flags)
        true
    }.getOrDefault(false)

    fun releasePersistableTreePermissionSafely(treeUriString: String?) {
        if (treeUriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(treeUriString)
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        }
    }

    fun hasPersistedReadWritePermission(treeUri: Uri): Boolean = runCatching {
        context.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isReadPermission && perm.isWritePermission
        }
    }.getOrDefault(false)

    fun resolveFolderDisplayName(treeUri: Uri): String {
        val queried = runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        }.getOrNull()

        if (!queried.isNullOrBlank()) return queried
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        return treeId?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
            ?: treeUri.lastPathSegment
            ?: "SAF Folder"
    }

    suspend fun writeAndRotate(
        treeUri: Uri,
        fileName: String,
        utf8JsonPayload: String,
        retentionCount: Int,
    ): SafTreeWriteResult = withContext(Dispatchers.IO) {
        if (!hasPersistedReadWritePermission(treeUri)) {
            return@withContext SafTreeWriteResult.PermissionRevoked("Persisted SAF folder permission missing")
        }

        val parentDocUri = runCatching {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        }.getOrElse { error ->
            return@withContext SafTreeWriteResult.PermissionRevoked(error.message)
        }

        // Step 1: Create new auto-backup file inside target SAF folder.
        val createdDocUri = try {
            DocumentsContract.createDocument(
                context.contentResolver,
                parentDocUri,
                "application/json",
                fileName,
            )
        } catch (se: SecurityException) {
            return@withContext SafTreeWriteResult.PermissionRevoked(se.message)
        } catch (error: Exception) {
            return@withContext SafTreeWriteResult.WriteError(error.message)
        } ?: return@withContext SafTreeWriteResult.WriteError("Could not create backup file in target folder")

        // Step 2: Write full JSON payload BEFORE touching any existing backups.
        val writeResult = safIo.writeUtf8(createdDocUri) { writer ->
            writer.write(utf8JsonPayload)
        }
        if (writeResult.isFailure) {
            // Best-effort cleanup of the incomplete newly created file; never prune older backups!
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, createdDocUri) }
            val failure = writeResult.exceptionOrNull()
            return@withContext if (failure is SecurityException) {
                SafTreeWriteResult.PermissionRevoked(failure.message)
            } else {
                SafTreeWriteResult.WriteError(failure?.message)
            }
        }

        // Step 3: Only after confirmed write success, list children and prune excess auto-backups.
        val prunedCount = pruneExcessAutoBackups(
            treeUri = treeUri,
            retentionCount = retentionCount,
        )

        SafTreeWriteResult.Success(
            fileName = fileName,
            prunedCount = prunedCount,
        )
    }

    private fun pruneExcessAutoBackups(
        treeUri: Uri,
        retentionCount: Int,
    ): Int {
        val entries = listChildEntries(treeUri)
        if (entries.isEmpty()) return 0

        val toDelete = AutoBackupPolicy.selectFilesToPrune(
            entries = entries,
            retentionCount = retentionCount,
        )
        var deleted = 0
        for (entry in toDelete) {
            // Double defense-in-depth check before every deleteDocument call.
            if (!AutoBackupPolicy.isAutoBackupFileName(entry.displayName)) continue
            val success = runCatching {
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, entry.id)
                DocumentsContract.deleteDocument(context.contentResolver, docUri)
            }.getOrDefault(false)
            if (success) deleted++
        }
        return deleted
    }

    private fun listChildEntries(treeUri: Uri): List<AutoBackupFileEntry> = runCatching {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val result = mutableListOf<AutoBackupFileEntry>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val id = if (idIdx >= 0) cursor.getString(idIdx) else null
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                if (!id.isNullOrBlank() && !name.isNullOrBlank()) {
                    result.add(
                        AutoBackupFileEntry(
                            id = id,
                            displayName = name,
                            lastModifiedMillis = lastMod,
                        ),
                    )
                }
            }
        }
        result
    }.getOrDefault(emptyList())
}
