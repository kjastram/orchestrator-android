package com.orchestrator.app.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.repository.TaskRepository
import com.orchestrator.app.data.sync.SyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class AgendaDay(val date: LocalDate, val events: List<CalendarEvent>, val tasks: List<Task>)

data class CalendarUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val days: List<AgendaDay> = emptyList()
)

/** PLACEHOLDER view model (Calendar UI agent replaces it). Shows how to wire the repositories. */
@HiltViewModel
class CalendarViewModel @Inject constructor(
    calendarRepository: CalendarRepository,
    taskRepository: TaskRepository,
    private val syncManager: SyncManager
) : ViewModel() {

    private val today = LocalDate.now()
    private val range = TimeRange.ofDays(today, today.plusDays(13))
    private val refreshing = MutableStateFlow(false)

    val state: StateFlow<CalendarUiState> = combine(
        calendarRepository.eventsWithRefresh(range),
        taskRepository.tasksDueBetween(today, today.plusDays(13)),
        refreshing
    ) { events, tasks, isRefreshing ->
        val zone = ZoneId.systemDefault()
        val days = (0L..13L).map { today.plusDays(it) }.map { date ->
            AgendaDay(
                date = date,
                events = events.filter { e ->
                    val s = e.start.atZone(zone).toLocalDate()
                    val endExcl = if (e.allDay) e.endDateExclusive ?: s.plusDays(1)
                    else e.end.minusMillis(1).atZone(zone).toLocalDate().plusDays(1)
                    !date.isBefore(s) && date.isBefore(endExcl)
                },
                tasks = tasks.filter { it.dueDate == date }
            )
        }.filter { it.events.isNotEmpty() || it.tasks.isNotEmpty() }
        CalendarUiState(loading = false, refreshing = isRefreshing, days = days)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CalendarUiState())

    fun refresh() {
        viewModelScope.launch {
            refreshing.value = true
            syncManager.syncAll()
            refreshing.value = false
        }
    }
}
