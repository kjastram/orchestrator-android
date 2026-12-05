package com.orchestrator.app.ui.suggestions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.api.toApiError
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.SuggestionRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.notification.NotificationKind
import com.orchestrator.app.notification.NotificationPoster
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

/** What the user picked on the screen (null = the suggestion's own slot / primary calendar). */
data class SlotChoice(val start: Instant? = null, val calendarId: String? = null)

data class SuggestionUiState(
    val loading: Boolean = true,
    val suggestion: Suggestion? = null,
    val task: Task? = null,
    /** Start/end that Schedule will use. */
    val start: Instant? = null,
    val end: Instant? = null,
    /** Start differs from the suggested slot. */
    val customTime: Boolean = false,
    val writableCalendars: List<UserCalendar> = emptyList(),
    val calendar: UserCalendar? = null,
    /** Events on the slot's day (visible calendars), for the mini timeline. */
    val dayEvents: List<CalendarEvent> = emptyList(),
    val busy: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SuggestionViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val suggestions: SuggestionRepository,
    private val tasks: TaskRepository,
    private val calendars: CalendarRepository,
    private val poster: NotificationPoster,
    private val clock: Clock
) : ViewModel() {

    private var suggestionId: String = savedStateHandle.get<String>("id").orEmpty()
    private val id = MutableStateFlow(suggestionId)
    private val choice = MutableStateFlow(SlotChoice())
    private val busy = MutableStateFlow(false)
    /** True while fetching a suggestion that isn't cached yet (opened before the sync ran). */
    private val fetching = MutableStateFlow(true)
    private val zone: ZoneId get() = ZoneId.systemDefault()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val suggestion = id.flatMapLatest { if (it.isEmpty()) flowOf(null) else suggestions.observe(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val task = suggestion.map { it?.taskId }.distinctUntilChanged()
        .flatMapLatest { tid -> if (tid == null) flowOf(null) else tasks.observeTask(tid) }

    private val times = combine(suggestion, choice) { s, c -> s?.let { resolveTimes(it, c) } }

    private val dayEvents = times.map { it?.first?.let { start -> LocalDate.ofInstant(start, zone) } }
        .distinctUntilChanged()
        .flatMapLatest { day -> if (day == null) flowOf(emptyList()) else calendars.eventsWithRefresh(TimeRange.ofDays(day, day)) }

    val uiState: StateFlow<SuggestionUiState> = combine(
        combine(suggestion, task, ::Pair),
        times,
        calendars.calendars,
        choice,
        combine(dayEvents, busy, fetching, ::Triple)
    ) { (s, t), se, cals, c, (events, isBusy, isFetching) ->
        val writable = cals.filter { it.writable }
        SuggestionUiState(
            loading = s == null && isFetching,
            suggestion = s,
            task = t,
            start = se?.first,
            end = se?.second,
            customTime = c.start != null && c.start != s?.slotStart,
            writableCalendars = writable,
            calendar = writable.firstOrNull { it.id == c.calendarId }
                ?: writable.firstOrNull { it.primary } ?: writable.firstOrNull(),
            dayEvents = events.filter { !it.isCancelled && !it.isDeclined },
            busy = isBusy
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SuggestionUiState())

    init {
        viewModelScope.launch {
            id.collectLatest { sid ->
                if (sid.isNotEmpty() && suggestions.get(sid) == null) {
                    fetching.value = true
                    suggestions.refresh()
                }
                fetching.value = false
            }
        }
    }

    /** For the composable when the route id isn't in SavedStateHandle (e.g. previews/tests). */
    fun bind(suggestionId: String) {
        if (this.suggestionId != suggestionId) {
            this.suggestionId = suggestionId
            id.value = suggestionId
        }
    }

    fun setDate(date: LocalDate) {
        val current = uiState.value.start ?: return
        val time = LocalDateTime.ofInstant(current, zone).toLocalTime()
        choice.update { it.copy(start = LocalDateTime.of(date, time).atZone(zone).toInstant()) }
    }

    fun setTime(time: LocalTime) {
        val current = uiState.value.start ?: return
        val date = LocalDate.ofInstant(current, zone)
        choice.update { it.copy(start = LocalDateTime.of(date, time).atZone(zone).toInstant()) }
    }

    fun resetTime() = choice.update { it.copy(start = null) }

    fun setCalendar(calendarId: String) = choice.update { it.copy(calendarId = calendarId) }

    /** Accept: creates the calendar event (custom time/calendar if the user changed them). */
    fun schedule() {
        val state = uiState.value
        val s = state.suggestion ?: return
        val start = state.start ?: return
        val custom = state.customTime || s.slotStart == null
        run {
            suggestions.accept(
                s.id,
                calendarId = state.calendar?.id,
                start = if (custom) start else null,
                end = if (custom) state.end else null
            ).onSuccess {
                state.start?.let { st ->
                    val day = LocalDate.ofInstant(st, zone)
                    calendars.refreshEvents(TimeRange.ofDays(day, day))
                }
            }
        }
    }

    fun snoozeUntil(target: Instant) {
        val minutes = Duration.between(clock.instant(), target).toMinutes().coerceAtLeast(1).toInt()
        snooze(minutes)
    }

    fun snooze(minutes: Int) {
        val s = uiState.value.suggestion ?: return
        run { suggestions.snooze(s.id, minutes) }
    }

    fun dismiss() {
        val s = uiState.value.suggestion ?: return
        run { suggestions.dismiss(s.id) }
    }

    private fun run(call: suspend () -> Result<Suggestion>) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            call()
                .onSuccess { poster.cancel(NotificationKind.SUGGESTION, it.id) }
                .onFailure { _messages.send(it.toApiError().message ?: "Something went wrong") }
            busy.value = false
        }
    }

    /** Suggested slot, the user's chosen start (keeping the slot length), or the next half hour. */
    private fun resolveTimes(s: Suggestion, c: SlotChoice): Pair<Instant, Instant> {
        val length = if (s.slotStart != null && s.slotEnd != null && s.slotEnd.isAfter(s.slotStart)) {
            Duration.between(s.slotStart, s.slotEnd)
        } else DEFAULT_LENGTH
        val start = c.start ?: s.slotStart ?: nextHalfHour()
        return start to start.plus(length)
    }

    private fun nextHalfHour(): Instant {
        val now = LocalDateTime.ofInstant(clock.instant(), zone).truncatedTo(ChronoUnit.MINUTES)
        val add = 30 - now.minute % 30
        return now.plusMinutes(add.toLong()).atZone(zone).toInstant()
    }

    /** Snooze menu targets. "This evening" only before 6:30 PM. */
    fun snoozeOptions(): List<Pair<String, Instant>> {
        val now = clock.instant()
        val local = LocalDateTime.ofInstant(now, zone)
        val today = local.toLocalDate()
        return buildList {
            add("In 15 minutes" to now.plus(Duration.ofMinutes(15)))
            add("In 1 hour" to now.plus(Duration.ofHours(1)))
            if (local.toLocalTime().isBefore(LocalTime.of(18, 30))) {
                add("This evening" to LocalDateTime.of(today, LocalTime.of(19, 0)).atZone(zone).toInstant())
            }
            add("Tomorrow morning" to LocalDateTime.of(today.plusDays(1), LocalTime.of(8, 0)).atZone(zone).toInstant())
        }
    }

    private companion object {
        val DEFAULT_LENGTH: Duration = Duration.ofMinutes(30)
    }
}
