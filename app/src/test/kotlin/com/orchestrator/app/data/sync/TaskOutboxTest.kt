package com.orchestrator.app.data.sync

import com.google.gson.Gson
import com.orchestrator.app.data.db.OutboxOp
import com.orchestrator.app.data.fakes.DirectTransactor
import com.orchestrator.app.data.fakes.FakeApi
import com.orchestrator.app.data.fakes.FakeIdMapDao
import com.orchestrator.app.data.fakes.FakeOutboxDao
import com.orchestrator.app.data.fakes.FakeTaskDao
import com.orchestrator.app.data.fakes.RecordingFlusher
import com.orchestrator.app.data.fakes.httpError
import com.orchestrator.app.data.fakes.taskDto
import com.orchestrator.app.data.model.TaskChanges
import com.orchestrator.app.data.model.TaskCreate
import com.orchestrator.app.data.model.TaskDto
import com.orchestrator.app.data.model.TaskMove
import com.orchestrator.app.data.model.TaskReorderItem
import com.orchestrator.app.data.model.TaskUpdate
import com.orchestrator.app.data.model.toEntity
import com.orchestrator.app.data.repository.TaskRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class TaskOutboxTest {

    private val clock = MutableClock(Instant.parse("2026-12-04T12:00:00Z"))
    private val taskDao = FakeTaskDao()
    private val outboxDao = FakeOutboxDao()
    private val idMap = FakeIdMapDao()
    private val flusher = RecordingFlusher()

    private fun setup(api: FakeApi): Pair<TaskOutbox, TaskRepository> {
        val outbox = TaskOutbox(api, taskDao, outboxDao, idMap, DirectTransactor, Gson(), clock)
        val repo = TaskRepository(api, taskDao, outboxDao, outbox, flusher, DirectTransactor, clock)
        return outbox to repo
    }

    @Test
    fun `offline create is optimistic, then gets the server id and later ops follow it`() = runTest {
        val api = object : FakeApi() {
            override suspend fun createTask(task: TaskCreate): TaskDto {
                calls += "create:${task.title}:${task.parentId}"
                return taskDto("srv-${calls.size}", title = task.title, parentId = task.parentId)
            }
            override suspend fun updateTask(id: String, update: TaskUpdate): TaskDto {
                calls += "update:$id:${update.title}"
                return taskDto(id, title = update.title ?: "?")
            }
        }
        val (outbox, repo) = setup(api)

        val parent = repo.create("Parent")
        val child = repo.create("Child", parentId = parent.id)
        repo.update(parent.id, TaskChanges(title = "Renamed"))
        assertTrue(parent.isLocalOnly)
        assertEquals(3, flusher.count)
        assertEquals("Renamed", repo.tasks.first().single().title)

        assertEquals(FlushResult.Done, outbox.flush())
        assertEquals(listOf("create:Parent:null", "create:Child:srv-1", "update:srv-1:Renamed"), api.calls)
        assertTrue(outboxDao.ops.value.isEmpty())
        val tree = repo.tasks.first()
        assertEquals("srv-1", tree.single().id)
        assertEquals("Renamed", tree.single().title)
        assertFalse(tree.single().pendingSync)
        assertEquals("srv-2", tree.single().subtasks.single().id)
        assertEquals("srv-1", repo.resolveId(parent.id))
        assertEquals("srv-2", repo.resolveId(child.id))
    }

    @Test
    fun `network failure keeps the op and reports retry`() = runTest {
        val api = object : FakeApi() {
            override suspend fun createTask(task: TaskCreate): TaskDto = throw IOException("offline")
        }
        val (outbox, repo) = setup(api)
        repo.create("A")
        val result = outbox.flush()
        assertTrue(result is FlushResult.Retry)
        val op = outboxDao.ops.value.single()
        assertEquals(1, op.attempts)
        assertEquals(1, repo.tasks.first().size)
    }

    @Test
    fun `server error 503 is retryable, 422 is dropped with an error message`() = runTest {
        var code = 503
        val api = object : FakeApi() {
            override suspend fun updateTask(id: String, update: TaskUpdate): TaskDto = throw httpError(code)
        }
        val (outbox, repo) = setup(api)
        taskDao.upsert(listOf(taskDto("t1").toEntity()))
        repo.update("t1", TaskChanges(title = "x"))
        assertTrue(outbox.flush() is FlushResult.Retry)
        assertEquals(1, outboxDao.ops.value.size)

        code = 422
        val messages = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { outbox.errors.collect { messages += it } }
        assertEquals(FlushResult.Done, outbox.flush())
        assertTrue(outboxDao.ops.value.isEmpty())
        assertFalse("pending flag cleared so refresh restores server copy", taskDao.getById("t1")!!.pendingSync)
        assertEquals(1, messages.size)
        job.cancel()
    }

    @Test
    fun `401 stops the flush and keeps ops`() = runTest {
        val api = object : FakeApi() {
            override suspend fun createTask(task: TaskCreate): TaskDto = throw httpError(401)
        }
        val (outbox, repo) = setup(api)
        repo.create("A")
        assertEquals(FlushResult.Unauthorized, outbox.flush())
        assertEquals(1, outboxDao.ops.value.size)
    }

    @Test
    fun `delete waits for the undo window and undo cancels it`() = runTest {
        val api = object : FakeApi() {
            override suspend fun deleteTask(id: String): Response<Unit> {
                calls += "delete:$id"
                return Response.success(Unit)
            }
        }
        val (outbox, repo) = setup(api)
        taskDao.upsert(listOf(com.orchestrator.app.data.db.TaskEntity(id = "t1", title = "T")))

        repo.delete("t1", undoWindowMs = 5_000)
        assertTrue(repo.tasks.first().isEmpty())
        val waiting = outbox.flush()
        assertTrue(waiting is FlushResult.Waiting)
        assertTrue(api.calls.isEmpty())

        assertTrue(repo.undoDelete("t1"))
        assertEquals(1, repo.tasks.first().size)
        assertEquals(FlushResult.Done, outbox.flush())
        assertTrue(api.calls.isEmpty())

        repo.delete("t1", undoWindowMs = 5_000)
        clock.advance(6_000)
        assertEquals(FlushResult.Done, outbox.flush())
        assertEquals(listOf("delete:t1"), api.calls)
        assertNull(taskDao.getById("t1"))
        assertFalse(repo.undoDelete("t1"))
    }

    @Test
    fun `move sends to_top_level when promoting`() = runTest {
        val api = object : FakeApi() {
            override suspend fun moveTask(id: String, body: TaskMove): TaskDto {
                calls += "move:$id:${body.parentId}:${body.toTopLevel}"
                return taskDto(id, parentId = body.parentId)
            }
        }
        val (outbox, repo) = setup(api)
        taskDao.upsert(
            listOf(
                com.orchestrator.app.data.db.TaskEntity(id = "p", title = "P"),
                com.orchestrator.app.data.db.TaskEntity(id = "c", title = "C", parentId = "p")
            )
        )
        repo.move("c", null)
        assertEquals(2, repo.tasks.first().size)
        outbox.flush()
        assertEquals(listOf("move:c:null:true"), api.calls)
    }

    @Test
    fun `refresh keeps unsent local edits and drops tasks deleted on the server`() = runTest {
        val api = object : FakeApi() {
            override suspend fun getTasks(status: String?, categoryId: String?, includeDone: Boolean?, updatedSince: String?) =
                listOf(taskDto("a", title = "server a", subtasks = listOf(taskDto("a1", parentId = "a"))), taskDto("b", title = "server b"))
            override suspend fun updateTask(id: String, update: TaskUpdate): TaskDto = throw IOException()
        }
        val (_, repo) = setup(api)
        taskDao.upsert(
            listOf(
                com.orchestrator.app.data.db.TaskEntity(id = "a", title = "old a"),
                com.orchestrator.app.data.db.TaskEntity(id = "b", title = "old b"),
                com.orchestrator.app.data.db.TaskEntity(id = "gone", title = "gone")
            )
        )
        repo.update("b", TaskChanges(title = "local b"))
        assertTrue(repo.refresh().isSuccess)
        val tree = repo.tasks.first().associateBy { it.id }
        assertEquals(setOf("a", "b"), tree.keys)
        assertEquals("server a", tree["a"]!!.title)
        assertEquals("a1", tree["a"]!!.subtasks.single().id)
        assertEquals("local b", tree["b"]!!.title)
    }

    @Test
    fun `outbox payload for update round-trips clear list`() = runTest {
        val (_, repo) = setup(FakeApi())
        taskDao.upsert(listOf(com.orchestrator.app.data.db.TaskEntity(id = "t", title = "T", dueDate = "2026-12-05")))
        repo.update("t", TaskChanges(clearDueDate = true))
        val op = outboxDao.ops.value.single()
        assertEquals(OutboxOp.UPDATE, op.type)
        val body = Gson().fromJson(op.payload, TaskUpdate::class.java)
        assertEquals(listOf("due_date"), body.clear)
        assertTrue("Gson drops nulls", !op.payload.contains("due_date\":null"))
    }

    @Test
    fun `refresh waits for a running flush so an older snapshot can't drop a new task`() = runTest {
        val listGate = CompletableDeferred<Unit>()
        val api = object : FakeApi() {
            override suspend fun getTasks(status: String?, categoryId: String?, includeDone: Boolean?, updatedSince: String?): List<TaskDto> {
                calls += "list"
                listGate.await()
                return emptyList() // snapshot taken before the create reached the server
            }
            override suspend fun createTask(task: TaskCreate): TaskDto {
                calls += "create"
                return taskDto("srv-1", title = task.title)
            }
        }
        val (outbox, repo) = setup(api)
        repo.create("New")
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val refresh = launch(dispatcher) { repo.refresh() }
        val flush = launch(dispatcher) { outbox.flush() }
        assertEquals("flush must wait for the refresh", listOf("list"), api.calls)
        listGate.complete(Unit)
        refresh.join(); flush.join()
        assertEquals(listOf("list", "create"), api.calls)
        assertEquals("srv-1", repo.tasks.first().single().id)
    }

    @Test
    fun `writes and observe with a local id follow the server id after the create was sent`() = runTest {
        val api = object : FakeApi() {
            override suspend fun createTask(task: TaskCreate): TaskDto = taskDto("srv-1", title = task.title)
            override suspend fun updateTask(id: String, update: TaskUpdate): TaskDto {
                calls += "update:$id"
                return taskDto(id, title = update.title ?: "?")
            }
            override suspend fun deleteTask(id: String): Response<Unit> {
                calls += "delete:$id"
                return Response.success(Unit)
            }
        }
        val (outbox, repo) = setup(api)
        val local = repo.create("Offline")
        outbox.flush()
        // The detail screen still holds the local id.
        assertEquals("srv-1", repo.observeTask(local.id).first()?.id)
        repo.update(local.id, TaskChanges(title = "Renamed"))
        assertEquals("Renamed", repo.observeTask(local.id).first()?.title)
        val child = repo.create("Child", parentId = local.id)
        assertEquals("srv-1", taskDao.getById(child.id)?.parentId)
        repo.delete(local.id, undoWindowMs = 0)
        assertTrue(repo.undoDelete(local.id))
        assertTrue(outboxDao.ops.value.none { it.type == OutboxOp.DELETE })
        outbox.flush()
        assertEquals(listOf("update:srv-1"), api.calls.filter { it.startsWith("update") })
    }

    @Test
    fun `a dropped reorder clears the pending flag on every task in it`() = runTest {
        val api = object : FakeApi() {
            override suspend fun reorderTasks(items: List<TaskReorderItem>): List<TaskDto> = throw httpError(422)
        }
        val (outbox, repo) = setup(api)
        taskDao.upsert(listOf(taskDto("a", position = 0).toEntity(), taskDto("b", position = 1).toEntity()))
        repo.reorder(listOf("b", "a"))
        assertTrue(taskDao.getById("a")!!.pendingSync && taskDao.getById("b")!!.pendingSync)
        outbox.flush()
        assertTrue(outboxDao.ops.value.isEmpty())
        assertFalse(taskDao.getById("a")!!.pendingSync)
        assertFalse(taskDao.getById("b")!!.pendingSync)
    }

    @Test
    fun `undo delete waits for an in-flight delete and then reports too late`() = runTest {
        val deleteGate = CompletableDeferred<Unit>()
        val api = object : FakeApi() {
            override suspend fun deleteTask(id: String): Response<Unit> {
                calls += "delete:$id"
                deleteGate.await()
                return Response.success(Unit)
            }
        }
        val (outbox, repo) = setup(api)
        taskDao.upsert(listOf(taskDto("a").toEntity()))
        repo.delete("a", undoWindowMs = 0)
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val flush = launch(dispatcher) { outbox.flush() }
        assertEquals(listOf("delete:a"), api.calls)
        var undone: Boolean? = null
        val undo = launch(dispatcher) { undone = repo.undoDelete("a") }
        assertNull("undo must wait for the flush", undone)
        deleteGate.complete(Unit)
        flush.join(); undo.join()
        assertEquals(false, undone)
        assertNull(taskDao.getById("a"))
    }

    private class MutableClock(var now: Instant) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = now
        fun advance(ms: Long) {
            now = now.plusMillis(ms)
        }
    }
}
