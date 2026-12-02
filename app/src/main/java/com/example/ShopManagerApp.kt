package com.example

import android.app.Application
import androidx.work.Configuration
import com.example.data.backup.BackupWorker
import com.example.data.integration.SyncWorker

class ShopManagerApp : Application(), Configuration.Provider {
    lateinit var container: AppContainer
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        runCatching { BackupWorker.scheduleDaily(this) }
        runCatching { SyncWorker.enqueueWhenConnected(this) }
    }
}
