package com.example.data.backup

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.ShopManagerApp
import java.util.concurrent.TimeUnit

/**
 * Scheduled daily automatic local encrypted backup via WorkManager.
 */
class BackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as? ShopManagerApp)?.container ?: return Result.failure()
        return try {
            val db = container.database
            val settings = db.settingsDao().getSettingsOnce()
            val config = container.authRepo.parseBackupConfig(settings)
            if (!config.dailyEnabled) return Result.success()

            // For unattended automatic local backups, derive a Keystore-sealed local backup key
            val autoKeyBytes = container.securePrefs.getOrCreateDbPassphrase()
            val autoPassChars = autoKeyBytes.joinToString("") { "%02x".format(it) }.toCharArray()
            container.backupManager.createVerifiedBackup(
                passphrase = autoPassChars,
                backupType = "AUTO_DAILY",
                retentionConfig = config,
                verifyAgainstStoredHash = false
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "shop_manager_daily_backup"

        fun scheduleDaily(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
