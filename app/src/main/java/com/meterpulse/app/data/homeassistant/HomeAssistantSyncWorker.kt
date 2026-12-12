package com.meterpulse.app.data.homeassistant

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.meterpulse.app.domain.homeassistant.HaSyncErrorCode
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class HomeAssistantSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val syncRepository: HomeAssistantSyncRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return when (val outcome = syncRepository.syncNow(requireEnabled = true)) {
            is HaSyncExecutionResult.Success -> Result.success()
            is HaSyncExecutionResult.Failure -> when (outcome.errorCode) {
                HaSyncErrorCode.TIMEOUT,
                HaSyncErrorCode.UNREACHABLE,
                -> Result.retry()

                else -> Result.success()
            }
        }
    }
}
