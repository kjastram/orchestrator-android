package com.orchestrator.app.ui.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.ui.components.SkeletonListItem
import com.orchestrator.app.ui.theme.AppTheme
import com.orchestrator.app.ui.theme.Motion
import com.orchestrator.app.ui.theme.Motion.sharedAxisXBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

private const val CENTER_PAGE = 1200
private const val PAGE_COUNT = CENTER_PAGE * 2

/** Callbacks shared by the calendar views. */
class CalendarActions(
    val onSelect: (LocalDate) -> Unit,
    val onVisibleRange: (LocalDate, LocalDate) -> Unit,
    val onOpenEvent: (CalendarEvent) -> Unit,
    val onOpenTodo: (Task) -> Unit,
    val onToggleTodo: (Task, Boolean) -> Unit,
    /** Create at a date (time null = default) or a timed range. */
    val onCreate: (date: LocalDate, startMinute: Int?, endMinute: Int?) -> Unit,
    val onOpenDay: (LocalDate) -> Unit
)

/**
 * Month grid on a horizontal pager with the selected day's agenda below. Scrolling the agenda
 * up (or dragging the handle) collapses the grid to the selected week; that strip then pages by
 * week. Pulling down at the top of the agenda expands it again.
 */
@Composable
fun MonthView(
    data: CalendarData,
    selected: LocalDate,
    today: LocalDate,
    firstDay: DayOfWeek,
    fmt: CalFormat,
    loading: Boolean,
    actions: CalendarActions,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val rowHeight = (42 + 12 * density.fontScale.coerceAtMost(2f)).dp
    val rowPx = with(density) { rowHeight.toPx() }
    val fullPx = rowPx * MonthGrid.ROWS
    val range = fullPx - rowPx
    val scope = rememberCoroutineScope()

    // 0 = full month, 1 = single week strip. Read in layout/draw only.
    var collapse by remember { mutableFloatStateOf(0f) }
    val selectedState = rememberUpdatedState(selected)

    fun settle(velocity: Float) {
        val target = when {
            velocity < -600f -> 1f
            velocity > 600f -> 0f
            else -> if (collapse > 0.5f) 1f else 0f
        }
        if (target == collapse) return
        scope.launch {
            animate(collapse, target, animationSpec = Motion.snappy()) { v, _ -> collapse = v }
        }
    }

    val connection = remember(range) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0 && collapse < 1f) {
                    val before = collapse
                    collapse = (collapse - available.y / range).coerceIn(0f, 1f)
                    return Offset(0f, -(collapse - before) * range)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0 && collapse > 0f && source == NestedScrollSource.UserInput) {
                    val before = collapse
                    collapse = (collapse - available.y / range).coerceIn(0f, 1f)
                    return Offset(0f, (before - collapse) * range)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (collapse > 0f && collapse < 1f) {
                    settle(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        WeekdayHeader(firstDay, fmt)
        val collapsed by remember { derivedStateOf { collapse >= 0.999f } }
        Box(
            Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    val full = fullPx.roundToInt()
                    val p = collapse
                    val h = lerp(fullPx, rowPx, p).roundToInt()
                    val placeable = measurable.measure(constraints.copy(minHeight = full, maxHeight = full))
                    val row = MonthGrid.rowOf(YearMonth.from(selectedState.value), selectedState.value, firstDay)
                        .coerceAtLeast(0)
                    layout(placeable.width, h) {
                        placeable.place(0, if (collapsed) 0 else -(row * rowPx * p).roundToInt())
                    }
                }
        ) {
            if (!collapsed) {
                MonthPager(data, selected, today, firstDay, rowHeight, { collapse }, actions)
            } else {
                WeekStripPager(data, selected, today, firstDay, rowHeight, actions)
            }
        }
        CollapseHandle(
            onDrag = { dy -> collapse = (collapse - dy / range).coerceIn(0f, 1f) },
            onDragEnd = { settle(0f) },
            onTap = { settle(if (collapse > 0.5f) 1000f else -1000f) }
        )
        DayAgenda(
            day = data[selected],
            today = today,
            fmt = fmt,
            loading = loading,
            actions = actions,
            modifier = Modifier
                .weight(1f)
                .nestedScroll(connection)
        )
    }
}

@Composable
fun WeekdayHeader(firstDay: DayOfWeek, fmt: CalFormat, modifier: Modifier = Modifier, leading: androidx.compose.ui.unit.Dp = 0.dp) {
    val sample = remember(firstDay) { weekStart(LocalDate.now(), firstDay) }
    Row(modifier.fillMaxWidth().padding(start = leading, top = 4.dp, bottom = 4.dp)) {
        repeat(7) { i ->
            val d = sample.plusDays(i.toLong())
            Text(
                fmt.weekdayNarrow(d),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun MonthPager(
    data: CalendarData,
    selected: LocalDate,
    today: LocalDate,
    firstDay: DayOfWeek,
    rowHeight: androidx.compose.ui.unit.Dp,
    collapse: () -> Float,
    actions: CalendarActions
) {
    val baseMonth = remember { YearMonth.now() }
    fun pageOf(m: YearMonth) = CENTER_PAGE + ChronoUnit.MONTHS.between(baseMonth, m).toInt()
    fun monthOf(page: Int): YearMonth = baseMonth.plusMonths((page - CENTER_PAGE).toLong())
    val pager = rememberPagerState(initialPage = pageOf(YearMonth.from(selected))) { PAGE_COUNT }
    val currentSelected by rememberUpdatedState(selected)

    // Follow external selection changes (Today button, week strip paging).
    LaunchedEffect(selected) {
        val target = pageOf(YearMonth.from(selected))
        if (pager.currentPage != target && !pager.isScrollInProgress) pager.animateScrollToPage(target)
    }
    // Paging to another month selects a day in it and moves the loaded range.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            val month = monthOf(page)
            val dates = MonthGrid.dates(month, firstDay)
            actions.onVisibleRange(dates.first(), dates.last())
            if (YearMonth.from(currentSelected) != month) {
                actions.onSelect(if (YearMonth.from(today) == month) today else month.atDay(1))
            }
        }
    }

    HorizontalPager(
        state = pager,
        key = { it },
        modifier = Modifier.fillMaxWidth().testTag("month_pager")
    ) { page ->
        val month = remember(page) { monthOf(page) }
        val dates = remember(month, firstDay) { MonthGrid.dates(month, firstDay) }
        val selectedRow = MonthGrid.rowOf(month, selected, firstDay)
        Column {
            for (r in 0 until MonthGrid.ROWS) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .graphicsLayer { alpha = if (r == selectedRow) 1f else 1f - collapse() }
                ) {
                    for (c in 0 until 7) {
                        val date = dates[r * 7 + c]
                        DayCell(
                            date = date,
                            items = data.days[date],
                            inMonth = YearMonth.from(date) == month,
                            isToday = date == today,
                            isSelected = date == selected,
                            onClick = { actions.onSelect(date) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekStripPager(
    data: CalendarData,
    selected: LocalDate,
    today: LocalDate,
    firstDay: DayOfWeek,
    rowHeight: androidx.compose.ui.unit.Dp,
    actions: CalendarActions
) {
    val baseWeek = remember(firstDay) { weekStart(LocalDate.now(), firstDay) }
    fun pageOf(d: LocalDate) = CENTER_PAGE * 4 + ChronoUnit.WEEKS.between(baseWeek, weekStart(d, firstDay)).toInt()
    fun weekOf(page: Int): LocalDate = baseWeek.plusWeeks((page - CENTER_PAGE * 4).toLong())
    val pager = rememberPagerState(initialPage = pageOf(selected)) { CENTER_PAGE * 8 }
    val currentSelected by rememberUpdatedState(selected)

    LaunchedEffect(selected) {
        val target = pageOf(selected)
        if (pager.currentPage != target && !pager.isScrollInProgress) pager.animateScrollToPage(target)
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            val start = weekOf(page)
            actions.onVisibleRange(start, start.plusDays(6))
            if (weekStart(currentSelected, firstDay) != start) {
                val offset = ChronoUnit.DAYS.between(weekStart(currentSelected, firstDay), currentSelected)
                actions.onSelect(start.plusDays(offset))
            }
        }
    }
    HorizontalPager(state = pager, key = { it }, modifier = Modifier.fillMaxWidth().testTag("week_strip")) { page ->
        val start = remember(page) { weekOf(page) }
        val month = YearMonth.from(selected)
        Row(Modifier.fillMaxWidth().height(rowHeight)) {
            for (c in 0 until 7) {
                val date = start.plusDays(c.toLong())
                DayCell(
                    date = date,
                    items = data.days[date],
                    inMonth = YearMonth.from(date) == month,
                    isToday = date == today,
                    isSelected = date == selected,
                    onClick = { actions.onSelect(date) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    items: DayItems?,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val circle by animateColorAsState(
        when {
            isToday -> scheme.primary
            isSelected -> scheme.secondaryContainer
            else -> scheme.surface.copy(alpha = 0f)
        },
        Motion.standard(Motion.SHORT_4), label = "dayCircle"
    )
    val textColor = when {
        isToday -> scheme.onPrimary
        isSelected -> scheme.onSecondaryContainer
        !inMonth -> scheme.onSurfaceVariant.copy(alpha = 0.45f)
        else -> scheme.onSurface
    }
    val count = items?.eventCount ?: 0
    val todos = items?.todos?.count { !it.isDone } ?: 0
    Column(
        modifier
            .fillMaxSize()
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                selected = isSelected
                contentDescription = buildString {
                    append(date.toString())
                    if (isToday) append(", today")
                    if (count > 0) append(", $count event${if (count > 1) "s" else ""}")
                    if (todos > 0) append(", $todos todo${if (todos > 1) "s" else ""}")
                }
            }
            .then(if (inMonth) Modifier.testTag("day_$date") else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .defaultMinSize(30.dp, 30.dp)
                .clip(CircleShape)
                .background(circle),
            contentAlignment = Alignment.Center
        ) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isToday || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                color = textColor,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val dimAlpha = if (inMonth) 1f else 0.4f
            items?.dotColors(3)?.forEach { argb ->
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Color(argb).copy(alpha = dimAlpha))
                )
            }
            if (todos > 0) {
                Box(
                    Modifier
                        .size(6.dp)
                        .border(1.5.dp, scheme.tertiary.copy(alpha = dimAlpha), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun CollapseHandle(onDrag: (Float) -> Unit, onDragEnd: () -> Unit, onTap: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(20.dp)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = onDragEnd,
                    onDragCancel = onDragEnd
                ) { change, dy -> change.consume(); onDrag(dy) }
            }
            .clickable(onClickLabel = "Expand or collapse month", onClick = onTap)
            .testTag("month_handle"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}

/** Selected day's agenda under the month grid. */
@Composable
private fun DayAgenda(
    day: DayItems,
    today: LocalDate,
    fmt: CalFormat,
    loading: Boolean,
    actions: CalendarActions,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.extraLarge.copy(
            bottomStart = androidx.compose.foundation.shape.CornerSize(0.dp),
            bottomEnd = androidx.compose.foundation.shape.CornerSize(0.dp)
        )
    ) {
        AnimatedContent(
            targetState = day.date,
            transitionSpec = { sharedAxisXBy() },
            label = "dayAgenda"
        ) { date ->
            val items = if (date == day.date) day else DayItems(date)
            LazyColumn(
                Modifier.fillMaxSize().testTag("day_agenda"),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp)
            ) {
                item(key = "header") { DayAgendaHeader(date, today, fmt, items) }
                if (loading && items.isEmpty) {
                    items(3) { SkeletonListItem(lines = 2, leading = false) }
                } else if (items.isEmpty) {
                    item(key = "empty") { EmptyDay(onCreate = { actions.onCreate(date, null, null) }) }
                } else {
                    items(items.allDay, key = { "a-${it.calendarId}-${it.id}" }) { e ->
                        EventAgendaRow(e, date, fmt, onClick = { actions.onOpenEvent(e) }, modifier = Modifier.animateItem())
                    }
                    items(items.untimedTodos, key = { "t-${it.id}" }) { t ->
                        TodoAgendaRow(t, fmt, onToggle = { actions.onToggleTodo(t, it) }, onOpen = { actions.onOpenTodo(t) }, modifier = Modifier.animateItem())
                    }
                    val timed = buildTimedList(items, fmt)
                    items(timed, key = { it.first }) { (_, any) ->
                        when (any) {
                            is CalendarEvent -> EventAgendaRow(any, date, fmt, onClick = { actions.onOpenEvent(any) }, modifier = Modifier.animateItem())
                            is Task -> TodoAgendaRow(any, fmt, onToggle = { actions.onToggleTodo(any, it) }, onOpen = { actions.onOpenTodo(any) }, modifier = Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

/** Timed events and timed todos merged by start time, keyed for the lazy list. */
internal fun buildTimedList(items: DayItems, fmt: CalFormat): List<Pair<String, Any>> {
    val events = items.timed.map { Triple("e-${it.calendarId}-${it.id}", it as Any, it.start.atZone(fmt.zone).let { z -> if (z.toLocalDate() == items.date) z.toLocalTime() else java.time.LocalTime.MIN }) }
    val todos = items.timedTodos.map { Triple("t-${it.id}", it as Any, it.dueTime!!) }
    return (events + todos).sortedBy { it.third }.map { it.first to it.second }
}

@Composable
private fun DayAgendaHeader(date: LocalDate, today: LocalDate, fmt: CalFormat, items: DayItems) {
    val spacing = AppTheme.spacing
    Row(
        Modifier.fillMaxWidth().padding(start = spacing.screen + 4.dp, end = spacing.screen, top = spacing.sm, bottom = spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(fmt.longDate(date), style = MaterialTheme.typography.titleMedium)
            val relative = when (ChronoUnit.DAYS.between(today, date)) {
                0L -> "Today"
                1L -> "Tomorrow"
                -1L -> "Yesterday"
                else -> null
            }
            val counts = listOfNotNull(
                relative,
                items.eventCount.takeIf { it > 0 }?.let { "$it event${if (it > 1) "s" else ""}" },
                items.todos.count { !it.isDone }.takeIf { it > 0 }?.let { "$it todo${if (it > 1) "s" else ""}" }
            )
            if (counts.isNotEmpty()) {
                Text(counts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmptyDay(onCreate: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Nothing planned", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onCreate) {
            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("New event")
        }
    }
}

