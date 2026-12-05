package com.orchestrator.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.orchestrator.app.data.db.EventDao
import com.orchestrator.app.data.model.SuggestionStatus
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.store.TokenStore
import com.orchestrator.app.di.ApplicationScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

/**
 * Fires for one planned notification. Reads the item fresh from Room (it may have changed or
 * been completed since the alarm was set) and posts it. Suggestions are then marked delivered.
 */
@AndroidEntryPoint
class NotificationAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var poster: NotificationPoster
    @Inject lateinit var index: NotificationIndex
    @Inject lateinit var prefs: AppPrefs
    @Inject lateinit var tokenStore: TokenStore
    @Inject lateinit var eventDao: EventDao
    @Inject lateinit var tasks: TaskRepository
    @Inject lateinit var suggestions: SuggestionRepository
    @Inject lateinit var actions: NotificationActions
    @Inject lateinit var clock: Clock
    @Inject @ApplicationScope lateinit var scope: CoroutineScope

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val key = intent.data?.lastPathSegment ?: return
        val kind = intent.getStringExtra(EXTRA_KIND)?.let { runCatching { NotificationKind.valueOf(it) }.getOrNull() } ?: return
        val itemId = intent.getStringExtra(EXTRA_ITEM_ID) ?: return
        val calendarId = intent.getStringExtra(EXTRA_CALENDAR_ID)
        launchAsync(scope) {
            if (tokenStore.getToken() == null && !tokenStore.isSessionExpired()) return@launchAsync
            index.markFired(key, clock.instant())
            poster.ensureChannels()
            val p = prefs.currentNotificationPrefs()
            when (kind) {
                NotificationKind.EVENT -> if (p.eventReminders && calendarId != null) fireEvent(key, calendarId, itemId)
                NotificationKind.TODO -> if (p.todoReminders) {
                    tasks.observeTask(itemId).first()?.takeIf { !it.isDone }?.let { poster.postTodo(it) }
                }
                NotificationKind.SUGGESTION -> if (p.suggestions) {
                    val s = suggestions.get(itemId)
                    if (s != null && (s.status == SuggestionStatus.PENDING || s.status == SuggestionStatus.SNOOZED)) {
                        poster.postSuggestion(s)
                        if (poster.canPost()) actions.markDelivered(s.id)
                    }
                }
            }
        }
    }

    private suspend fun fireEvent(key: String, calendarId: String, eventId: String) {
        val event = eventDao.observe(calendarId, eventId).first()?.toDomain() ?: return
        if (event.isCancelled || event.isDeclined) return
        // key = event:<cal>:<id>:<startMs>:<minutes>; skip if the event moved since planning.
        val parts = key.split(':')
        val startMs = parts.getOrNull(parts.size - 2)?.toLongOrNull()
        val minutes = parts.lastOrNull()?.toIntOrNull() ?: 0
        if (startMs != null && NotificationPlanner.eventStart(event, ZoneId.systemDefault()).toEpochMilli() != startMs) return
        poster.postEvent(event, minutes)
    }

    companion object {
        const val ACTION_FIRE = "com.orchestrator.app.NOTIFICATION_FIRE"
        const val EXTRA_KIND = "kind"
        const val EXTRA_ITEM_ID = "item_id"
        const val EXTRA_CALENDAR_ID = "calendar_id"
    }
}

/** goAsync + coroutine, finished within the ~10 s broadcast budget. */
internal fun BroadcastReceiver.launchAsync(scope: CoroutineScope, block: suspend () -> Unit) {
    val pending = goAsync()
    scope.launch {
        try {
            withTimeoutOrNull(9_000) { block() }
        } catch (e: Exception) {
            Log.w("NotificationReceiver", "receiver work failed", e)
        } finally {
            pending.finish()
        }
    }
}
