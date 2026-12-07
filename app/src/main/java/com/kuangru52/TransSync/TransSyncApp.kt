package com.kuangru52.transsync

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Application initialization and constrained background torrent monitoring. */
class TransSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsManager.applySettingsOnAppStart(this)
        setupBackgroundWorker()
    }

    private fun setupBackgroundWorker() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val workRequest = PeriodicWorkRequestBuilder<TorrentCheckWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()

        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            "TorrentCheckWork",
            ExistingPeriodicWorkPolicy.UPDATE,
            workRequest,
        )
    }
}
