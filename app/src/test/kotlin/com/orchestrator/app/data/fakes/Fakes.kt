package com.orchestrator.app.data.fakes

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.IdMapDao
import com.orchestrator.app.data.db.IdMapEntity
import com.orchestrator.app.data.db.OutboxDao
import com.orchestrator.app.data.db.OutboxEntity
import com.orchestrator.app.data.db.TaskDao
import com.orchestrator.app.data.db.TaskEntity
import com.orchestrator.app.data.model.CalendarDto
import com.orchestrator.app.data.model.CalendarPatch
import com.orchestrator.app.data.model.CategoryCreate
import com.orchestrator.app.data.model.CategoryDto
import com.orchestrator.app.data.model.CategoryUpdate
import com.orchestrator.app.data.model.DeviceTelemetryData
import com.orchestrator.app.data.model.EventDto
import com.orchestrator.app.data.model.EventWrite
import com.orchestrator.app.data.model.EventsResponse
import com.orchestrator.app.data.model.FreeBusyResponse
import com.orchestrator.app.data.model.GoogleAccountDto
import com.orchestrator.app.data.model.LoginRequest
import com.orchestrator.app.data.model.LoginResponse
import com.orchestrator.app.data.model.StepsData
import com.orchestrator.app.data.model.SuggestionAccept
import com.orchestrator.app.data.model.SuggestionDto
import com.orchestrator.app.data.model.SuggestionSnooze
import com.orchestrator.app.data.model.TaskCreate
import com.orchestrator.app.data.model.TaskDto
import com.orchestrator.app.data.model.TaskMove
import com.orchestrator.app.data.model.TaskReorderItem
import com.orchestrator.app.data.model.TaskUpdate
import com.orchestrator.app.data.sync.FlushRequester
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

class FakeTaskDao : TaskDao {
    val rows = MutableStateFlow<Map<String, TaskEntity>>(emptyMap())
    override fun observeAll(): Flow<List<TaskEntity>> = rows.map { it.values.sortedBy { r -> r.position } }
    override suspend fun getAll() = rows.value.values.toList()
    override suspend fun getById(id: String) = rows.value[id]
    override suspend fun getChildren(parentId: String) = rows.value.values.filter { it.parentId == parentId }
    override suspend fun upsert(tasks: List<TaskEntity>) {
        rows.value = rows.value + tasks.associateBy { it.id }
    }
    override suspend fun deleteByIds(ids: List<String>) {
        rows.value = rows.value - ids.toSet()
    }
    override suspend fun reparent(oldId: String, newId: String) {
        rows.value = rows.value.mapValues { (_, r) -> if (r.parentId == oldId) r.copy(parentId = newId) else r }
    }
    override suspend fun clear() {
        rows.value = emptyMap()
    }
}

class FakeOutboxDao : OutboxDao {
    val ops = MutableStateFlow<List<OutboxEntity>>(emptyList())
    private var nextId = 1L
    override suspend fun getAll() = ops.value.sortedBy { it.id }
    override fun observeCount(): Flow<Int> = ops.map { it.size }
    override suspend fun insert(op: OutboxEntity): Long {
        val id = nextId++
        ops.value = ops.value + op.copy(id = id)
        return id
    }
    override suspend fun update(op: OutboxEntity) {
        ops.value = ops.value.map { if (it.id == op.id) op else it }
    }
    override suspend fun delete(id: Long) {
        ops.value = ops.value.filterNot { it.id == id }
    }
    override suspend fun pendingTaskIds() = ops.value.map { it.taskId }.distinct()
    override suspend fun getForTask(taskId: String) = ops.value.filter { it.taskId == taskId }.sortedBy { it.id }
    override suspend fun retarget(oldId: String, newId: String) {
        ops.value = ops.value.map { if (it.taskId == oldId) it.copy(taskId = newId) else it }
    }
    override suspend fun clear() {
        ops.value = emptyList()
    }
}

class FakeIdMapDao : IdMapDao {
    val map = mutableMapOf<String, String>()
    override suspend fun insert(entry: IdMapEntity) {
        map[entry.localId] = entry.serverId
    }
    override suspend fun serverIdFor(localId: String) = map[localId]
    override suspend fun clear() = map.clear()
}

object DirectTransactor : DbTransactor {
    override suspend fun <R> run(block: suspend () -> R): R = block()
}

class RecordingFlusher : FlushRequester {
    var count = 0
    override fun requestFlush() {
        count++
    }
}

fun httpError(code: Int, body: String = "{}"): HttpException =
    HttpException(Response.error<Any>(code, body.toResponseBody(null)))

fun taskDto(
    id: String,
    title: String = "Task $id",
    status: String = "todo",
    parentId: String? = null,
    position: Int = 0,
    dueDate: String? = null,
    subtasks: List<TaskDto> = emptyList()
) = TaskDto(
    id = id, title = title, status = status,
    createdAt = "2026-12-01T10:00:00Z", updatedAt = "2026-12-01T10:00:00Z",
    dueDate = dueDate, parentId = parentId, position = position, subtasks = subtasks
)

/** ApiService where every call fails unless a test overrides it. Records calls. */
open class FakeApi : ApiService {
    val calls = mutableListOf<String>()
    private fun unused(): Nothing = error("not used in this test")

    override suspend fun login(req: LoginRequest): LoginResponse = unused()
    override suspend fun getTasks(status: String?, categoryId: String?, includeDone: Boolean?, updatedSince: String?): List<TaskDto> = unused()
    override suspend fun createTask(task: TaskCreate): TaskDto = unused()
    override suspend fun updateTask(id: String, update: TaskUpdate): TaskDto = unused()
    override suspend fun deleteTask(id: String): Response<Unit> = unused()
    override suspend fun reorderTasks(items: List<TaskReorderItem>): List<TaskDto> = unused()
    override suspend fun moveTask(id: String, body: TaskMove): TaskDto = unused()
    override suspend fun getCategories(): List<CategoryDto> = unused()
    override suspend fun createCategory(body: CategoryCreate): CategoryDto = unused()
    override suspend fun updateCategory(id: String, body: CategoryUpdate): CategoryDto = unused()
    override suspend fun deleteCategory(id: String): Response<Unit> = unused()
    override suspend fun getGoogleAccounts(): List<GoogleAccountDto> = unused()
    override suspend fun getCalendars(refresh: Boolean?): List<CalendarDto> = unused()
    override suspend fun updateCalendar(id: String, body: CalendarPatch): CalendarDto = unused()
    override suspend fun getEvents(start: String, end: String): EventsResponse = unused()
    override suspend fun createEvent(body: EventWrite): EventDto = unused()
    override suspend fun updateEvent(calendarId: String, eventId: String, body: EventWrite): EventDto = unused()
    override suspend fun deleteEvent(calendarId: String, eventId: String): Response<Unit> = unused()
    override suspend fun getFreeBusy(start: String, end: String): FreeBusyResponse = unused()
    override suspend fun getSuggestions(status: String?): List<SuggestionDto> = unused()
    override suspend fun markSuggestionDelivered(id: String): SuggestionDto = unused()
    override suspend fun acceptSuggestion(id: String, body: SuggestionAccept): SuggestionDto = unused()
    override suspend fun dismissSuggestion(id: String): SuggestionDto = unused()
    override suspend fun snoozeSuggestion(id: String, body: SuggestionSnooze): SuggestionDto = unused()
    override suspend fun sendTelemetry(body: DeviceTelemetryData): Response<Unit> = unused()
    override suspend fun sendTelemetryBatch(body: List<DeviceTelemetryData>): Response<Unit> = unused()
    override suspend fun sendSteps(body: StepsData): Response<Unit> = unused()
}
