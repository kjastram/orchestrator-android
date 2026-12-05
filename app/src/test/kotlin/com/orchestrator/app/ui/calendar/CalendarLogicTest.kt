package com.orchestrator.app.ui.calendar

import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

class CalendarLogicTest {
    private val zone = ZoneId.of("America/New_York")

    private fun timed(id: String, start: LocalDateTime, end: LocalDateTime) = CalendarEvent(
        id = id, calendarId = "c", title = id, description = null, location = null, allDay = false,
        start = start.atZone(zone).toInstant(), end = end.atZone(zone).toInstant(),
        startDate = null, endDateExclusive = null, color = 0, status = "confirmed", responseStatus = null,
        recurring = false, htmlLink = null, meetLink = null, reminders = emptyList(), taskId = null, updated = null
    )

    private fun allDay(id: String, first: LocalDate, endExclusive: LocalDate) = CalendarEvent(
        id = id, calendarId = "c", title = id, description = null, location = null, allDay = true,
        start = first.atStartOfDay(zone).toInstant(), end = endExclusive.atStartOfDay(zone).toInstant(),
        startDate = first, endDateExclusive = endExclusive, color = 0, status = "confirmed", responseStatus = null,
        recurring = false, htmlLink = null, meetLink = null, reminders = emptyList(), taskId = null, updated = null
    )

    private fun task(id: String, due: LocalDate?, time: LocalTime? = null, done: Boolean = false) = Task(
        id = id, title = id, description = null, status = if (done) TaskStatus.DONE else TaskStatus.TODO,
        dueDate = due, dueTime = time, completedAt = null, categoryId = null, parentId = null, position = 0,
        createdAt = null, updatedAt = null, pendingSync = false
    )

    private val d4 = LocalDate.of(2026, 12, 4)

    // ---- Month grid ----

    @Test
    fun `month grid starts on the locale first day of week`() {
        val sunday = MonthGrid.dates(YearMonth.of(2026, 12), DayOfWeek.SUNDAY)
        assertEquals(42, sunday.size)
        assertEquals(LocalDate.of(2026, 11, 29), sunday.first()) // Dec 1 2026 is a Tuesday
        assertEquals(DayOfWeek.SUNDAY, sunday.first().dayOfWeek)

        val monday = MonthGrid.dates(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertEquals(LocalDate.of(2026, 11, 30), monday.first())
        assertEquals(LocalDate.of(2027, 1, 10), monday.last())
    }

    @Test
    fun `month starting on the first day of week has no leading days`() {
        // Feb 1 2026 is a Sunday.
        val grid = MonthGrid.dates(YearMonth.of(2026, 2), DayOfWeek.SUNDAY)
        assertEquals(LocalDate.of(2026, 2, 1), grid.first())
        assertEquals(0, MonthGrid.rowOf(YearMonth.of(2026, 2), LocalDate.of(2026, 2, 7), DayOfWeek.SUNDAY))
        assertEquals(4, MonthGrid.rowOf(YearMonth.of(2026, 2), LocalDate.of(2026, 3, 1), DayOfWeek.SUNDAY))
        assertEquals(-1, MonthGrid.rowOf(YearMonth.of(2026, 2), LocalDate.of(2026, 1, 31), DayOfWeek.SUNDAY))
    }

    @Test
    fun `locale first day of week`() {
        assertEquals(DayOfWeek.SUNDAY, firstDayOfWeek(Locale.US))
        assertEquals(DayOfWeek.MONDAY, firstDayOfWeek(Locale.GERMANY))
        assertEquals(LocalDate.of(2026, 11, 30), weekStart(d4, DayOfWeek.MONDAY))
    }

    // ---- Overlap layout ----

    @Test
    fun `non overlapping items take full width`() {
        val slots = OverlapLayout.layout(listOf(Triple("a", 60, 120), Triple("b", 120, 180)))
        assertTrue(slots.all { it.columns == 1 && it.column == 0 && it.span == 1 })
    }

    @Test
    fun `overlapping items sit side by side and free columns are reused`() {
        // a 9-11, b 9:30-10, c 10-10:30 -> a col0, b col1, c reuses col1. 3 items, 2 columns.
        val slots = OverlapLayout.layout(
            listOf(Triple("a", 540, 660), Triple("b", 570, 600), Triple("c", 600, 630))
        ).associateBy { it.item }
        assertEquals(0, slots["a"]!!.column)
        assertEquals(1, slots["b"]!!.column)
        assertEquals(1, slots["c"]!!.column)
        assertTrue(slots.values.all { it.columns == 2 })
        assertEquals(0.5f, slots["b"]!!.leftFraction, 0.0001f)
    }

    @Test
    fun `items stretch over free columns to their right`() {
        // a 9-12 col0; b 9-10 col1; c 9-10 col2; d 10:30-11 -> col1, may stretch to col2.
        val slots = OverlapLayout.layout(
            listOf(Triple("a", 540, 720), Triple("b", 540, 600), Triple("c", 540, 600), Triple("d", 630, 660))
        ).associateBy { it.item }
        assertEquals(3, slots["d"]!!.columns)
        assertEquals(1, slots["d"]!!.column)
        assertEquals(2, slots["d"]!!.span)
        assertEquals(1, slots["b"]!!.span)
    }

    @Test
    fun `separate clusters have independent column counts`() {
        val slots = OverlapLayout.layout(
            listOf(Triple("a", 0, 60), Triple("b", 30, 90), Triple("c", 600, 660))
        ).associateBy { it.item }
        assertEquals(2, slots["a"]!!.columns)
        assertEquals(1, slots["c"]!!.columns)
    }

    @Test
    fun `min duration keeps tiny items from overlapping visually`() {
        // a 9:00-9:05, b 9:10-9:20: with min 25 they overlap visually and go side by side.
        val without = OverlapLayout.layout(listOf(Triple("a", 540, 545), Triple("b", 550, 560)))
        assertTrue(without.all { it.columns == 1 })
        val with = OverlapLayout.layout(listOf(Triple("a", 540, 545), Triple("b", 550, 560)), minDuration = 25)
        assertTrue(with.all { it.columns == 2 })
        assertEquals(545, with.first { it.item == "a" }.endMinute) // real end kept
    }

    @Test
    fun `minutes are clipped to the day`() {
        val overnight = timed("x", d4.atTime(22, 0), d4.plusDays(1).atTime(2, 0))
        assertEquals(1320 to 1440, OverlapLayout.minutesOn(overnight, d4, zone))
        assertEquals(0 to 120, OverlapLayout.minutesOn(overnight, d4.plusDays(1), zone))
        assertNull(OverlapLayout.minutesOn(overnight, d4.plusDays(2), zone))
        val endsAtMidnight = timed("y", d4.atTime(23, 0), d4.plusDays(1).atStartOfDay())
        assertNull(OverlapLayout.minutesOn(endsAtMidnight, d4.plusDays(1), zone))
    }

    // ---- All-day spans ----

    @Test
    fun `multi day all day events span columns and keep one lane`() {
        val weekStart = LocalDate.of(2026, 12, 6) // Sunday
        val trip = allDay("trip", LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 11)) // Tue..Thu
        val rent = allDay("rent", LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 7))
        val holiday = allDay("holiday", LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)) // Wed, overlaps trip
        val items = AllDayLayout.layout(listOf(holiday, rent, trip), weekStart, 7, zone).associateBy { it.event.id }

        assertEquals(2, items["trip"]!!.startCol)
        assertEquals(3, items["trip"]!!.span)
        assertEquals(0, items["trip"]!!.lane)
        assertEquals(0, items["rent"]!!.lane)
        assertEquals(1, items["holiday"]!!.lane)
        assertFalse(items["trip"]!!.continuesBefore)
        assertFalse(items["trip"]!!.continuesAfter)
    }

    @Test
    fun `events crossing the page edge are clipped and flagged`() {
        val pageStart = LocalDate.of(2026, 12, 9)
        val trip = allDay("trip", LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 13)) // 8..12
        val item = AllDayLayout.layout(listOf(trip), pageStart, 3, zone).single() // page 9..11
        assertEquals(0, item.startCol)
        assertEquals(3, item.span)
        assertTrue(item.continuesBefore)
        assertTrue(item.continuesAfter)
        assertTrue(AllDayLayout.layout(listOf(trip), LocalDate.of(2026, 12, 20), 3, zone).isEmpty())
    }

    // ---- Mapping to days ----

    @Test
    fun `events and todos land on every day they cover`() {
        val trip = allDay("trip", LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 11))
        val overnight = timed("late", d4.atTime(22, 0), d4.plusDays(1).atTime(1, 0))
        val lunch = timed("lunch", d4.atTime(12, 0), d4.atTime(13, 0))
        val todos = listOf(
            task("t1", d4, LocalTime.of(15, 0)),
            task("t0", d4),
            task("done", d4, done = true),
            task("nodate", null),
            task("far", LocalDate.of(2027, 5, 1))
        )
        val days = DayMapper.map(listOf(trip, overnight, lunch), todos, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), zone)

        assertEquals(listOf("late", "lunch").sorted(), days[d4]!!.timed.map { it.id }.sorted())
        assertEquals(listOf("lunch", "late"), days[d4]!!.timed.map { it.id }) // ordered by start
        assertEquals(listOf("late"), days[d4.plusDays(1)]!!.timed.map { it.id })
        assertEquals(setOf(8, 9, 10), days.filterValues { it.allDay.isNotEmpty() }.keys.map { it.dayOfMonth }.toSet())
        // Todos: open first (untimed before timed), done last; out-of-range and undated dropped.
        assertEquals(listOf("t1", "t0", "done").sorted(), days[d4]!!.todos.map { it.id }.sorted())
        assertEquals("done", days[d4]!!.todos.last().id)
        assertEquals(listOf("t0"), days[d4]!!.untimedTodos.filter { !it.isDone }.map { it.id })
        assertEquals(listOf("t1"), days[d4]!!.timedTodos.map { it.id })
        assertNull(days[LocalDate.of(2026, 12, 20)])
    }

    @Test
    fun `cancelled events are dropped and range is clipped`() {
        val cancelled = timed("x", d4.atTime(9, 0), d4.atTime(10, 0)).copy(status = "cancelled")
        val long = allDay("long", LocalDate.of(2026, 11, 25), LocalDate.of(2026, 12, 6))
        val days = DayMapper.map(listOf(cancelled, long), emptyList(), d4, d4.plusDays(6), zone)
        assertEquals(setOf(d4, d4.plusDays(1)), days.keys)
        assertTrue(days[d4]!!.timed.isEmpty())
    }

    @Test
    fun `next round hour`() {
        assertEquals(LocalTime.of(10, 0), EventTimes.nextRoundHour(d4, LocalTime.of(9, 1)))
        assertEquals(LocalTime.of(10, 0), EventTimes.nextRoundHour(d4, LocalTime.of(9, 0)))
        assertEquals(LocalTime.of(23, 0), EventTimes.nextRoundHour(d4, LocalTime.of(23, 30)))
        assertEquals(570, EventTimes.snap(587, 30))
    }
}
