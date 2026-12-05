package com.orchestrator.app.ui.calendar

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.ui.components.SkeletonList
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** Row model for the agenda list. */
private sealed interface AgendaRow {
    val key: String
    val date: LocalDate
    data class Month(override val date: LocalDate) : AgendaRow { override val key = "m-${YearMonth.from(date)}" }
    data class Header(override val date: LocalDate, val day: DayItems) : AgendaRow { override val key = "h-$date" }
    data class Ev(override val date: LocalDate, val event: CalendarEvent) : AgendaRow { override val key = "e-$date-${event.calendarId}-${event.id}" }
    data class Todo(override val date: LocalDate, val task: Task) : AgendaRow { override val key = "t-$date-${task.id}" }
    data class Empty(override val date: LocalDate) : AgendaRow { override val key = "n-$date" }
}

/**
 * Continuous list of the loaded window grouped by day, with sticky day headers. Scrolling near
 * either end moves the loaded window (the list keeps its position by key).
 */
@OptIn(ExperimentalFoundationApi::class, kotlinx.coroutines.FlowPreview::class)
@Composable
fun AgendaView(
    data: CalendarData,
    selected: LocalDate,
    today: LocalDate,
    fmt: CalFormat,
    loading: Boolean,
    actions: CalendarActions,
    modifier: Modifier = Modifier
) {
    val rows = remember(data, today) { buildAgendaRows(data, today, fmt) }
    val headerIndex = remember(rows) {
        HashMap<LocalDate, Int>().also { m -> rows.forEachIndexed { i, r -> if (r is AgendaRow.Header) m[r.date] = i } }
    }
    val state = rememberLazyListState(initialFirstVisibleItemIndex = headerIndex[selected] ?: headerIndex[today] ?: 0)
    val currentRows by rememberUpdatedState(rows)
    var lastJump by remember { mutableStateOf(selected) }

    // Today button / external selection: jump to that day's header.
    LaunchedEffect(selected, headerIndex) {
        if (selected != lastJump) {
            lastJump = selected
            val target = headerIndex[selected] ?: headerIndex.entries.minByOrNull {
                kotlin.math.abs(ChronoUnit.DAYS.between(selected, it.key))
            }?.value
            target?.let { state.animateScrollToItem(it) }
        }
    }
    // Report the visible days so the window follows the scroll.
    LaunchedEffect(state) {
        snapshotFlow {
            val info = state.layoutInfo.visibleItemsInfo
            if (info.isEmpty()) null else {
                val r = currentRows
                val first = r.getOrNull(info.first().index)?.date
                val last = r.getOrNull(info.last().index)?.date
                if (first != null && last != null) first to last else null
            }
        }.filterNotNull().distinctUntilChanged().debounce(200).collect { (a, b) -> actions.onVisibleRange(a, b) }
    }

    if (loading && rows.size <= 3) {
        SkeletonList(modifier.fillMaxSize(), count = 8)
        return
    }
    LazyColumn(
        state = state,
        modifier = modifier.fillMaxSize().testTag("agenda_list"),
        contentPadding = PaddingValues(bottom = 96.dp)
    ) {
        rows.forEach { row ->
            when (row) {
                is AgendaRow.Month -> item(key = row.key, contentType = "month") {
                    Text(
                        row.date.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", fmt.locale)),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 20.dp, top = 24.dp, bottom = 8.dp)
                    )
                }
                is AgendaRow.Header -> stickyHeader(key = row.key, contentType = "header") {
                    AgendaDayHeader(row.date, today, fmt, onClick = { actions.onOpenDay(row.date) })
                }
                is AgendaRow.Ev -> item(key = row.key, contentType = "event") {
                    EventAgendaRow(row.event, row.date, fmt, onClick = { actions.onOpenEvent(row.event) }, modifier = Modifier.padding(start = 56.dp).animateItem())
                }
                is AgendaRow.Todo -> item(key = row.key, contentType = "todo") {
                    TodoAgendaRow(row.task, fmt, onToggle = { actions.onToggleTodo(row.task, it) }, onOpen = { actions.onOpenTodo(row.task) }, modifier = Modifier.padding(start = 56.dp).animateItem())
                }
                is AgendaRow.Empty -> item(key = row.key, contentType = "empty") {
                    Text(
                        "Nothing planned",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { actions.onCreate(row.date, null, null) }
                            .padding(start = 72.dp, top = 12.dp, bottom = 12.dp)
                    )
                }
            }
        }
    }
}

private fun buildAgendaRows(data: CalendarData, today: LocalDate, fmt: CalFormat): List<AgendaRow> {
    val out = ArrayList<AgendaRow>()
    var d = data.window.from
    var month: YearMonth? = null
    while (!d.isAfter(data.window.to)) {
        val day = data[d]
        if (!day.isEmpty || d == today) {
            val m = YearMonth.from(d)
            if (m != month) { out += AgendaRow.Month(d); month = m }
            out += AgendaRow.Header(d, day)
            if (day.isEmpty) out += AgendaRow.Empty(d)
            day.allDay.forEach { out += AgendaRow.Ev(d, it) }
            day.untimedTodos.forEach { out += AgendaRow.Todo(d, it) }
            buildTimedList(day, fmt).forEach { (_, any) ->
                when (any) {
                    is CalendarEvent -> out += AgendaRow.Ev(d, any)
                    is Task -> out += AgendaRow.Todo(d, any)
                }
            }
        }
        d = d.plusDays(1)
    }
    return out
}

@Composable
private fun AgendaDayHeader(date: LocalDate, today: LocalDate, fmt: CalFormat, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val isToday = date == today
    Row(
        Modifier
            .fillMaxWidth()
            .background(scheme.surface)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                fmt.weekdayShort(date).uppercase(fmt.locale),
                style = MaterialTheme.typography.labelSmall,
                color = if (isToday) scheme.primary else scheme.onSurfaceVariant
            )
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (isToday) scheme.primary else Color.Transparent)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isToday) scheme.onPrimary else scheme.onSurface
                )
            }
        }
        Text(
            when (ChronoUnit.DAYS.between(today, date)) {
                0L -> "Today"
                1L -> "Tomorrow"
                -1L -> "Yesterday"
                else -> fmt.shortDate(date)
            },
            style = MaterialTheme.typography.labelLarge,
            color = if (isToday) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
