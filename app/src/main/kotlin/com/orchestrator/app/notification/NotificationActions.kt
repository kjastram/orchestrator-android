package com.orchestrator.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.orchestrator.app.data.api.ApiError
import com.orchestrator.app.data.api.toApiError
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.sync.OutboxScheduler
import com.orchestrator.app.di.ApplicationScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the notification buttons do. Online calls that fail because the phone is offline (or the
 * server hiccups) are queued as [NotificationActionWorker] jobs that wait for a network.
 */
@Singleton
class NotificationActions @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tasks: TaskRepository,
    private val outbox: OutboxScheduler,
    private val suggestions: SuggestionRepository,
    private val calendars: CalendarRepository,
    private val index: NotificationIndex,
    private val scheduler: NotificationScheduler,
    private val poster: NotificationPoster,
    private val clock: Clock
) {

    /** Todo "Done": offline-first through the task outbox (retried in the background). */
    suspend fun completeTodo(taskId: String) {
        poster.cancel(NotificationKind.TODO, taskId)
        tasks.setCompleted(taskId, true)
        outbox.flushAndSchedule()
    }

    /** Todo "Snooze 1h": local only, the todo itself is unchanged. */
    suspend fun snoozeTodo(taskId: String, minutes: Long = 60) {
        poster.cancel(NotificationKind.TODO, taskId)
        index.snoozeTodo(taskId, clock.instant().plus(Duration.ofMinutes(minutes)))
        scheduler.reschedule()
    }

    /**
     * Suggestion "Schedule": accepts on the backend (creates the calendar event), then shows
     * "Scheduled for 2:00 PM" briefly. [fromWorker] = retry run, no interim status.
     * Returns true when the caller should retry later.
     */
    suspend fun acceptSuggestion(id: String, fromWorker: Boolean = false): Boolean {
        val title = suggestions.get(id)?.taskTitle ?: "Todo"
        if (!fromWorker) poster.showSuggestionStatus(id, title, "Scheduling…", timeoutMs = null, progress = true)
        return suggestions.accept(id).fold(
            onSuccess = { s ->
                poster.showSuggestionStatus(id, title, scheduledLabel(s))
                refreshSlotDay(s)
                scheduler.reschedule()
                false
            },
            onFailure = { e ->
                if (e.toApiError().retryable()) {
                    if (!fromWorker) {
                        enqueue(OP_ACCEPT, id)
                        poster.showSuggestionStatus(id, title, "Offline. Will schedule when you're back online.", timeoutMs = 8_000)
                    }
                    true
                } else {
                    poster.showSuggestionStatus(id, title, "Couldn't schedule: ${e.toApiError().message}", timeoutMs = null)
                    false
                }
            }
        )
    }

    suspend fun snoozeSuggestion(id: String, minutes: Int = 60, fromWorker: Boolean = false): Boolean {
        poster.cancel(NotificationKind.SUGGESTION, id)
        return online(OP_SNOOZE, id, fromWorker, minutes) { suggestions.snooze(id, minutes) }
    }

    suspend fun dismissSuggestion(id: String, fromWorker: Boolean = false): Boolean {
        poster.cancel(NotificationKind.SUGGESTION, id)
        return online(OP_DISMISS, id, fromWorker) { suggestions.dismiss(id) }
    }

    suspend fun markDelivered(id: String, fromWorker: Boolean = false): Boolean =
        online(OP_DELIVERED, id, fromWorker) { suggestions.markDelivered(id) }

    private suspend fun online(
        op: String,
        id: String,
        fromWorker: Boolean,
        minutes: Int = 60,
        call: suspend () -> Result<Suggestion>
    ): Boolean = call().fold(
        onSuccess = { scheduler.reschedule(); false },
        onFailure = { e ->
            val retry = e.toApiError().retryable()
            if (retry && !fromWorker) enqueue(op, id, minutes)
            retry
        }
    )

    private suspend fun refreshSlotDay(s: Suggestion) {
        val start = s.slotStart ?: return
        val day = LocalDate.ofInstant(start, ZoneId.systemDefault())
        calendars.refreshEvents(TimeRange.ofDays(day, day))
    }

    private fun scheduledLabel(s: Suggestion): String =
        s.slotStart?.let { "Scheduled for " + poster.slotLabel(it, null) } ?: "Scheduled"

    private fun enqueue(op: String, id: String, minutes: Int = 60) {
        val request = OneTimeWorkRequestBuilder<NotificationActionWorker>()
            .setInputData(workDataOf(KEY_OP to op, KEY_ID to id, KEY_MINUTES to minutes))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("notif-$op-$id", ExistingWorkPolicy.REPLACE, request)
    }

    private fun ApiError.retryable(): Boolean = this is ApiError.Network || (this is ApiError.Http && retryable)

    companion object {
        const val OP_ACCEPT = "accept"
        const val OP_SNOOZE = "snooze"
        const val OP_DISMISS = "dismiss"
        const val OP_DELIVERED = "delivered"
        const val KEY_OP = "op"
        const val KEY_ID = "id"
        const val KEY_MINUTES = "minutes"
    }
}

/** Retries a queued suggestion action once the phone is online. */
@HiltWorker
class NotificationActionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val actions: NotificationActions
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(NotificationActions.KEY_ID) ?: return Result.failure()
        val retry = when (inputData.getString(NotificationActions.KEY_OP)) {
            NotificationActions.OP_ACCEPT -> actions.acceptSuggestion(id, fromWorker = true)
            NotificationActions.OP_SNOOZE ->
                actions.snoozeSuggestion(id, inputData.getInt(NotificationActions.KEY_MINUTES, 60), fromWorker = true)
            NotificationActions.OP_DISMISS -> actions.dismissSuggestion(id, fromWorker = true)
            NotificationActions.OP_DELIVERED -> actions.markDelivered(id, fromWorker = true)
            else -> false
        }
        return when {
            !retry -> Result.success()
            runAttemptCount < 10 -> Result.retry()
            else -> Result.failure()
        }
    }
}

/** Buttons on notifications (Done, Snooze, Schedule, Dismiss). */
@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {

    @Inject lateinit var actions: NotificationActions
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        launchAsync(scope) {
            when (intent.action) {
                ACTION_TODO_DONE -> actions.completeTodo(id)
                ACTION_TODO_SNOOZE -> actions.snoozeTodo(id)
                ACTION_SUGGESTION_ACCEPT -> actions.acceptSuggestion(id)
                ACTION_SUGGESTION_SNOOZE -> actions.snoozeSuggestion(id)
                ACTION_SUGGESTION_DISMISS -> actions.dismissSuggestion(id)
            }
        }
    }

    companion object {
        const val ACTION_TODO_DONE = "com.orchestrator.app.TODO_DONE"
        const val ACTION_TODO_SNOOZE = "com.orchestrator.app.TODO_SNOOZE"
        const val ACTION_SUGGESTION_ACCEPT = "com.orchestrator.app.SUGGESTION_ACCEPT"
        const val ACTION_SUGGESTION_SNOOZE = "com.orchestrator.app.SUGGESTION_SNOOZE"
        const val ACTION_SUGGESTION_DISMISS = "com.orchestrator.app.SUGGESTION_DISMISS"
        const val EXTRA_ID = "id"
    }
}
