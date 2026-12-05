package com.orchestrator.app.data.store

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalTime
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

data class NotificationPrefs(
    val eventReminders: Boolean = true,
    val todoReminders: Boolean = true,
    /** Reminder time for todos that have a due date but no time. */
    val todoDefaultTime: LocalTime = LocalTime.of(9, 0),
    val suggestions: Boolean = true
)

/** Non-secret app preferences (DataStore). The JWT stays in [TokenStore]. */
@Singleton
class AppPrefs @Inject constructor(@ApplicationContext context: Context) {

    private val store = context.appDataStore

    val notificationPrefs: Flow<NotificationPrefs> = store.data.map { p ->
        NotificationPrefs(
            eventReminders = p[EVENT_REMINDERS] ?: true,
            todoReminders = p[TODO_REMINDERS] ?: true,
            todoDefaultTime = p[TODO_DEFAULT_TIME]?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
                ?: LocalTime.of(9, 0),
            suggestions = p[SUGGESTIONS] ?: true
        )
    }.distinctUntilChanged()

    suspend fun currentNotificationPrefs(): NotificationPrefs = notificationPrefs.first()

    suspend fun setEventReminders(enabled: Boolean) = store.edit { it[EVENT_REMINDERS] = enabled }
    suspend fun setTodoReminders(enabled: Boolean) = store.edit { it[TODO_REMINDERS] = enabled }
    suspend fun setTodoDefaultTime(time: LocalTime) = store.edit { it[TODO_DEFAULT_TIME] = time.toString() }
    suspend fun setSuggestions(enabled: Boolean) = store.edit { it[SUGGESTIONS] = enabled }

    /** Username of the signed-in user (shown in Settings). */
    val username: Flow<String?> = store.data.map { it[USERNAME] }.distinctUntilChanged()
    suspend fun setUsername(name: String?) = store.edit {
        if (name == null) it.remove(USERNAME) else it[USERNAME] = name
    }

    /** Last successful full sync. */
    val lastSyncAt: Flow<Instant?> = store.data.map { p -> p[LAST_SYNC_MS]?.let(Instant::ofEpochMilli) }
        .distinctUntilChanged()
    suspend fun setLastSyncAt(instant: Instant) = store.edit { it[LAST_SYNC_MS] = instant.toEpochMilli() }

    suspend fun clearSession() = store.edit {
        it.remove(USERNAME)
        it.remove(LAST_SYNC_MS)
    }

    private companion object {
        val EVENT_REMINDERS = booleanPreferencesKey("notif_event_reminders")
        val TODO_REMINDERS = booleanPreferencesKey("notif_todo_reminders")
        val TODO_DEFAULT_TIME = stringPreferencesKey("notif_todo_default_time")
        val SUGGESTIONS = booleanPreferencesKey("notif_suggestions")
        val USERNAME = stringPreferencesKey("username")
        val LAST_SYNC_MS = longPreferencesKey("last_sync_ms")
    }
}
