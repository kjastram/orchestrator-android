package com.orchestrator.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object TelemetryScheduler {

    private const val WORK_NAME = "device_telemetry"

    fun enqueue(context: Context) {
        // No network constraint: battery and steps must be sampled offline too. Rows wait in
        // the buffer and a failed upload is retried with backoff.
        val constraints = Constraints.Builder().build()

        val request = PeriodicWorkRequestBuilder<TelemetryWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            // UPDATE keeps the existing schedule's timing but applies new constraints/settings
            // shipped in an app update (KEEP silently kept the old request forever).
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
