package com.orchestrator.app.notification

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

private val Context.notificationStore: DataStore<Preferences> by preferencesDataStore(name = "notification_index")

/**
 * Small persistent bookkeeping for [NotificationScheduler]: which alarm keys are set (so removed
 * items get cancelled after a restart), which already fired (never fire twice), and local todo
 * snoozes. Entries are `key|epochMs`.
 */
@Singleton
class NotificationIndex @Inject constructor(@ApplicationContext context: Context) {

    private val store = context.notificationStore

    data class State(
        val scheduled: Set<String> = emptySet(),
        val fired: Map<String, Instant> = emptyMap(),
        val todoSnoozes: Map<String, Instant> = emptyMap()
    )

    suspend fun read(): State {
        val p = store.data.first()
        return State(
            scheduled = p[SCHEDULED].orEmpty(),
            fired = decode(p[FIRED]),
            todoSnoozes = decode(p[TODO_SNOOZES])
        )
    }

    suspend fun setScheduled(keys: Set<String>) {
        store.edit { it[SCHEDULED] = keys }
    }

    /** Records that [key] fired; drops records older than [keep]. */
    suspend fun markFired(key: String, now: Instant, keep: Duration = Duration.ofDays(3)) {
        store.edit { p ->
            val map = decode(p[FIRED]).filterValues { it.isAfter(now.minus(keep)) } + (key to now)
            p[FIRED] = encode(map)
        }
    }

    suspend fun snoozeTodo(taskId: String, until: Instant) {
        store.edit { p -> p[TODO_SNOOZES] = encode(decode(p[TODO_SNOOZES]) + (taskId to until)) }
    }

    /** Drops snoozes that are long past. */
    suspend fun pruneSnoozes(now: Instant) {
        store.edit { p ->
            p[TODO_SNOOZES] = encode(decode(p[TODO_SNOOZES]).filterValues { it.isAfter(now.minus(Duration.ofHours(1))) })
        }
    }

    /** Whether the polite notification-permission sheet was already shown. */
    suspend fun permissionAsked(): Boolean = store.data.first()[PERMISSION_ASKED] == true
    suspend fun setPermissionAsked() {
        store.edit { it[PERMISSION_ASKED] = true }
    }

    private fun decode(set: Set<String>?): Map<String, Instant> = set.orEmpty().mapNotNull { entry ->
        val i = entry.lastIndexOf('|')
        if (i <= 0) null else entry.substring(i + 1).toLongOrNull()?.let { entry.substring(0, i) to Instant.ofEpochMilli(it) }
    }.toMap()

    private fun encode(map: Map<String, Instant>): Set<String> =
        map.entries.mapTo(HashSet()) { (k, v) -> "$k|${v.toEpochMilli()}" }

    private companion object {
        val SCHEDULED = stringSetPreferencesKey("scheduled")
        val FIRED = stringSetPreferencesKey("fired")
        val TODO_SNOOZES = stringSetPreferencesKey("todo_snoozes")
        val PERMISSION_ASKED = booleanPreferencesKey("permission_asked")
    }
}
