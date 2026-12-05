package com.orchestrator.app.ui.calendar

import androidx.compose.runtime.Immutable
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

/*
 * Pure calendar logic (no Android, no Compose runtime beyond @Immutable): month grids, mapping
 * events and todos onto days, the overlap layout for timelines and the all-day span layout.
 * Unit-tested in CalendarLogicTest.
 */

enum class CalendarViewMode(val label: String, val daysPerPage: Int) {
    MONTH("Month", 1), WEEK("Week", 7), THREE_DAY("3 days", 3), DAY("Day", 1), AGENDA("Agenda", 1)
}

/** Locale's first day of week (Sunday in the US, Monday in most of Europe). */
fun firstDayOfWeek(locale: Locale = Locale.getDefault()): DayOfWeek = WeekFields.of(locale).firstDayOfWeek

fun weekStart(date: LocalDate, firstDay: DayOfWeek): LocalDate =
    date.with(TemporalAdjusters.previousOrSame(firstDay))

/** Days of the week in display order, starting at [firstDay]. */
fun weekDays(firstDay: DayOfWeek): List<DayOfWeek> = (0L until 7L).map { firstDay.plus(it) }

object MonthGrid {
    const val ROWS = 6

    /** 6 weeks x 7 days covering [month], starting on [firstDay] of the week containing the 1st. */
    fun dates(month: YearMonth, firstDay: DayOfWeek): List<LocalDate> {
        val start = weekStart(month.atDay(1), firstDay)
        return (0L until ROWS * 7L).map { start.plusDays(it) }
    }

    /** Row (0..5) of [date] in the grid of [month], or -1 when it is not shown. */
    fun rowOf(month: YearMonth, date: LocalDate, firstDay: DayOfWeek): Int {
        val start = weekStart(month.atDay(1), firstDay)
        val days = ChronoUnit.DAYS.between(start, date)
        return if (days in 0 until ROWS * 7L) (days / 7).toInt() else -1
    }
}

/** First and last (inclusive) local date an event covers. */
fun CalendarEvent.dateSpan(zone: ZoneId): Pair<LocalDate, LocalDate> {
    if (allDay) {
        val s = startDate ?: start.atZone(zone).toLocalDate()
        val endEx = endDateExclusive ?: s.plusDays(1)
        return s to maxOf(s, endEx.minusDays(1))
    }
    val s = start.atZone(zone).toLocalDate()
    val e = if (end > start) end.minusMillis(1).atZone(zone).toLocalDate() else s
    return s to maxOf(s, e)
}

/** Everything shown on one day. [timed] events may start before or end after the day. */
@Immutable
data class DayItems(
    val date: LocalDate,
    val allDay: List<CalendarEvent> = emptyList(),
    val timed: List<CalendarEvent> = emptyList(),
    val todos: List<Task> = emptyList()
) {
    val isEmpty: Boolean get() = allDay.isEmpty() && timed.isEmpty() && todos.isEmpty()
    val eventCount: Int get() = allDay.size + timed.size
    /** Up to [max] distinct event colours, all-day first, for month-cell dots. */
    fun dotColors(max: Int = 3): List<Int> = (allDay + timed).map { it.color }.distinct().take(max)
    val hasOpenTodos: Boolean get() = todos.any { !it.isDone }
    val untimedTodos: List<Task> get() = todos.filter { it.dueTime == null }
    val timedTodos: List<Task> get() = todos.filter { it.dueTime != null }
}

object DayMapper {
    /**
     * Buckets [events] and [todos] onto each day in [from]..[to]. Multi-day events land on every
     * day they cover. Cancelled events are dropped. Days without items are omitted from the map.
     */
    fun map(
        events: List<CalendarEvent>,
        todos: List<Task>,
        from: LocalDate,
        to: LocalDate,
        zone: ZoneId
    ): Map<LocalDate, DayItems> {
        val allDay = HashMap<LocalDate, MutableList<CalendarEvent>>()
        val timed = HashMap<LocalDate, MutableList<CalendarEvent>>()
        for (e in events) {
            if (e.isCancelled) continue
            val (s, last) = e.dateSpan(zone)
            var d = maxOf(s, from)
            val stop = minOf(last, to)
            val target = if (e.allDay) allDay else timed
            while (!d.isAfter(stop)) {
                target.getOrPut(d) { mutableListOf() }.add(e)
                d = d.plusDays(1)
            }
        }
        val tasks = todos.filter { t -> t.dueDate?.let { !it.isBefore(from) && !it.isAfter(to) } == true }
            .groupBy { it.dueDate!! }
        val days = allDay.keys + timed.keys + tasks.keys
        return days.associateWith { date ->
            DayItems(
                date = date,
                allDay = allDay[date].orEmpty().distinctBy { it.calendarId to it.id }.sortedWith(compareBy<CalendarEvent>({ it.dateSpan(zone).first }, { -spanDays(it, zone) }, { it.title })),
                timed = timed[date].orEmpty().distinctBy { it.calendarId to it.id }.sortedWith(compareBy({ it.start }, { it.end })),
                todos = tasks[date].orEmpty().distinctBy { it.id }.sortedWith(
                    compareBy<Task>({ it.isDone }, { it.dueTime ?: LocalTime.MAX }, { it.position })
                )
            )
        }
    }

    private fun spanDays(e: CalendarEvent, zone: ZoneId): Long {
        val (s, l) = e.dateSpan(zone)
        return ChronoUnit.DAYS.between(s, l)
    }
}

/** One positioned item in a timeline day column. Fractions are of the column width. */
@Immutable
data class TimelineSlot<T>(
    val item: T,
    val startMinute: Int,
    val endMinute: Int,
    val column: Int,
    val columns: Int,
    /** How many columns the item may stretch over (>= 1) because they are free to its right. */
    val span: Int = 1
) {
    val leftFraction: Float get() = column.toFloat() / columns
    val widthFraction: Float get() = span.toFloat() / columns
}

object OverlapLayout {
    /**
     * Side-by-side layout for overlapping items in one day. Items are given as minute ranges
     * within the day (0..1440). Each cluster of transitively overlapping items is split into
     * columns (greedy, earliest first); items then stretch right over free columns.
     * [minDuration] makes very short items take enough room to stay tappable.
     */
    fun <T> layout(items: List<Triple<T, Int, Int>>, minDuration: Int = 0): List<TimelineSlot<T>> {
        if (items.isEmpty()) return emptyList()
        data class Entry<T>(val item: T, val start: Int, val end: Int, val visualEnd: Int)
        val sorted = items
            .map { (item, s, e) -> Entry(item, s, maxOf(e, s), maxOf(e, s + minDuration)) }
            .sortedWith(compareBy<Entry<T>>({ it.start }, { -it.visualEnd }))
        val out = ArrayList<TimelineSlot<T>>(sorted.size)
        var cluster = ArrayList<Entry<T>>()
        var clusterEnd = Int.MIN_VALUE

        fun flush() {
            if (cluster.isEmpty()) return
            val columnEnds = ArrayList<Int>()
            val columnOf = IntArray(cluster.size)
            cluster.forEachIndexed { i, e ->
                var col = columnEnds.indexOfFirst { it <= e.start }
                if (col == -1) { columnEnds += e.visualEnd; col = columnEnds.size - 1 } else columnEnds[col] = e.visualEnd
                columnOf[i] = col
            }
            val total = columnEnds.size
            cluster.forEachIndexed { i, e ->
                var span = 1
                while (columnOf[i] + span < total) {
                    val next = columnOf[i] + span
                    val blocked = cluster.indices.any { j ->
                        columnOf[j] == next && cluster[j].start < e.visualEnd && e.start < cluster[j].visualEnd
                    }
                    if (blocked) break
                    span++
                }
                out += TimelineSlot(e.item, e.start, e.end, columnOf[i], total, span)
            }
            cluster = ArrayList()
        }

        for (e in sorted) {
            if (cluster.isNotEmpty() && e.start >= clusterEnd) flush()
            cluster += e
            clusterEnd = if (cluster.size == 1) e.visualEnd else maxOf(clusterEnd, e.visualEnd)
        }
        flush()
        return out
    }

    /** Minute range of [event] clipped to [date] (0..1440), or null if it is not on that day. */
    fun minutesOn(event: CalendarEvent, date: LocalDate, zone: ZoneId): Pair<Int, Int>? =
        minutesOn(event.start, event.end, date, zone)

    fun minutesOn(start: Instant, end: Instant, date: LocalDate, zone: ZoneId): Pair<Int, Int>? {
        val dayStart = date.atStartOfDay(zone).toInstant()
        val dayEnd = date.plusDays(1).atStartOfDay(zone).toInstant()
        if (!start.isBefore(dayEnd) || (end.isBefore(dayStart) || (end == dayStart && end != start))) return null
        val dayMinutes = ChronoUnit.MINUTES.between(dayStart, dayEnd).toInt() // 1380/1500 on DST days
        val s = ChronoUnit.MINUTES.between(dayStart, maxOf(start, dayStart)).toInt().coerceIn(0, dayMinutes)
        val e = ChronoUnit.MINUTES.between(dayStart, minOf(end, dayEnd)).toInt().coerceIn(s, dayMinutes)
        return s to e
    }
}

/** A bar in the all-day row of a multi-day timeline page. */
@Immutable
data class SpanItem(
    val event: CalendarEvent,
    val lane: Int,
    /** Index of the first day column (0-based) and how many columns it covers. */
    val startCol: Int,
    val span: Int,
    /** The event started before / continues after the visible days (draw a notch). */
    val continuesBefore: Boolean,
    val continuesAfter: Boolean
)

object AllDayLayout {
    /**
     * Packs all-day events into lanes for the [days] days starting at [pageStart]. Longer and
     * earlier events get the top lanes, each event keeps one lane across its whole span.
     */
    fun layout(events: List<CalendarEvent>, pageStart: LocalDate, days: Int, zone: ZoneId): List<SpanItem> {
        val pageEnd = pageStart.plusDays(days.toLong() - 1)
        data class Raw(val e: CalendarEvent, val s: Int, val l: Int, val before: Boolean, val after: Boolean)
        val raws = events.filter { it.allDay && !it.isCancelled }.mapNotNull { e ->
            val (s, last) = e.dateSpan(zone)
            if (last.isBefore(pageStart) || s.isAfter(pageEnd)) return@mapNotNull null
            Raw(
                e,
                ChronoUnit.DAYS.between(pageStart, maxOf(s, pageStart)).toInt(),
                ChronoUnit.DAYS.between(pageStart, minOf(last, pageEnd)).toInt(),
                s.isBefore(pageStart),
                last.isAfter(pageEnd)
            )
        }.sortedWith(compareBy<Raw>({ it.s }, { -(it.l - it.s) }, { it.e.title }))
        val laneEnds = ArrayList<Int>()
        return raws.map { r ->
            var lane = laneEnds.indexOfFirst { it < r.s }
            if (lane == -1) { laneEnds += r.l; lane = laneEnds.size - 1 } else laneEnds[lane] = r.l
            SpanItem(r.e, lane, r.s, r.l - r.s + 1, r.before, r.after)
        }
    }
}

object EventTimes {
    /** Next whole hour after [now] on [date] (FAB default); wraps to 23:00 at the end of the day. */
    fun nextRoundHour(date: LocalDate, now: LocalTime): LocalTime =
        if (now.hour >= 23) LocalTime.of(23, 0) else LocalTime.of(now.hour + 1, 0)

    /** Minutes from midnight snapped down to [step]. */
    fun snap(minutes: Int, step: Int = 15): Int = (minutes / step) * step
}
