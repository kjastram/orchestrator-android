package com.orchestrator.app.worker

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.orchestrator.app.R
import com.orchestrator.app.data.api.ApiError
import com.orchestrator.app.data.sync.SyncManager
import com.orchestrator.app.notification.NotificationPoster
import com.orchestrator.app.notification.NotificationScheduler
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

/**
 * Background sync (no FCM on /e/OS): pulls everything through [SyncManager.syncAll], then
 * re-plans the local notification alarms. Runs every 15 min, once when the app goes to the
 * background, and after boot / app update / time changes.
 */
@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val syncManager: SyncManager,
    private val scheduler: NotificationScheduler
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val report = syncManager.syncAll()
        // Alarms from whatever is cached, even if part of the sync failed.
        scheduler.reschedule()
        if (report.ok) return Result.success()
        Log.w(TAG, "sync incomplete: ${report.failures.keys}")
        val retryable = report.failures.values.any { it is ApiError.Network || (it is ApiError.Http && it.retryable) }
        return if (retryable && runAttemptCount < 3) Result.retry() else Result.success()
    }

    /** Only used for expedited runs on Android < 12, which need a foreground notification. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, NotificationPoster.CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Syncing")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
        return ForegroundInfo(FOREGROUND_ID, n)
    }

    private companion object {
        const val TAG = "SyncWorker"
        const val FOREGROUND_ID = 0x5e1c
    }
}

object SyncScheduler {
    const val PERIODIC_NAME = "sync-periodic"
    const val ONE_SHOT_NAME = "sync-now"

    private val networkConstraint = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Every 15 min while there is a network. UPDATE keeps the timing, applies new settings. */
    fun enqueuePeriodic(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(networkConstraint)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(PERIODIC_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }

    /** One expedited sync now (falls back to normal work when out of expedited quota). */
    fun syncNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(networkConstraint)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        runCatching {
            WorkManager.getInstance(context)
                .enqueueUniqueWork(ONE_SHOT_NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }

    /** Runs [syncNow] whenever the last visible activity stops (app goes to the background). */
    fun syncWhenBackgrounded(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) {
                started++
            }
            override fun onActivityStopped(activity: Activity) {
                started = (started - 1).coerceAtLeast(0)
                if (started == 0 && !activity.isChangingConfigurations) syncNow(app)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }
}
