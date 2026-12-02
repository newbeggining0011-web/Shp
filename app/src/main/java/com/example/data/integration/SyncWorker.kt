package com.example.data.integration

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.ShopManagerApp
import java.util.concurrent.TimeUnit

/**
 * Background WorkManager worker with network constraint and exponential backoff
 * to synchronize queued customer statements to Google Sheets whenever internet returns.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? ShopManagerApp)?.container ?: return Result.failure()
        return try {
            container.sheetSyncService.processPendingOutbox()
            val remainingTransient = container.database.syncDao()
                .getEligibleOutboxItems(Long.MAX_VALUE)
                .any { it.syncStatus == "FAILED_TRANSIENT" }
            if (remainingTransient) Result.retry() else Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_SYNC_WORK = "shop_manager_sheets_sync"

        fun enqueueWhenConnected(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_SYNC_WORK,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
