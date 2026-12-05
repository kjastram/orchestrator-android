package com.orchestrator.app.data.model

import com.orchestrator.app.data.db.TaskEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class MappersTest {

    @Test
    fun `server task flattens with subtasks pointing at the parent`() {
        val dto = TaskDto(
            id = "p", title = "P", status = "todo", createdAt = "2026-12-01T10:00:00Z", updatedAt = "2026-12-01T10:00:00Z",
            dueTime = "09:30:00",
            subtasks = listOf(
                TaskDto(id = "c", title = "C", status = "done", createdAt = "x", updatedAt = "x", parentId = null)
            )
        )
        val rows = dto.toEntities()
        assertEquals(listOf("p", "c"), rows.map { it.id })
        assertEquals("p", rows[1].parentId)
        assertEquals("09:30", rows[0].dueTime)
    }

    @Test
    fun `task tree nests, sorts and hides deleted parents with their children`() {
        val rows = listOf(
            TaskEntity(id = "b", title = "B", position = 2),
            TaskEntity(id = "a", title = "A", position = 1),
            TaskEntity(id = "a2", title = "A2", parentId = "a", position = 1),
            TaskEntity(id = "a1", title = "A1", parentId = "a", position = 0),
            TaskEntity(id = "h", title = "H", hidden = true),
            TaskEntity(id = "h1", title = "H1", parentId = "h"),
            TaskEntity(id = "orphan", title = "O", parentId = "missing", position = 3)
        )
        val tree = buildTaskTree(rows)
        assertEquals(listOf("a", "b", "orphan"), tree.map { it.id })
        assertEquals(listOf("a1", "a2"), tree[0].subtasks.map { it.id })
        assertEquals(listOf("b", "a", "a2", "a1", "orphan"), visibleFlat(rows).map { it.id })
    }

    @Test
    fun `domain task parses date, time and status`() {
        val t = TaskEntity(id = "t", title = "T", status = "in_progress", dueDate = "2026-12-05", dueTime = "14:15").toDomain()
        assertEquals(TaskStatus.IN_PROGRESS, t.status)
        assertEquals(LocalDate.of(2026, 12, 5), t.dueDate)
        assertEquals(LocalTime.of(14, 15), t.dueTime)
        val zone = ZoneId.of("America/New_York")
        assertEquals(Instant.parse("2026-12-05T19:15:00Z"), t.dueAt(zone = zone))
        assertEquals(
            Instant.parse("2026-12-05T14:00:00Z"),
            t.copy(dueTime = null).dueAt(defaultTime = LocalTime.of(9, 0), zone = zone)
        )
    }

    @Test
    fun `timed event uses offsets, all-day event uses local midnights`() {
        val zone = ZoneId.of("America/New_York")
        val timed = EventDto(
            id = "e", calendarId = "c", title = "Standup", start = "2026-12-05T09:00:00-05:00", end = "2026-12-05T09:15:00-05:00",
            reminders = listOf(10, 0)
        ).toEntity(zone)!!
        assertEquals(Instant.parse("2026-12-05T14:00:00Z").toEpochMilli(), timed.startMs)
        assertEquals(Instant.parse("2026-12-05T14:15:00Z").toEpochMilli(), timed.endMs)
        assertEquals(listOf(10, 0), timed.toDomain().reminders)

        val allDay = EventDto(id = "h", calendarId = "c", allDay = true, startDate = "2026-12-24", endDate = "2026-12-26").toEntity(zone)!!
        assertEquals(Instant.parse("2026-12-24T05:00:00Z").toEpochMilli(), allDay.startMs)
        assertEquals(Instant.parse("2026-12-26T05:00:00Z").toEpochMilli(), allDay.endMs)
        assertEquals(LocalDate.of(2026, 12, 26), allDay.toDomain().endDateExclusive)

        assertNull(EventDto(id = "x", calendarId = "c").toEntity(zone))
    }

    @Test
    fun `event draft writes dates for all-day and offsets for timed`() {
        val zone = ZoneId.of("America/New_York")
        val allDay = EventDraft(calendarId = "c", title = "Off", allDay = true, startDate = LocalDate.of(2026, 12, 24)).toWrite(zone)
        assertEquals("2026-12-24", allDay.startDate)
        assertEquals("2026-12-25", allDay.endDate)
        assertNull(allDay.start)
        val timed = EventDraft(
            calendarId = "c", title = "Call",
            start = Instant.parse("2026-12-05T19:00:00Z"), end = Instant.parse("2026-12-05T19:30:00Z")
        ).toWrite(zone)
        assertEquals("2026-12-05T14:00:00-05:00", timed.start)
        assertNull(timed.startDate)
    }

    @Test
    fun `hex colors parse with fallback`() {
        assertEquals(0xFF33B679.toInt(), parseHexColor("#33b679"))
        assertEquals(0x8033B679.toInt(), parseHexColor("#8033B679"))
        assertEquals(DEFAULT_EVENT_COLOR, parseHexColor("nope"))
        assertEquals(DEFAULT_EVENT_COLOR, parseHexColor(null))
    }

    @Test
    fun `suggestion maps notify time and task snapshot`() {
        val s = SuggestionDto(
            id = "s", taskId = "t", notifyAt = "2026-12-05T15:00:00Z", message = "Do it", status = "snoozed",
            task = TaskDto(id = "t", title = "Taxes", status = "todo", createdAt = "x", updatedAt = "x", dueDate = "2026-12-10")
        ).toEntity().toDomain()
        assertEquals(Instant.parse("2026-12-05T15:00:00Z"), s.notifyAt)
        assertEquals(SuggestionStatus.SNOOZED, s.status)
        assertEquals("Taxes", s.taskTitle)
        assertEquals(LocalDate.of(2026, 12, 10), s.taskDueDate)
        assertTrue(s.slotStart == null)
    }
}
