package com.orchestrator.app.data.sync

import com.orchestrator.app.data.db.TaskEntity
import com.orchestrator.app.data.model.TaskChanges
import com.orchestrator.app.data.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

class TaskSyncLogicTest {

    private fun row(id: String, title: String = id, pending: Boolean = false) =
        TaskEntity(id = id, title = title, pendingSync = pending)

    @Test
    fun `merge overwrites clean rows and keeps rows with pending edits`() {
        val local = listOf(row("a", "local a"), row("b", "local b", pending = true), row("c", "local c"))
        val server = listOf(row("a", "server a"), row("b", "server b"), row("c", "server c"))
        val plan = TaskSyncLogic.planMerge(local, server, pendingTaskIds = setOf("c"))
        assertEquals(listOf("a"), plan.upserts.map { it.id })
        assertEquals("server a", plan.upserts.single().title)
        assertTrue(plan.deleteIds.isEmpty())
    }

    @Test
    fun `merge deletes rows gone from server but keeps local-only and pending ones`() {
        val local = listOf(row("gone"), row("local-1", pending = true), row("pending", pending = true), row("queued"))
        val plan = TaskSyncLogic.planMerge(local, server = emptyList(), pendingTaskIds = setOf("queued"))
        assertEquals(listOf("gone"), plan.deleteIds)
    }

    @Test
    fun `merge inserts new server rows`() {
        val plan = TaskSyncLogic.planMerge(emptyList(), listOf(row("new")), emptySet())
        assertEquals(listOf("new"), plan.upserts.map { it.id })
    }

    @Test
    fun `toTaskUpdate puts cleared fields in clear and omits them`() {
        val update = TaskSyncLogic.toTaskUpdate(
            TaskChanges(title = "t", clearDescription = true, clearDueDate = true, dueTime = LocalTime.of(9, 30), clearCategory = true)
        )
        assertEquals("t", update.title)
        assertEquals(listOf("description", "due_date", "category_id"), update.clear)
        assertNull(update.description)
        assertNull(update.dueDate)
        assertNull("due_time is dropped when the date is cleared", update.dueTime)
        assertNull(update.categoryId)
    }

    @Test
    fun `toTaskUpdate formats date and time and has no clear list when nothing is cleared`() {
        val update = TaskSyncLogic.toTaskUpdate(
            TaskChanges(dueDate = LocalDate.of(2026, 12, 5), dueTime = LocalTime.of(14, 0), status = TaskStatus.DONE)
        )
        assertEquals("2026-12-05", update.dueDate)
        assertEquals("14:00", update.dueTime)
        assertEquals("done", update.status)
        assertNull(update.clear)
    }

    @Test
    fun `clearing only the time sends due_time in clear`() {
        val update = TaskSyncLogic.toTaskUpdate(TaskChanges(clearDueTime = true))
        assertEquals(listOf("due_time"), update.clear)
    }

    @Test
    fun `applyChanges sets and clears completedAt and marks pending`() {
        val now = Instant.parse("2026-12-04T12:00:00Z")
        val done = TaskSyncLogic.applyChanges(row("a"), TaskChanges(status = TaskStatus.DONE), now)
        assertEquals("done", done.status)
        assertNotNull(done.completedAt)
        assertTrue(done.pendingSync)
        val reopened = TaskSyncLogic.applyChanges(done, TaskChanges(status = TaskStatus.TODO), now)
        assertNull(reopened.completedAt)
    }

    @Test
    fun `applyChanges clearing due date also clears time`() {
        val start = row("a").copy(dueDate = "2026-12-05", dueTime = "09:00", description = "d", categoryId = "c")
        val result = TaskSyncLogic.applyChanges(
            start, TaskChanges(clearDueDate = true, clearDescription = true, clearCategory = true), Instant.EPOCH
        )
        assertNull(result.dueDate)
        assertNull(result.dueTime)
        assertNull(result.description)
        assertNull(result.categoryId)
    }
}
