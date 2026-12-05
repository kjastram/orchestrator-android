package com.orchestrator.app.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.orchestrator.app.data.db.CalendarDao
import com.orchestrator.app.data.db.EventDao
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.store.TokenStore
import com.orchestrator.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Turns the Room cache into AlarmManager alarms for the next 48 h ([NotificationPlanner]).
 * Idempotent: every alarm's PendingIntent is keyed by a data URI built from the plan key, and
 * keys set last time but missing now are cancelled. Called after every sync, on boot / time
 * changes, and (while the process lives) whenever tasks, events, suggestions or prefs change.
 */
@Singleton
class NotificationScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val prefs: AppPrefs,
    private val tokenStore: TokenStore,
    private val calendarDao: CalendarDao,
    private val eventDao: EventDao,
    private val tasks: TaskRepository,
    private val suggestions: SuggestionRepository,
    private val index: NotificationIndex,
    private val poster: NotificationPoster,
    private val clock: Clock
) {
    private val mutex = Mutex()
    private val alarms get() = context.getSystemService(AlarmManager::class.java)
    private var started = false

    /** Reschedule whenever local data or notification settings change (in-process only). */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        val now = clock.instant()
        combine(
            prefs.notificationPrefs,
            tasks.allTasks,
            suggestions.open,
            calendarDao.observeAll(),
            eventDao.observeRange(now.minus(Duration.ofDays(1)).toEpochMilli(), now.plus(Duration.ofDays(31)).toEpochMilli())
        ) { _, _, _, _, _ -> Unit }
            .debounce(1_000)
            .onEach { reschedule() }
            .launchIn(scope)
    }

    suspend fun reschedule() = mutex.withLock {
        runCatching { doReschedule() }.onFailure { Log.w(TAG, "reschedule failed", it) }
    }

    private suspend fun doReschedule() {
        val previous = index.read()
        // Signed out on purpose: nothing to remind about. An expired session keeps reminding
        // from the cache until the user signs in again.
        if (tokenStore.getToken() == null && !tokenStore.isSessionExpired()) {
            previous.scheduled.forEach(::cancelAlarm)
            index.setScheduled(emptySet())
            poster.cancelAll()
            return
        }
        val now = clock.instant()
        val zone = ZoneId.systemDefault()
        index.pruneSnoozes(now)
        val state = index.read()
        val notificationPrefs = prefs.currentNotificationPrefs()
        val calendars = calendarDao.getAll()
        val events = eventDao.getRange(
            now.minus(Duration.ofDays(2)).toEpochMilli(),
            now.plus(NotificationPlanner.EVENT_LOOKAHEAD).toEpochMilli()
        ).map { it.toDomain() }
        val taskList = tasks.allTasks.first()
        val suggestionList = suggestions.open.first()

        val plan = NotificationPlanner.plan(
            now = now,
            zone = zone,
            prefs = notificationPrefs,
            events = events,
            visibleCalendarIds = calendars.filter { it.visible }.mapTo(HashSet()) { it.id },
            tasks = taskList,
            suggestions = suggestionList,
            todoSnoozes = state.todoSnoozes,
            fired = state.fired.keys
        )
        val keys = plan.mapTo(LinkedHashSet()) { it.key }
        (state.scheduled - keys).forEach(::cancelAlarm)
        plan.forEach { setAlarm(it, now) }
        index.setScheduled(keys)

        // Posted notifications for things that are no longer relevant (done in the app, accepted
        // on another device, setting switched off) are removed.
        poster.removeStale(
            openTaskIds = if (notificationPrefs.todoReminders) taskList.filterNot { it.isDone }.mapTo(HashSet()) { it.id } else emptySet(),
            openSuggestionIds = if (notificationPrefs.suggestions) suggestionList.mapTo(HashSet()) { it.id } else emptySet(),
            eventsEnabled = notificationPrefs.eventReminders
        )
        Log.d(TAG, "scheduled ${plan.size} notifications (exact=${canScheduleExact()})")
    }

    fun canScheduleExact(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    private fun setAlarm(p: PlannedNotification, now: Instant) {
        val at = maxOf(p.fireAt.toEpochMilli(), now.toEpochMilli() + 1_000)
        val pi = PendingIntent.getBroadcast(
            context, p.key.hashCode(), alarmIntent(p.key).apply {
                putExtra(NotificationAlarmReceiver.EXTRA_KIND, p.kind.name)
                putExtra(NotificationAlarmReceiver.EXTRA_ITEM_ID, p.itemId)
                putExtra(NotificationAlarmReceiver.EXTRA_CALENDAR_ID, p.calendarId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            if (canScheduleExact()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (e: SecurityException) {
            // Exact-alarm access revoked between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun cancelAlarm(key: String) {
        val pi = PendingIntent.getBroadcast(
            context, key.hashCode(), alarmIntent(key),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        ) ?: return
        alarms.cancel(pi)
        pi.cancel()
    }

    /** The data URI makes each alarm's PendingIntent unique even if two keys share a hash. */
    private fun alarmIntent(key: String) = Intent(context, NotificationAlarmReceiver::class.java)
        .setAction(NotificationAlarmReceiver.ACTION_FIRE)
        .setData(Uri.Builder().scheme("orchestrator-alarm").authority("fire").appendPath(key).build())

    private companion object {
        const val TAG = "NotificationScheduler"
    }
}
