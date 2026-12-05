package com.orchestrator.app.ui.calendar

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.ui.components.rememberHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

private const val T_CENTER = 50_000
private val GUTTER = 52.dp
private const val MAX_ALLDAY_ROWS = 3
private val ALLDAY_ROW = 24.dp

/** Item placed in a day column: an event or a timed todo. */
private sealed interface TimelineItem {
    val key: String
    data class Ev(val event: CalendarEvent) : TimelineItem { override val key = "e-${event.calendarId}-${event.id}" }
    data class Todo(val task: Task) : TimelineItem { override val key = "t-${task.id}" }
}

/**
 * Hour-grid timeline showing [mode].daysPerPage days per page. Pages slide horizontally; the
 * vertical scroll position is shared by every page so the hour you are looking at stays put.
 */
@Composable
fun TimelineView(
    data: CalendarData,
    mode: CalendarViewMode,
    selected: LocalDate,
    today: LocalDate,
    firstDay: DayOfWeek,
    fmt: CalFormat,
    actions: CalendarActions,
    modifier: Modifier = Modifier
) {
    val days = mode.daysPerPage
    val base = remember(mode, firstDay) {
        if (mode == CalendarViewMode.WEEK) weekStart(LocalDate.now(), firstDay) else LocalDate.now()
    }
    fun pageOf(d: LocalDate): Int = T_CENTER + Math.floorDiv(ChronoUnit.DAYS.between(base, d), days.toLong()).toInt()
    fun startOf(page: Int): LocalDate = base.plusDays((page - T_CENTER).toLong() * days)

    val pager = rememberPagerState(initialPage = pageOf(selected)) { T_CENTER * 2 }
    val currentSelected by rememberUpdatedState(selected)
    val density = LocalDensity.current
    val hourHeight = (48 + 12 * density.fontScale.coerceAtMost(2f)).dp
    val minutePx = with(density) { hourHeight.toPx() } / 60f
    val scroll = rememberScrollState()

    val now by produceState(LocalDateTime.now(fmt.zone)) {
        while (true) {
            value = LocalDateTime.now(fmt.zone)
            delay(60_000L - (System.currentTimeMillis() % 60_000L))
        }
    }

    // First show: scroll to an hour before now (or 7 AM).
    LaunchedEffect(Unit) {
        val target = if (pageOf(today) == pager.currentPage) now.hour * 60 + now.minute - 60 else 7 * 60
        scroll.scrollTo((max(0, target) * minutePx).roundToInt())
    }
    LaunchedEffect(selected) {
        val target = pageOf(selected)
        if (pager.currentPage != target && !pager.isScrollInProgress) pager.animateScrollToPage(target)
        if (selected == today) {
            scroll.animateScrollTo((max(0, now.hour * 60 + now.minute - 60) * minutePx).roundToInt())
        }
    }
    LaunchedEffect(pager, days) {
        snapshotFlow { pager.settledPage }.distinctUntilChanged().collect { page ->
            val start = startOf(page)
            val end = start.plusDays(days - 1L)
            actions.onVisibleRange(start, end)
            if (currentSelected.isBefore(start) || currentSelected.isAfter(end)) {
                val offset = Math.floorMod(ChronoUnit.DAYS.between(base, currentSelected), days.toLong())
                actions.onSelect(if (!today.isBefore(start) && !today.isAfter(end)) today else start.plusDays(offset))
            }
        }
    }

    HorizontalPager(
        state = pager,
        key = { it },
        modifier = modifier.fillMaxSize().testTag("timeline_pager")
    ) { page ->
        val start = remember(page) { startOf(page) }
        val dates = remember(start, days) { (0 until days).map { start.plusDays(it.toLong()) } }
        TimelinePage(
            dates = dates,
            data = data,
            selected = selected,
            today = today,
            now = now,
            fmt = fmt,
            hourHeight = hourHeight,
            scroll = scroll,
            actions = actions,
            compact = days > 3
        )
    }
}

@Composable
private fun TimelinePage(
    dates: List<LocalDate>,
    data: CalendarData,
    selected: LocalDate,
    today: LocalDate,
    now: LocalDateTime,
    fmt: CalFormat,
    hourHeight: Dp,
    scroll: ScrollState,
    actions: CalendarActions,
    compact: Boolean
) {
    Column(Modifier.fillMaxSize()) {
        // Day headers
        if (dates.size == 1) {
            SingleDayHeader(dates[0], dates[0] == today, data[dates[0]], fmt)
        } else Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Spacer(Modifier.width(GUTTER))
            dates.forEach { d ->
                DayHeader(
                    date = d,
                    isToday = d == today,
                    isSelected = d == selected && dates.size > 1,
                    fmt = fmt,
                    onClick = if (dates.size > 1) ({ actions.onOpenDay(d) }) else null,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        AllDayArea(dates, data, fmt, actions, compact)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        // Hour grid
        val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        val hourPx = with(LocalDensity.current) { hourHeight.toPx() }
        Row(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = 8.dp, bottom = 88.dp)
        ) {
            HourGutter(fmt, hourHeight)
            Row(
                Modifier
                    .weight(1f)
                    .height(hourHeight * 24)
                    .drawBehind {
                        for (h in 1 until 24) {
                            val y = h * hourPx
                            drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                        }
                        val colW = size.width / dates.size
                        for (i in 0 until dates.size) {
                            val x = i * colW
                            drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1f)
                        }
                    }
            ) {
                dates.forEach { d ->
                    DayColumn(
                        date = d,
                        items = data[d],
                        now = if (d == today) now.toLocalTime() else null,
                        fmt = fmt,
                        hourHeight = hourHeight,
                        compact = compact,
                        actions = actions,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleDayHeader(date: LocalDate, isToday: Boolean, items: DayItems, fmt: CalFormat) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(GUTTER - 8.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .defaultMinSize(40.dp, 40.dp)
                    .clip(CircleShape)
                    .background(if (isToday) scheme.primary else scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.titleLarge,
                    color = if (isToday) scheme.onPrimary else scheme.onSurface,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                date.format(java.time.format.DateTimeFormatter.ofPattern("EEEE", fmt.locale)),
                style = MaterialTheme.typography.titleMedium,
                color = if (isToday) scheme.primary else scheme.onSurface
            )
            val parts = listOfNotNull(
                if (isToday) "Today" else null,
                items.eventCount.takeIf { it > 0 }?.let { "$it event${if (it > 1) "s" else ""}" },
                items.todos.count { !it.isDone }.takeIf { it > 0 }?.let { "$it todo${if (it > 1) "s" else ""}" }
            )
            Text(
                parts.ifEmpty { listOf("Nothing planned") }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DayHeader(
    date: LocalDate,
    isToday: Boolean,
    isSelected: Boolean,
    fmt: CalFormat,
    onClick: (() -> Unit)?,
    modifier: Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            fmt.weekdayShort(date).uppercase(fmt.locale),
            style = MaterialTheme.typography.labelSmall,
            color = if (isToday) scheme.primary else scheme.onSurfaceVariant,
            maxLines = 1
        )
        Box(
            Modifier
                .padding(top = 2.dp)
                .defaultMinSize(32.dp, 32.dp)
                .clip(CircleShape)
                .background(
                    when {
                        isToday -> scheme.primary
                        isSelected -> scheme.secondaryContainer
                        else -> Color.Transparent
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                date.dayOfMonth.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = when {
                    isToday -> scheme.onPrimary
                    isSelected -> scheme.onSecondaryContainer
                    else -> scheme.onSurface
                },
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}

/** Positioned entry in the all-day area. */
private data class AllDayEntry(
    val key: String,
    val row: Int,
    val startCol: Int,
    val span: Int,
    val content: @Composable () -> Unit
)

@Composable
private fun AllDayArea(
    dates: List<LocalDate>,
    data: CalendarData,
    fmt: CalFormat,
    actions: CalendarActions,
    compact: Boolean
) {
    val zone = fmt.zone
    val start = dates.first()
    val allDayEvents = remember(data, start) {
        dates.flatMap { data[it].allDay }.distinctBy { it.calendarId + it.id }
    }
    val spans = remember(allDayEvents, start, dates.size) { AllDayLayout.layout(allDayEvents, start, dates.size, zone) }
    val todosPerDay = dates.map { data[it].untimedTodos }
    if (spans.isEmpty() && todosPerDay.all { it.isEmpty() }) return

    // Rows per column: event lanes then that day's untimed todos.
    val entries = ArrayList<AllDayEntry>()
    spans.forEach { s ->
        entries += AllDayEntry("a-${s.event.calendarId}-${s.event.id}", s.lane, s.startCol, s.span) {
            AllDayBar(s, onClick = { actions.onOpenEvent(s.event) })
        }
    }
    // First free row per column, so todos sit right under that day's own all-day events.
    val firstFree = IntArray(dates.size)
    spans.forEach { s -> for (c in s.startCol until s.startCol + s.span) firstFree[c] = maxOf(firstFree[c], s.lane + 1) }
    todosPerDay.forEachIndexed { col, todos ->
        val base = firstFree[col]
        if (compact && todos.size > 1) {
            entries += AllDayEntry("tc-${dates[col]}", base, col, 1) {
                TodoCountChip(todos, onClick = { actions.onOpenDay(dates[col]) })
            }
            return@forEachIndexed
        }
        todos.forEachIndexed { i, t ->
            entries += AllDayEntry("t-${t.id}", base + i, col, 1) {
                TodoChip(t, onToggle = { actions.onToggleTodo(t, it) }, onOpen = { actions.onOpenTodo(t) }, modifier = Modifier.fillMaxSize())
            }
        }
    }
    val totalRows = entries.maxOf { it.row } + 1
    val visibleRows = if (totalRows > MAX_ALLDAY_ROWS) MAX_ALLDAY_ROWS - 1 else totalRows
    val shown = entries.filter { it.row < visibleRows }
    val hiddenPerCol = IntArray(dates.size)
    if (totalRows > MAX_ALLDAY_ROWS) {
        entries.filter { it.row >= visibleRows }.forEach { e ->
            for (c in e.startCol until e.startCol + e.span) hiddenPerCol[c]++
        }
    }
    val rowsDrawn = if (totalRows > MAX_ALLDAY_ROWS) MAX_ALLDAY_ROWS else totalRows

    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Box(Modifier.width(GUTTER).height(ALLDAY_ROW), contentAlignment = Alignment.Center) {
            CappedFontScale {
                Text(
                    "all-day",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        val rowPx = with(LocalDensity.current) { ALLDAY_ROW.roundToPx() }
        val gap = with(LocalDensity.current) { 2.dp.roundToPx() }
        Layout(
            content = {
                shown.forEach { e -> Box { if (compact) CappedFontScale { e.content() } else e.content() } }
                hiddenPerCol.forEachIndexed { col, n ->
                    if (n > 0) {
                        Text(
                            "+$n",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { actions.onOpenDay(dates[col]) }
                                .padding(top = 3.dp)
                        )
                    }
                }
            },
            modifier = Modifier.weight(1f).height(ALLDAY_ROW * rowsDrawn)
        ) { measurables, constraints ->
            val colW = constraints.maxWidth.toFloat() / dates.size
            val overflowCols = hiddenPerCol.indices.filter { hiddenPerCol[it] > 0 }
            val placeables = measurables.mapIndexed { i, m ->
                if (i < shown.size) {
                    val e = shown[i]
                    val w = (colW * e.span).roundToInt() - gap * 2
                    m.measure(Constraints.fixed(w.coerceAtLeast(1), rowPx - gap))
                } else m.measure(Constraints.fixed((colW - gap * 2).roundToInt().coerceAtLeast(1), rowPx - gap))
            }
            layout(constraints.maxWidth, constraints.maxHeight) {
                placeables.forEachIndexed { i, p ->
                    if (i < shown.size) {
                        val e = shown[i]
                        p.place((e.startCol * colW).roundToInt() + gap, e.row * rowPx)
                    } else {
                        val col = overflowCols[i - shown.size]
                        p.place((col * colW).roundToInt() + gap, (MAX_ALLDAY_ROWS - 1) * rowPx)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoCountChip(todos: List<Task>, onClick: () -> Unit) {
    val open = todos.count { !it.isDone }
    Row(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = if (open == 0) 0.45f else 0.9f))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "${todos.size} todos" }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TodoCheck(done = open == 0, size = 12.dp)
        Text(
            " ${todos.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1
        )
    }
}

@Composable
private fun AllDayBar(item: SpanItem, onClick: () -> Unit) {
    val colors = eventColors(item.event.color)
    val shape = RoundedCornerShape(
        topStart = if (item.continuesBefore) 0.dp else 6.dp,
        bottomStart = if (item.continuesBefore) 0.dp else 6.dp,
        topEnd = if (item.continuesAfter) 0.dp else 6.dp,
        bottomEnd = if (item.continuesAfter) 0.dp else 6.dp
    )
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(colors.accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp)
            .testTag("allday_bar"),
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            (if (item.continuesBefore) "‹ " else "") + item.event.title.ifBlank { "(No title)" },
            style = MaterialTheme.typography.labelMedium,
            color = contentOn(Color(item.event.color)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Black or white, whichever reads better on [bg]. */
internal fun contentOn(bg: Color): Color {
    val l = 0.2126f * bg.red + 0.7152f * bg.green + 0.0722f * bg.blue
    return if (l > 0.55f) Color(0xFF1B1B21) else Color.White
}

@Composable
private fun HourGutter(fmt: CalFormat, hourHeight: Dp) {
    Box(Modifier.width(GUTTER).height(hourHeight * 24)) { CappedFontScale {
        for (h in 1 until 24) {
            Text(
                fmt.hour(h),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier
                    .width(GUTTER - 8.dp)
                    .padding(top = hourHeight * h - 8.dp)
            )
        }
    } }
}

/** Dense grid labels (gutter, all-day) scale with the font setting only up to 1.15x. */
@Composable
private fun CappedFontScale(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(d.density, minOf(d.fontScale, 1.15f)),
        content = content
    )
}

@Composable
private fun DayColumn(
    date: LocalDate,
    items: DayItems,
    now: LocalTime?,
    fmt: CalFormat,
    hourHeight: Dp,
    compact: Boolean,
    actions: CalendarActions,
    modifier: Modifier
) {
    val zone = fmt.zone
    val slots = remember(items) {
        val entries = ArrayList<Triple<TimelineItem, Int, Int>>()
        items.timed.forEach { e ->
            OverlapLayout.minutesOn(e, date, zone)?.let { (s, en) -> entries += Triple(TimelineItem.Ev(e), s, en) }
        }
        items.timedTodos.forEach { t ->
            val m = t.dueTime!!.hour * 60 + t.dueTime.minute
            entries += Triple(TimelineItem.Todo(t), m, m + 30)
        }
        OverlapLayout.layout(entries, minDuration = 25)
    }
    val density = LocalDensity.current
    val minutePx = with(density) { hourHeight.toPx() } / 60f
    val gapPx = with(density) { 1.5.dp.toPx() }
    val minHeightPx = with(density) { 22.dp.toPx() }
    val nowColor = MaterialTheme.colorScheme.error
    val selectionColor = MaterialTheme.colorScheme.primary
    var selection by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val haptics = rememberHaptics()
    val longPressMs = LocalViewConfiguration.current.longPressTimeoutMillis
    val currentActions by rememberUpdatedState(actions)
    val currentSlots by rememberUpdatedState(slots)

    Layout(
        modifier = modifier
            .pointerInput(date, minutePx) {
                fun minuteAt(y: Float) = (y / minutePx).toInt().coerceIn(0, 24 * 60 - 1)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val downMinute = down.position.y / minutePx
                    val xFrac = down.position.x / size.width
                    val onItem = currentSlots.any { s ->
                        downMinute >= s.startMinute && downMinute <= max(s.endMinute, s.startMinute + 25) &&
                            xFrac >= s.leftFraction && xFrac <= s.leftFraction + s.widthFraction
                    }
                    if (onItem) return@awaitEachGesture
                    var outcome = 0 // 0 = long press, 1 = tap, 2 = cancelled
                    withTimeoutOrNull(longPressMs) {
                        outcome = if (waitForUpOrCancellation() != null) 1 else 2
                    }
                    when (outcome) {
                        1 -> {
                            val s = EventTimes.snap(minuteAt(down.position.y), 30)
                            currentActions.onCreate(date, s, s + 60)
                        }
                        0 -> {
                            haptics.longPress()
                            val anchor = EventTimes.snap(minuteAt(down.position.y), 15)
                            selection = anchor to anchor + 30
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                ch.consume()
                                val m = EventTimes.snap(minuteAt(ch.position.y), 15)
                                val newSel = if (m >= anchor) anchor to max(anchor + 15, m + 15) else m to anchor + 15
                                if (newSel != selection) { haptics.segmentTick(); selection = newSel }
                            }
                            selection?.let { (s, e) -> currentActions.onCreate(date, s, e.coerceAtMost(24 * 60)) }
                            selection = null
                        }
                        else -> Unit
                    }
                }
            }
            .drawWithContent {
                drawContent()
                selection?.let { (s, e) ->
                    drawRoundRect(
                        selectionColor.copy(alpha = 0.25f),
                        topLeft = Offset(gapPx, s * minutePx),
                        size = androidx.compose.ui.geometry.Size(size.width - gapPx * 2, (e - s) * minutePx),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
                    )
                }
                if (now != null) {
                    val y = (now.hour * 60 + now.minute) * minutePx
                    drawLine(nowColor, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                    drawCircle(nowColor, 4.5.dp.toPx(), Offset(0f, y))
                }
            }
            .semantics { contentDescription = "Timeline for $date. Tap an empty time to create an event." }
            .testTag("day_column_$date"),
        content = {
            slots.forEach { slot ->
                when (val it = slot.item) {
                    is TimelineItem.Ev -> TimelineEventBlock(it.event, date, fmt, compact, (slot.endMinute - slot.startMinute) * minutePx) {
                        actions.onOpenEvent(it.event)
                    }
                    is TimelineItem.Todo -> TodoChip(
                        it.task,
                        onToggle = { done -> actions.onToggleTodo(it.task, done) },
                        onOpen = { actions.onOpenTodo(it.task) },
                        timeLabel = if (compact) null else fmt.time(it.task.dueTime!!)
                    )
                }
            }
        }
    ) { measurables, constraints ->
        val w = constraints.maxWidth.toFloat()
        val placeables = measurables.mapIndexed { i, m ->
            val s = slots[i]
            val width = (w * s.widthFraction - gapPx * 2).roundToInt().coerceAtLeast(1)
            val height = max((s.endMinute - s.startMinute) * minutePx - gapPx, minHeightPx).roundToInt()
            m.measure(Constraints.fixed(width, height))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, p ->
                val s = slots[i]
                p.place((w * s.leftFraction + gapPx).roundToInt(), floor(s.startMinute * minutePx + gapPx / 2).roundToInt())
            }
        }
    }
}

@Composable
private fun TimelineEventBlock(
    event: CalendarEvent,
    day: LocalDate,
    fmt: CalFormat,
    compact: Boolean,
    heightPx: Float,
    onClick: () -> Unit
) {
    val past = event.end.isBefore(java.time.Instant.now())
    val colors = eventColors(event.color, muted = event.isDeclined || past)
    val tall = heightPx > with(LocalDensity.current) { 40.dp.toPx() }
    Row(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(6.dp))
            .background(colors.fill)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "${event.title}, ${fmt.eventTimes(event, day)}" }
            .testTag("timeline_event")
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(colors.accent))
        Column(Modifier.padding(horizontal = if (compact) 3.dp else 6.dp, vertical = 2.dp)) {
            Text(
                event.title.ifBlank { "(No title)" },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.content,
                maxLines = if (tall) 3 else 1,
                overflow = TextOverflow.Ellipsis
            )
            if (tall && !compact) {
                Text(
                    fmt.eventTimes(event, day),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.content.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
