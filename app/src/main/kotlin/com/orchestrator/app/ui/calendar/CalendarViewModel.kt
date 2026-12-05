package com.orchestrator.app.ui.calendar

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.model.CalendarError
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.EventDraft
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.sync.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject

/** Days whose events and todos are loaded (inclusive). */
@Immutable
data class DateWindow(val from: LocalDate, val to: LocalDate) {
    fun contains(d: LocalDate) = !d.isBefore(from) && !d.isAfter(to)
    fun covers(a: LocalDate, b: LocalDate) = contains(a) && contains(b)

    companion object {
        fun around(a: LocalDate, b: LocalDate, margin: Long) = DateWindow(a.minusDays(margin), b.plusDays(margin))
    }
}

@Immutable
data class CalendarBanner(val title: String, val message: String, val reauth: Boolean)

@Immutable
data class CalendarUiState(
    val mode: CalendarViewMode = CalendarViewMode.MONTH,
    val selectedDate: LocalDate = LocalDate.now(),
    val showTodos: Boolean = true,
    /** True until the cache has answered once (skeletons). */
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val banner: CalendarBanner? = null,
    val calendars: List<UserCalendar> = emptyList()
) {
    val writableCalendars: List<UserCalendar> get() = calendars.filter { it.writable }
    fun calendar(id: String): UserCalendar? = calendars.firstOrNull { it.id == id }
}

/** Loaded window and its day buckets. Read per day: `days[date]`. */
@Immutable
data class CalendarData(
    val window: DateWindow,
    val days: Map<LocalDate, DayItems>
) {
    operator fun get(date: LocalDate): DayItems = days[date] ?: DayItems(date)
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class CalendarViewModel @Inject constructor(
    private val calendarRepository: CalendarRepository,
    private val taskRepository: TaskRepository,
    private val syncManager: SyncManager,
    sessionEvents: SessionEvents,
    private val clock: Clock,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val today: LocalDate get() = LocalDate.now(clock.withZone(zone))

    private val mode = MutableStateFlow(
        savedState.get<String>(KEY_MODE)?.let { runCatching { CalendarViewMode.valueOf(it) }.getOrNull() }
            ?: CalendarViewMode.MONTH
    )
    private val selected = MutableStateFlow(today)
    private val showTodos = MutableStateFlow(savedState.get<Boolean>(KEY_TODOS) ?: true)
    private val refreshing = MutableStateFlow(false)
    private val calendarErrors = MutableStateFlow<List<CalendarError>>(emptyList())
    private val window = MutableStateFlow(DateWindow.around(today, today, WINDOW_MARGIN))
    private val firstLoadDone = MutableStateFlow(false)

    /** Optimistic writes shown until the cache has the server's answer. */
    private val pendingCreates = MutableStateFlow<List<CalendarEvent>>(emptyList())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val calendars = calendarRepository.calendars
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val roomEvents: Flow<List<CalendarEvent>> = window.flatMapLatest { w ->
        calendarRepository.events(TimeRange.ofDays(w.from, w.to, zone))
    }

    private val roomTodos = combine(window, showTodos) { w, show -> w to show }
        .flatMapLatest { (w, show) ->
            if (show) taskRepository.tasksDueBetween(w.from, w.to) else flowOf(emptyList())
        }

    val data: StateFlow<CalendarData> = combine(roomEvents, pendingCreates, roomTodos, window) { events, pending, todos, w ->
        firstLoadDone.value = true
        CalendarData(w, DayMapper.map(events + pending, todos, w.from, w.to, zone))
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        CalendarData(window.value, emptyMap())
    )

    private val banner = combine(sessionEvents.googleReauthRequired, calendarErrors, calendars) { reauth, errors, cals ->
        when {
            reauth.isNotEmpty() -> CalendarBanner(
                title = "Google needs reconnecting",
                message = "Kyle: rerun backend/scripts/google_connect.py on the server to sign in again. " +
                    "Events shown may be out of date.",
                reauth = true
            )
            errors.isNotEmpty() -> {
                val names = errors.map { e -> cals.firstOrNull { it.id == e.calendarId }?.name ?: "A calendar" }.distinct()
                CalendarBanner(
                    title = if (names.size == 1) "${names[0]} didn't load" else "${names.size} calendars didn't load",
                    message = errors.first().message,
                    reauth = false
                )
            }
            else -> null
        }
    }

    private val base = combine(mode, selected, showTodos, refreshing, firstLoadDone) { m, s, t, r, loaded ->
        CalendarUiState(mode = m, selectedDate = s, showTodos = t, refreshing = r, loading = !loaded)
    }

    val state: StateFlow<CalendarUiState> = combine(base, banner, calendars) { b, bn, cals ->
        b.copy(banner = bn, calendars = cals)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalendarUiState(mode = mode.value, showTodos = showTodos.value))

    init {
        // Refresh from the server whenever the loaded window moves (debounced while paging fast).
        viewModelScope.launch {
            window.debounce(250).distinctUntilChanged().collect { w -> refreshWindow(w) }
        }
    }

    private suspend fun refreshWindow(w: DateWindow) {
        calendarRepository.refreshEvents(TimeRange.ofDays(w.from, w.to, zone))
            .onSuccess { calendarErrors.value = it }
    }

    // ---- User actions ----

    fun setMode(m: CalendarViewMode) {
        mode.value = m
        savedState[KEY_MODE] = m.name
    }

    fun select(date: LocalDate) {
        selected.value = date
    }

    fun goToToday() {
        selected.value = today
    }

    fun setShowTodos(show: Boolean) {
        showTodos.value = show
        savedState[KEY_TODOS] = show
    }

    /** Screens report what is on screen; the loaded window moves when it gets close to an edge. */
    fun onVisibleRange(from: LocalDate, to: LocalDate) {
        val w = window.value
        val edge = EDGE_MARGIN
        if (!w.covers(from.minusDays(edge), to.plusDays(edge))) {
            window.value = DateWindow.around(from, to, WINDOW_MARGIN)
        }
    }

    fun refresh() {
        if (refreshing.value) return
        viewModelScope.launch {
            refreshing.value = true
            val report = syncManager.syncAll()
            refreshWindow(window.value)
            refreshing.value = false
            report.firstError?.let { _messages.send("Couldn't refresh: ${it.message ?: "network error"}") }
        }
    }

    fun setTodoDone(taskId: String, done: Boolean) {
        viewModelScope.launch { taskRepository.setCompleted(taskId, done) }
    }

    /** Optimistic create: the event shows at once, the server call runs in the background. */
    fun createEvent(draft: EventDraft) {
        val tempId = "pending-" + UUID.randomUUID()
        val color = calendars.value.firstOrNull { it.id == draft.calendarId }?.color ?: 0xFF4285F4.toInt()
        val optimistic = draft.toOptimisticEvent(tempId, color, zone)
        pendingCreates.update { it + optimistic }
        viewModelScope.launch {
            calendarRepository.createEvent(draft)
                .onFailure { _messages.send("Couldn't save \"${draft.title}\": ${it.message ?: "error"}") }
            pendingCreates.update { list -> list.filterNot { it.id == tempId } }
        }
    }

    private companion object {
        const val KEY_MODE = "mode"
        const val KEY_TODOS = "showTodos"
        const val WINDOW_MARGIN = 45L
        const val EDGE_MARGIN = 7L
    }
}

/** Placeholder event built from a draft for optimistic display. */
internal fun EventDraft.toOptimisticEvent(id: String, color: Int, zone: ZoneId): CalendarEvent {
    val s = if (allDay) (startDate ?: LocalDate.now()).atStartOfDay(zone).toInstant() else start!!
    val e = if (allDay) (endDateExclusive ?: (startDate ?: LocalDate.now()).plusDays(1)).atStartOfDay(zone).toInstant()
    else end ?: s.plus(1, ChronoUnit.HOURS)
    return CalendarEvent(
        id = id, calendarId = calendarId, title = title, description = description, location = location,
        allDay = allDay, start = s, end = e, startDate = if (allDay) startDate else null,
        endDateExclusive = if (allDay) endDateExclusive ?: startDate?.plusDays(1) else null,
        color = color, status = "confirmed", responseStatus = null, recurring = false, htmlLink = null,
        meetLink = null, reminders = reminders.orEmpty(), taskId = taskId, updated = null
    )
}

/** Ids of events created optimistically; detail can't open them yet. */
internal val CalendarEvent.isPending: Boolean get() = id.startsWith("pending-")
