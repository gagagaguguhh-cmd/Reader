package com.example.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object UpdateCheckScheduler {
    private const val UNIQUE_WORK_NAME = "shinigami_periodic_update_check"

    fun scheduleOrCancel(context: Context, intervalHours: Int) {
        val wm = WorkManager.getInstance(context.applicationContext)
        if (intervalHours <= 0) {
            wm.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val safeHours = intervalHours.coerceAtLeast(6).toLong()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(safeHours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setInitialDelay(safeHours, TimeUnit.HOURS)
            .build()

        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}
