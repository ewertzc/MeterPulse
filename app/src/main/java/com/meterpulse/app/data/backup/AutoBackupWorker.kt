package com.meterpulse.app.data.backup

import android.content.Context
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meterpulse.app.domain.backup.AutoBackupMode
import com.meterpulse.app.domain.repository.AutoBackupRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class AutoBackupWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val autoBackupRepository: AutoBackupRepository,
    private val localBackupRepository: LocalBackupRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val config = autoBackupRepository.getConfig()
        val treeUriString = config.treeUri
        if (treeUriString.isNullOrBlank() || config.mode == AutoBackupMode.OFF) {
            return Result.success()
        }

        val treeUri = runCatching { Uri.parse(treeUriString) }.getOrElse {
            return Result.success()
        }

        return when (val outcome = localBackupRepository.exportAutoBackupToTree(treeUri, config.retentionCount)) {
            is AutoBackupExecutionResult.Success -> Result.success()
            is AutoBackupExecutionResult.PermissionRevoked -> {
                // Status already persisted as PERMISSION_REVOKED; do NOT retry an unrecoverable revoked URI.
                Result.success()
            }
            is AutoBackupExecutionResult.WriteError -> {
                if (runAttemptCount < MAX_TRANSIENT_RETRIES) {
                    Result.retry()
                } else {
                    Result.success()
                }
            }
        }
    }

    companion object {
        private const val MAX_TRANSIENT_RETRIES = 2
    }
}
