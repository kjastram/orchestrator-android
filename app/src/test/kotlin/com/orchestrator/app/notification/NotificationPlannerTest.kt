package com.orchestrator.app.notification

import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.SuggestionStatus
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskStatus
import com.orchestrator.app.data.store.NotificationPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class NotificationPlannerTest {

    private val ny = ZoneId.of("America/New_York")
    private val cal = "cal-1"

    /** Fake clock: Thu 2026-12-03 10:00 New York. */
    private val clock = Clock.fixed(ZonedDateTime.of(2026, 12, 3, 10, 0, 0, 0, ny).toInstant(), ny)
    private val now get() = clock.instant()

    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0, zone: ZoneId = ny): Instant =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, zone).toInstant()

    private fun event(
        id: String = "e1",
        start: Instant = at(2026, 12, 3, 14),
        reminders: List<Int> = listOf(10),
        allDay: Boolean = false,
        startDate: LocalDate? = null,
        status: String = "confirmed",
        response: String? = null,
        calendarId: String = cal
    ) = CalendarEvent(
        id = id, calendarId = calendarId, title = "Event $id", description = null, location = null,
        allDay = allDay, start = start, end = start.plus(Duration.ofHours(1)),
        startDate = startDate, endDateExclusive = startDate?.plusDays(1), color = 0, status = status,
        responseStatus = response, recurring = false, htmlLink = null, meetLink = null,
        reminders = reminders, taskId = null, updated = null
    )

    private fun task(
        id: String = "t1",
        due: LocalDate? = LocalDate.of(2026, 12, 3),
        time: LocalTime? = LocalTime.of(15, 0),
        status: TaskStatus = TaskStatus.TODO
    ) = Task(
        id = id, title = "Task $id", description = null, status = status, dueDate = due, dueTime = time,
        completedAt = null, categoryId = null, parentId = null, position = 0, createdAt = null,
        updatedAt = null, pendingSync = false
    )

    private fun suggestion(
        id: String = "s1",
        notifyAt: Instant = now.plus(Duration.ofMinutes(2)),
        status: SuggestionStatus = SuggestionStatus.PENDING
    ) = Suggestion(
        id = id, taskId = "t1", notifyAt = notifyAt, slotStart = null, slotEnd = null, message = "Do it",
        reason = null, status = status, eventId = null, eventCalendarId = null, taskTitle = "Task", taskDueDate = null
    )

    private fun plan(
        prefs: NotificationPrefs = NotificationPrefs(),
        events: List<CalendarEvent> = emptyList(),
        tasks: List<Task> = emptyList(),
        suggestions: List<Suggestion> = emptyList(),
        snoozes: Map<String, Instant> = emptyMap(),
        fired: Set<String> = emptySet(),
        zone: ZoneId = ny,
        nowAt: Instant = now,
        visible: Set<String> = setOf(cal)
    ) = NotificationPlanner.plan(nowAt, zone, prefs, events, visible, tasks, suggestions, snoozes, fired)

    // ---- Events ----

    @Test
    fun `event reminders fire minutes before start, one per reminder`() {
        val p = plan(events = listOf(event(reminders = listOf(10, 30))))
        assertEquals(listOf(at(2026, 12, 3, 13, 30), at(2026, 12, 3, 13, 50)), p.map { it.fireAt })
        assertTrue(p.all { it.kind == NotificationKind.EVENT && it.calendarId == cal && it.itemId == "e1" })
    }

    @Test
    fun `declined, cancelled and hidden-calendar events are skipped`() {
        val p = plan(
            events = listOf(
                event("declined", response = "declined"),
                event("cancelled", status = "cancelled"),
                event("hidden", calendarId = "other"),
                event("ok")
            )
        )
        assertEquals(listOf("ok"), p.map { it.itemId })
    }

    @Test
    fun `nothing beyond 48 hours and nothing long past`() {
        val p = plan(
            events = listOf(
                event("far", start = now.plus(Duration.ofHours(49)), reminders = listOf(0)),
                event("edge", start = now.plus(Duration.ofHours(48)), reminders = listOf(0)),
                event("past", start = now.minus(Duration.ofHours(1)), reminders = listOf(0))
            )
        )
        assertEquals(listOf("edge"), p.map { it.itemId })
    }

    @Test
    fun `reminder missed by a few minutes still fires, older ones do not`() {
        val p = plan(
            events = listOf(
                event("recent", start = now.minus(Duration.ofMinutes(5)), reminders = listOf(0)),
                event("old", start = now.minus(Duration.ofMinutes(30)), reminders = listOf(0))
            )
        )
        assertEquals(listOf("recent"), p.map { it.itemId })
    }

    @Test
    fun `all-day reminders count back from local midnight of the start date`() {
        val date = LocalDate.of(2026, 12, 4)
        // Google default for all-day: 15:00 the day before = 540 minutes before midnight.
        val e = event(allDay = true, startDate = date, start = Instant.EPOCH, reminders = listOf(540))
        assertEquals(listOf(at(2026, 12, 3, 15)), plan(events = listOf(e)).map { it.fireAt })

        // Same event, phone now in Los Angeles: follows LA's midnight (3 h later in absolute time).
        val la = ZoneId.of("America/Los_Angeles")
        val p = plan(events = listOf(e), zone = la)
        assertEquals(listOf(at(2026, 12, 3, 15, zone = la)), p.map { it.fireAt })
    }

    @Test
    fun `all-day reminder across the DST change counts real minutes from local midnight`() {
        // DST ends 2026-11-01 02:00 in New York. All-day event on Nov 2, reminder 1 day (1440 min).
        val nowOct31 = at(2026, 10, 31, 9)
        val e = event(allDay = true, startDate = LocalDate.of(2026, 11, 2), start = Instant.EPOCH, reminders = listOf(1440))
        val fire = plan(events = listOf(e), nowAt = nowOct31).single().fireAt
        val midnightEst = LocalDate.of(2026, 11, 2).atStartOfDay(ny).toInstant()
        assertEquals(midnightEst.minus(Duration.ofHours(24)), fire)
        // The day had 25 hours, so that is 01:00 EDT on Nov 1 (Google's absolute-minutes semantics).
        assertEquals(LocalDateTime.of(2026, 11, 1, 1, 0), LocalDateTime.ofInstant(fire, ny))
    }

    @Test
    fun `event reminders off in prefs`() {
        assertTrue(plan(prefs = NotificationPrefs(eventReminders = false), events = listOf(event())).isEmpty())
    }

    // ---- Todos ----

    @Test
    fun `todo with time fires at due time, without time at default time`() {
        val p = plan(
            prefs = NotificationPrefs(todoDefaultTime = LocalTime.of(11, 30)),
            tasks = listOf(task("timed"), task("untimed", time = null))
        )
        assertEquals(
            mapOf("untimed" to at(2026, 12, 3, 11, 30), "timed" to at(2026, 12, 3, 15)),
            p.associate { it.itemId to it.fireAt }
        )
    }

    @Test
    fun `done todos and todos without dates are excluded`() {
        val p = plan(tasks = listOf(task("done", status = TaskStatus.DONE), task("nodate", due = null), task("open")))
        assertEquals(listOf("open"), p.map { it.itemId })
    }

    @Test
    fun `todo due time in a DST gap moves forward like the wall clock`() {
        // 2027-03-14 02:30 does not exist in New York; java.time shifts it to 03:30 EDT.
        val nowMar = at(2027, 3, 13, 12)
        val p = plan(tasks = listOf(task(due = LocalDate.of(2027, 3, 14), time = LocalTime.of(2, 30))), nowAt = nowMar)
        assertEquals(LocalDateTime.of(2027, 3, 14, 3, 30), LocalDateTime.ofInstant(p.single().fireAt, ny))
    }

    @Test
    fun `todo snooze adds a later notification`() {
        val snoozeAt = now.plus(Duration.ofHours(1))
        val dueKey = plan(tasks = listOf(task(time = LocalTime.of(10, 0)))).single().key
        val p = plan(tasks = listOf(task(time = LocalTime.of(10, 0))), snoozes = mapOf("t1" to snoozeAt), fired = setOf(dueKey))
        assertEquals(listOf(snoozeAt), p.map { it.fireAt })
    }

    @Test
    fun `todo reminders off in prefs`() {
        assertTrue(plan(prefs = NotificationPrefs(todoReminders = false), tasks = listOf(task())).isEmpty())
    }

    // ---- Suggestions ----

    @Test
    fun `suggestions fire at notify_at for pending and snoozed only`() {
        val p = plan(
            suggestions = listOf(
                suggestion("pending"),
                suggestion("snoozed", status = SuggestionStatus.SNOOZED),
                suggestion("delivered", status = SuggestionStatus.DELIVERED),
                suggestion("accepted", status = SuggestionStatus.ACCEPTED)
            )
        )
        assertEquals(setOf("pending", "snoozed"), p.map { it.itemId }.toSet())
    }

    @Test
    fun `undelivered suggestion from an hour ago still fires`() {
        val p = plan(suggestions = listOf(suggestion(notifyAt = now.minus(Duration.ofHours(1)))))
        assertEquals(1, p.size)
    }

    @Test
    fun `suggestions off in prefs`() {
        assertTrue(plan(prefs = NotificationPrefs(suggestions = false), suggestions = listOf(suggestion())).isEmpty())
    }

    // ---- Keys: idempotence, dedupe, cancellation ----

    @Test
    fun `planning twice gives identical keys`() {
        val input = listOf(event())
        assertEquals(plan(events = input), plan(events = input))
    }

    @Test
    fun `duplicate reminders and duplicate events are deduped`() {
        val p = plan(events = listOf(event(reminders = listOf(10, 10)), event(reminders = listOf(10))))
        assertEquals(1, p.size)
    }

    @Test
    fun `fired keys are not planned again`() {
        val first = plan(suggestions = listOf(suggestion()))
        assertTrue(plan(suggestions = listOf(suggestion()), fired = first.map { it.key }.toSet()).isEmpty())
    }

    @Test
    fun `moved or removed items change the key set so the old alarm is cancelled`() {
        val before = plan(events = listOf(event()), tasks = listOf(task()), suggestions = listOf(suggestion())).map { it.key }.toSet()
        val moved = event(start = at(2026, 12, 3, 16))
        val snoozed = suggestion(notifyAt = now.plus(Duration.ofHours(1)), status = SuggestionStatus.SNOOZED)
        val after = plan(events = listOf(moved), tasks = listOf(task(status = TaskStatus.DONE)), suggestions = listOf(snoozed))
            .map { it.key }.toSet()
        val toCancel = before - after
        assertEquals(3, toCancel.size)
        assertTrue(after.none { it in before })
        assertNotEquals(before, after)
    }

    @Test
    fun `results are sorted by fire time`() {
        val p = plan(
            events = listOf(event(start = at(2026, 12, 4, 9))),
            tasks = listOf(task()),
            suggestions = listOf(suggestion())
        )
        assertEquals(p.sortedBy { it.fireAt }, p)
        assertEquals(NotificationKind.SUGGESTION, p.first().kind)
    }
}
