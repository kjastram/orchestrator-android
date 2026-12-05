package com.orchestrator.app.ui.todos

import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.data.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class TodoGroupingTest {

    private val today = LocalDate.of(2026, 12, 4) // Friday

    private fun task(
        id: String,
        due: LocalDate? = null,
        time: LocalTime? = null,
        status: TaskStatus = TaskStatus.TODO,
        category: String? = null,
        position: Int = 0,
        completedAt: Instant? = null,
        subtasks: List<Task> = emptyList()
    ) = Task(
        id = id, title = id, description = null, status = status, dueDate = due, dueTime = time,
        completedAt = completedAt, categoryId = category, parentId = null, position = position,
        createdAt = Instant.parse("2026-12-01T00:00:00Z"), updatedAt = null, pendingSync = false,
        subtasks = subtasks
    )

    @Test
    fun dueBuckets() {
        assertEquals(DueBucket.OVERDUE, DueBucket.of(today.minusDays(1), today))
        assertEquals(DueBucket.TODAY, DueBucket.of(today, today))
        assertEquals(DueBucket.TOMORROW, DueBucket.of(today.plusDays(1), today))
        assertEquals(DueBucket.NEXT_7_DAYS, DueBucket.of(today.plusDays(2), today))
        assertEquals(DueBucket.NEXT_7_DAYS, DueBucket.of(today.plusDays(6), today))
        assertEquals(DueBucket.LATER, DueBucket.of(today.plusDays(7), today))
        assertEquals(DueBucket.NO_DATE, DueBucket.of(null, today))
    }

    @Test
    fun groupByDue_ordersSectionsAndSkipsEmpty() {
        val tasks = listOf(
            task("later", today.plusDays(30)),
            task("none"),
            task("over", today.minusDays(2)),
            task("today", today)
        )
        val g = TodoGrouping.group(tasks, emptyList(), GroupMode.DUE, today)
        assertEquals(listOf("Overdue", "Today", "Later", "No date"), g.sections.map { it.title })
        assertEquals(4, g.openCount)
        assertEquals(1, g.overdueCount)
        assertEquals(1, g.todayCount)
    }

    @Test
    fun dueSection_sortsByDateThenTimeThenPosition() {
        val tasks = listOf(
            task("b", today.plusDays(3), position = 0),
            task("a-untimed", today.plusDays(2), position = 0),
            task("a-late", today.plusDays(2), LocalTime.of(18, 0), position = 5),
            task("a-early", today.plusDays(2), LocalTime.of(8, 0), position = 9)
        )
        val s = TodoGrouping.group(tasks, emptyList(), GroupMode.DUE, today).sections.single()
        assertEquals(listOf("a-early", "a-late", "a-untimed", "b"), s.tasks.map { it.id })
    }

    @Test
    fun completedAreSeparatedNewestFirst_andLingeringStayInPlace() {
        val tasks = listOf(
            task("old", status = TaskStatus.DONE, completedAt = Instant.parse("2026-12-01T10:00:00Z")),
            task("new", status = TaskStatus.DONE, completedAt = Instant.parse("2026-12-03T10:00:00Z")),
            task("just", today, status = TaskStatus.DONE, completedAt = Instant.parse("2026-12-04T10:00:00Z")),
            task("open", today)
        )
        val g = TodoGrouping.group(tasks, emptyList(), GroupMode.DUE, today, lingering = setOf("just"))
        assertEquals(listOf("new", "old"), g.completed.map { it.id })
        assertEquals(listOf("just", "open"), g.sections.single().tasks.map { it.id }.sorted())
        assertEquals(1, g.openCount)
    }

    @Test
    fun groupByCategory_followsCategoryOrder_noCategoryLast_unknownCategoryIsNone() {
        val cats = listOf(
            TaskCategory("w", "Work", 1, 0),
            TaskCategory("h", "Home", 0, 0),
            TaskCategory("e", "Empty", 2, 0)
        )
        val tasks = listOf(
            task("w2", category = "w", position = 2),
            task("w1", category = "w", position = 1),
            task("h1", category = "h"),
            task("x", category = null),
            task("ghost", category = "deleted-category")
        )
        val g = TodoGrouping.group(tasks, cats, GroupMode.CATEGORY, today)
        assertEquals(listOf("Home", "Work", "No category"), g.sections.map { it.title })
        assertEquals(listOf("w1", "w2"), g.sections[1].tasks.map { it.id })
        assertEquals("w", g.sections[1].categoryId)
        assertTrue(g.sections.all { it.reorderable })
        assertEquals(setOf("x", "ghost"), g.sections[2].tasks.map { it.id }.toSet())
        assertNull(g.sections[2].categoryId)
    }

    @Test
    fun move_reordersIds() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "c", "a", "d"), TodoGrouping.move(ids, "a", "c"))
        assertEquals(listOf("d", "a", "b", "c"), TodoGrouping.move(ids, "d", "a"))
        assertEquals(ids, TodoGrouping.move(ids, "a", "zz"))
    }

    @Test
    fun subtaskProgress() {
        val t = task("p", subtasks = listOf(task("s1", status = TaskStatus.DONE), task("s2")))
        assertEquals(1 to 2, TodoGrouping.subtaskProgress(t))
        assertNull(TodoGrouping.subtaskProgress(task("q")))
    }

    @Test
    fun overdue_considersTimeToday() {
        val t = task("t", today, LocalTime.of(9, 0))
        assertTrue(TodoGrouping.isOverdue(t, today, LocalTime.of(10, 0)))
        assertEquals(false, TodoGrouping.isOverdue(t, today, LocalTime.of(8, 0)))
        assertTrue(TodoGrouping.isOverdue(task("y", today.minusDays(1)), today))
    }

    @Test
    fun dueText_hidesDateInTodaySection() {
        val t = task("t", today, LocalTime.of(17, 30))
        assertEquals("17:30", dueText(t, DueBucket.TODAY, today, is24 = true))
        assertEquals("Today 17:30", dueText(t, null, today, is24 = true))
        assertNull(dueText(task("u", today), DueBucket.TODAY, today, is24 = true))
    }
}
