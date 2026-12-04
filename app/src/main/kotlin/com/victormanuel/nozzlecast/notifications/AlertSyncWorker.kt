package com.victormanuel.nozzlecast.notifications

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.victormanuel.nozzlecast.NozzleCastApplication
import java.util.concurrent.TimeUnit

class AlertSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NozzleCastApplication ?: return Result.success()
        app.bambuddyConfigStore.load()
        app.relayConfigStore.load()
        if (!app.bambuddyConfigStore.state.value.isConfigured) {
            return Result.success()
        }
        app.appStore.checkAlertsNow(notify = true)
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "nozzlecast_alert_sync"

        fun scheduleOrCancel(
            context: Context,
            enabled: Boolean,
        ) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            if (!enabled) {
                workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
                return
            }

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<AlertSyncWorker>(15, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()

            workManager.enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
