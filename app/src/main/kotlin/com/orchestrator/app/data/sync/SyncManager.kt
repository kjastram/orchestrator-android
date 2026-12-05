package com.orchestrator.app.data.sync

import com.orchestrator.app.data.model.CalendarError
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.repository.AccountRepository
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.CategoryRepository
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.store.TokenStore
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class SyncReport(
    /** Failures per part ("tasks", "calendars", ...). Empty = everything synced. */
    val failures: Map<String, Throwable> = emptyMap(),
    val calendarErrors: List<CalendarError> = emptyList()
) {
    val ok: Boolean get() = failures.isEmpty()
    val firstError: Throwable? get() = failures.values.firstOrNull()
}

/**
 * One entry point for "bring everything up to date": used by pull-to-refresh, app start and
 * the periodic SyncWorker. Sends queued task writes first, then refreshes every cache.
 */
@Singleton
class SyncManager @Inject constructor(
    private val outbox: OutboxScheduler,
    private val tasks: TaskRepository,
    private val categories: CategoryRepository,
    private val calendars: CalendarRepository,
    private val suggestions: SuggestionRepository,
    private val accounts: AccountRepository,
    private val prefs: AppPrefs,
    private val tokenStore: TokenStore,
    private val clock: Clock
) {
    private val mutex = Mutex()
    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    /** Event window cached by [syncAll]: 2 weeks back, ~2 months ahead. */
    fun defaultEventRange(today: LocalDate = LocalDate.now(clock)): TimeRange =
        TimeRange.ofDays(today.minusDays(PAST_DAYS), today.plusDays(FUTURE_DAYS))

    suspend fun syncAll(): SyncReport {
        if (tokenStore.getToken() == null) return SyncReport()
        return mutex.withLock {
            _isSyncing.value = true
            try {
                doSync()
            } finally {
                _isSyncing.value = false
            }
        }
    }

    private suspend fun doSync(): SyncReport {
        val failures = java.util.concurrent.ConcurrentHashMap<String, Throwable>()
        var calendarErrors = emptyList<CalendarError>()

        when (val flush = outbox.flushAndSchedule()) {
            is FlushResult.Retry -> failures["outbox"] = flush.error
            else -> Unit
        }
        coroutineScope {
            launch { categories.refresh().onFailure { failures["categories"] = it } }
            launch { tasks.refresh().onFailure { failures["tasks"] = it } }
            launch { suggestions.refresh().onFailure { failures["suggestions"] = it } }
            launch { accounts.refresh().onFailure { failures["accounts"] = it } }
            launch {
                calendars.refreshCalendars()
                    .onFailure { failures["calendars"] = it }
                    .onSuccess {
                        calendars.refreshEvents(defaultEventRange())
                            .onSuccess { calendarErrors = it }
                            .onFailure { failures["events"] = it }
                    }
            }
        }
        if (failures.isEmpty()) prefs.setLastSyncAt(clock.instant())
        return SyncReport(failures.toMap(), calendarErrors)
    }

    private companion object {
        const val PAST_DAYS = 14L
        const val FUTURE_DAYS = 62L
    }
}
