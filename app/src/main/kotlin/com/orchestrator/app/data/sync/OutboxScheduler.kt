package com.orchestrator.app.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.orchestrator.app.di.ApplicationScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Flushes the task outbox right away in-process. When that fails because we're offline (or the
 * server errors) it hands off to [OutboxFlushWorker], which waits for a network and backs off.
 */
@Singleton
class OutboxScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val outbox: TaskOutbox
) : FlushRequester {

    private var waitingJob: Job? = null

    override fun requestFlush() {
        scope.launch { flushAndSchedule() }
    }

    suspend fun flushAndSchedule(): FlushResult {
        val result = outbox.flush()
        when (result) {
            is FlushResult.Waiting -> {
                waitingJob?.cancel()
                waitingJob = scope.launch {
                    delay((result.atMs - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                    flushAndSchedule()
                }
                // Backup in case the process dies inside the undo window.
                enqueueWorker(initialDelayMs = result.atMs - System.currentTimeMillis() + 1_000)
            }
            is FlushResult.Retry -> enqueueWorker(initialDelayMs = 0)
            FlushResult.Done, FlushResult.Unauthorized -> Unit
        }
        return result
    }

    private fun enqueueWorker(initialDelayMs: Long) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<OutboxFlushWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInitialDelay(initialDelayMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }.onFailure { Log.w(TAG, "Could not enqueue outbox worker", it) }
    }

    companion object {
        const val WORK_NAME = "task-outbox-flush"
        private const val TAG = "OutboxScheduler"
    }
}

@HiltWorker
class OutboxFlushWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val outbox: TaskOutbox
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = when (outbox.flush()) {
        FlushResult.Done, FlushResult.Unauthorized -> Result.success()
        is FlushResult.Waiting -> Result.retry()
        is FlushResult.Retry -> if (runAttemptCount < 20) Result.retry() else Result.failure()
    }
}
