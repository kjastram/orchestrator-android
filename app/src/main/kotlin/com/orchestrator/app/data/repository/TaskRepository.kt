package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.LOCAL_ID_PREFIX
import com.orchestrator.app.data.db.OutboxDao
import com.orchestrator.app.data.db.OutboxOp
import com.orchestrator.app.data.db.TaskDao
import com.orchestrator.app.data.db.TaskEntity
import com.orchestrator.app.data.db.isLocalId
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.model.TaskChanges
import com.orchestrator.app.data.model.TaskCreate
import com.orchestrator.app.data.model.TaskMove
import com.orchestrator.app.data.model.TaskReorderItem
import com.orchestrator.app.data.model.TaskStatus
import com.orchestrator.app.data.model.buildTaskTree
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.model.toEntities
import com.orchestrator.app.data.model.visibleFlat
import com.orchestrator.app.data.sync.FlushRequester
import com.orchestrator.app.data.sync.TaskOutbox
import com.orchestrator.app.data.sync.TaskSyncLogic
import com.orchestrator.app.util.DateTimes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first tasks. Reads come from Room; writes apply locally at once (optimistic),
 * are queued in the outbox and sent by [TaskOutbox] (retried in the background when offline).
 */
@Singleton
class TaskRepository @Inject constructor(
    private val api: ApiService,
    private val taskDao: TaskDao,
    private val outboxDao: OutboxDao,
    private val outbox: TaskOutbox,
    private val flusher: FlushRequester,
    private val tx: DbTransactor,
    private val clock: Clock
) {

    /** Visible top-level tasks (by position) with subtasks nested. */
    val tasks: Flow<List<Task>> = taskDao.observeAll().map(::buildTaskTree).distinctUntilChanged()

    /** Every visible task, top-level and subtasks, not nested. */
    val allTasks: Flow<List<Task>> = taskDao.observeAll().map(::visibleFlat).distinctUntilChanged()

    /** Number of queued writes not yet on the server. */
    val pendingWrites: Flow<Int> = outboxDao.observeCount()

    /** Messages for writes the server rejected (show as a snackbar). */
    val writeErrors: SharedFlow<String> get() = outbox.errors

    /** Follows a local id to its server id once the create has been sent. */
    fun observeTask(id: String): Flow<Task?> = taskDao.observeAll().map { rows ->
        val target = if (isLocalId(id) && rows.none { it.id == id }) resolveId(id) else id
        val tree = buildTaskTree(rows)
        tree.firstOrNull { it.id == target } ?: tree.flatMap { it.subtasks }.firstOrNull { it.id == target }
    }.distinctUntilChanged()

    /** Visible tasks with a due date in [from]..[toInclusive] (for the calendar). */
    fun tasksDueBetween(from: LocalDate, toInclusive: LocalDate): Flow<List<Task>> =
        allTasks.map { list ->
            list.filter { t -> t.dueDate?.let { !it.isBefore(from) && !it.isAfter(toInclusive) } == true }
                .sortedWith(compareBy<Task> { it.dueDate }.thenBy { it.dueTime ?: LocalTime.MAX })
        }.distinctUntilChanged()

    /** Server id for an id that may be a local (offline-created) id. */
    suspend fun resolveId(id: String): String = outbox.resolveId(id)

    /**
     * Pull the full task list and merge it into the cache (keeps unsent local edits). Holds the
     * outbox lock from fetch to merge: a flush finishing in between would otherwise let this
     * older snapshot delete a just-created task or revert a just-sent change.
     */
    suspend fun refresh(): Result<Unit> = outbox.locked {
        apiCall { api.getTasks() }.map { dtos ->
            val server = dtos.flatMap { it.toEntities() }
            tx.run {
                val pending = outboxDao.pendingTaskIds().toSet()
                val plan = TaskSyncLogic.planMerge(taskDao.getAll(), server, pending)
                if (plan.deleteIds.isNotEmpty()) taskDao.deleteByIds(plan.deleteIds)
                if (plan.upserts.isNotEmpty()) taskDao.upsert(plan.upserts)
            }
        }
    }

    /** Creates a task locally (id `local-…`) and queues it. Returns the optimistic task. */
    suspend fun create(
        title: String,
        description: String? = null,
        dueDate: LocalDate? = null,
        dueTime: LocalTime? = null,
        categoryId: String? = null,
        parentId: String? = null
    ): Task {
        val parentId = parentId?.let { resolveId(it) }
        val now = clock.instant()
        val localId = LOCAL_ID_PREFIX + UUID.randomUUID()
        val entity = tx.run {
            val siblings = taskDao.getAll().filter {
                if (parentId != null) it.parentId == parentId
                else it.parentId == null && it.categoryId == categoryId
            }
            val parentCategory = parentId?.let { taskDao.getById(it)?.categoryId }
            val row = TaskEntity(
                id = localId,
                title = title.trim(),
                description = description?.takeIf { it.isNotBlank() },
                status = TaskStatus.TODO.wire,
                dueDate = dueDate?.let(DateTimes::formatDate),
                dueTime = dueDate?.let { dueTime?.let(DateTimes::formatTime) },
                categoryId = categoryId ?: parentCategory,
                parentId = parentId,
                position = (siblings.maxOfOrNull { it.position } ?: -1) + 1,
                createdAt = DateTimes.formatInstant(now),
                updatedAt = DateTimes.formatInstant(now),
                pendingSync = true
            )
            taskDao.upsert(listOf(row))
            outbox.enqueue(
                OutboxOp.CREATE, localId,
                TaskCreate(
                    title = row.title,
                    description = row.description,
                    dueDate = row.dueDate,
                    dueTime = row.dueTime,
                    categoryId = row.categoryId,
                    parentId = parentId,
                    position = row.position
                )
            )
            row
        }
        flusher.requestFlush()
        return entity.toDomain()
    }

    suspend fun update(taskId: String, changes: TaskChanges) {
        val id = resolveId(taskId)
        val applied = tx.run {
            val current = taskDao.getById(id) ?: return@run false
            taskDao.upsert(listOf(TaskSyncLogic.applyChanges(current, changes, clock.instant())))
            outbox.enqueue(OutboxOp.UPDATE, id, TaskSyncLogic.toTaskUpdate(changes))
            true
        }
        if (applied) flusher.requestFlush()
    }

    suspend fun setCompleted(id: String, completed: Boolean) =
        update(id, TaskChanges(status = if (completed) TaskStatus.DONE else TaskStatus.TODO))

    /**
     * Hides the task (and its subtasks) now and deletes it on the server after [undoWindowMs],
     * so [undoDelete] can still cancel it.
     */
    suspend fun delete(taskId: String, undoWindowMs: Long = DEFAULT_UNDO_WINDOW_MS) {
        val id = resolveId(taskId)
        tx.run {
            val current = taskDao.getById(id) ?: return@run
            taskDao.upsert(listOf(current.copy(hidden = true, pendingSync = true)))
            outbox.enqueue(OutboxOp.DELETE, id, emptyMap<String, String>(), delayMs = undoWindowMs)
        }
        flusher.requestFlush()
    }

    /**
     * Cancels a [delete] that has not been sent yet. Returns false if it is too late. Takes the
     * outbox lock so it can't race a flush that is sending the DELETE right now.
     */
    suspend fun undoDelete(taskId: String): Boolean = outbox.locked {
        val id = resolveId(taskId)
        tx.run {
            val ops = outboxDao.getForTask(id)
            val deleteOp = ops.lastOrNull { it.type == OutboxOp.DELETE } ?: return@run false
            val current = taskDao.getById(id) ?: return@run false
            outboxDao.delete(deleteOp.id)
            taskDao.upsert(listOf(current.copy(hidden = false, pendingSync = ops.size > 1)))
            true
        }
    }

    /**
     * Saves a new order. [orderedIds] are the siblings in their new order (top-level tasks of
     * one category, or subtasks of one parent). [categoryId] also moves them to that category.
     */
    suspend fun reorder(ids: List<String>, categoryId: String? = null) {
        if (ids.isEmpty()) return
        val orderedIds = ids.map { resolveId(it) }
        tx.run {
            val rows = orderedIds.mapIndexedNotNull { index, id ->
                taskDao.getById(id)?.let {
                    it.copy(position = index, categoryId = categoryId ?: it.categoryId, pendingSync = true)
                }
            }
            taskDao.upsert(rows)
            val items = orderedIds.mapIndexed { index, id -> TaskReorderItem(id, index, categoryId) }
            // Keyed to the first task; the payload carries all ids.
            outbox.enqueue(OutboxOp.REORDER, orderedIds.first(), items)
        }
        flusher.requestFlush()
    }

    /** Nests [id] under [parentId] (a top-level task), or promotes it when [parentId] is null. */
    suspend fun move(taskId: String, newParentId: String?) {
        val id = resolveId(taskId)
        val parentId = newParentId?.let { resolveId(it) }
        if (id == parentId) return
        tx.run {
            val current = taskDao.getById(id) ?: return@run
            val parent = parentId?.let { taskDao.getById(it) }
            taskDao.upsert(
                listOf(
                    current.copy(
                        parentId = parentId,
                        categoryId = parent?.categoryId ?: current.categoryId,
                        pendingSync = true
                    )
                )
            )
            outbox.enqueue(
                OutboxOp.MOVE, id,
                TaskMove(parentId = parentId, toTopLevel = parentId == null)
            )
        }
        flusher.requestFlush()
    }

    companion object {
        const val DEFAULT_UNDO_WINDOW_MS = 6_000L
    }
}
