package com.orchestrator.app.data.sync

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.orchestrator.app.data.api.ApiError
import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.isRetryable
import com.orchestrator.app.data.api.requireSuccess
import com.orchestrator.app.data.api.toApiError
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.IdMapDao
import com.orchestrator.app.data.db.IdMapEntity
import com.orchestrator.app.data.db.OutboxDao
import com.orchestrator.app.data.db.OutboxEntity
import com.orchestrator.app.data.db.OutboxOp
import com.orchestrator.app.data.db.TaskDao
import com.orchestrator.app.data.db.isLocalId
import com.orchestrator.app.data.model.TaskCreate
import com.orchestrator.app.data.model.TaskDto
import com.orchestrator.app.data.model.TaskMove
import com.orchestrator.app.data.model.TaskReorderItem
import com.orchestrator.app.data.model.TaskUpdate
import com.orchestrator.app.data.model.toEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.lang.reflect.Type
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

sealed interface FlushResult {
    /** Outbox empty. */
    data object Done : FlushResult
    /** Stopped at an op whose undo window ends at [atMs]; flush again then. */
    data class Waiting(val atMs: Long) : FlushResult
    /** Offline or server error; retry with backoff. */
    data class Retry(val error: Throwable) : FlushResult
    /** 401; ops kept until the user signs in again. */
    data object Unauthorized : FlushResult
}

/**
 * Sends queued task writes FIFO. Successful ops update the cache with the server's copy;
 * retryable failures stop the flush (order matters); permanent failures (4xx) drop the op,
 * report on [errors], and let the next refresh restore the server truth.
 */
@Singleton
class TaskOutbox @Inject constructor(
    private val api: ApiService,
    private val taskDao: TaskDao,
    private val outboxDao: OutboxDao,
    private val idMapDao: IdMapDao,
    private val tx: DbTransactor,
    private val gson: Gson,
    private val clock: Clock
) {
    private val mutex = Mutex()

    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Human-readable messages for writes the server rejected. */
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    suspend fun enqueue(type: String, taskId: String, payload: Any, delayMs: Long = 0) {
        val now = clock.millis()
        outboxDao.insert(
            OutboxEntity(
                type = type,
                taskId = taskId,
                payload = gson.toJson(payload),
                createdAt = now,
                notBefore = if (delayMs > 0) now + delayMs else 0
            )
        )
    }

    /**
     * Runs [block] while no flush is in progress (and none can start). Use it for reads that
     * must not interleave with a flush, e.g. fetch + merge in a refresh, or undoing a delete.
     */
    suspend fun <T> locked(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun flush(): FlushResult = mutex.withLock {
        while (true) {
            val op = outboxDao.getAll().firstOrNull() ?: return FlushResult.Done
            if (op.notBefore > clock.millis()) return FlushResult.Waiting(op.notBefore)
            try {
                send(op)
                outboxDao.delete(op.id)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val error = t.toApiError()
                when {
                    error is ApiError.Unauthorized -> return FlushResult.Unauthorized
                    error.isRetryable -> {
                        outboxDao.update(op.copy(attempts = op.attempts + 1, lastError = error.message))
                        return FlushResult.Retry(error)
                    }
                    else -> dropFailed(op, error)
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        FlushResult.Done
    }

    /** Server id for [id] if it was a local id that has been created already. */
    suspend fun resolveId(id: String): String =
        if (isLocalId(id)) idMapDao.serverIdFor(id) ?: id else id

    private suspend fun send(op: OutboxEntity) {
        val taskId = resolveId(op.taskId)
        when (op.type) {
            OutboxOp.CREATE -> {
                val body = gson.fromJson(op.payload, TaskCreate::class.java)
                val parentId = body.parentId?.let { resolveId(it) }
                if (parentId != null && isLocalId(parentId)) throw UnresolvedLocalId(parentId)
                val created = api.createTask(body.copy(parentId = parentId))
                onCreated(localId = op.taskId, server = created)
            }
            OutboxOp.UPDATE -> {
                requireServerId(taskId)
                val body = gson.fromJson(op.payload, TaskUpdate::class.java)
                applyServerCopy(op, api.updateTask(taskId, body))
            }
            OutboxOp.DELETE -> {
                if (isLocalId(taskId)) {
                    // Never reached the server: nothing to delete remotely.
                    taskDao.deleteByIds(listOf(taskId))
                    return
                }
                try {
                    api.deleteTask(taskId).requireSuccess()
                } catch (e: Throwable) {
                    if (e.toApiError() !is ApiError.NotFound) throw e
                }
                val children = taskDao.getChildren(taskId).map { it.id }
                taskDao.deleteByIds(children + taskId)
            }
            OutboxOp.MOVE -> {
                requireServerId(taskId)
                val body = gson.fromJson(op.payload, TaskMove::class.java)
                val parentId = body.parentId?.let { resolveId(it) }
                if (parentId != null && isLocalId(parentId)) throw UnresolvedLocalId(parentId)
                applyServerCopy(op, api.moveTask(taskId, body.copy(parentId = parentId)))
            }
            OutboxOp.REORDER -> {
                val items: List<TaskReorderItem> = gson.fromJson(op.payload, REORDER_TYPE)
                val resolved = items.map { it.copy(id = resolveId(it.id)) }.filterNot { isLocalId(it.id) }
                if (resolved.isNotEmpty()) {
                    val result = api.reorderTasks(resolved)
                    val stillPending = outboxDao.pendingTaskIds().toSet() - op.taskId
                    val rows = result.flatMap { listOf(it) + it.subtasks.orEmpty() }
                        .filter { it.id !in stillPending }
                    if (rows.isNotEmpty()) {
                        val existing = rows.mapNotNull { taskDao.getById(it.id) }.associateBy { it.id }
                        taskDao.upsert(rows.map { dto ->
                            dto.toEntity().copy(hidden = existing[dto.id]?.hidden ?: false)
                        })
                    }
                }
            }
            else -> Unit // unknown op from a newer version: drop
        }
    }

    private suspend fun onCreated(localId: String, server: TaskDto) = tx.run {
        idMapDao.insert(IdMapEntity(localId, server.id))
        val local = taskDao.getById(localId)
        outboxDao.retarget(localId, server.id)
        taskDao.reparent(localId, server.id)
        taskDao.deleteByIds(listOf(localId))
        // Later ops for this task (now retargeted) still need sending: keep local fields.
        val morePending = outboxDao.getForTask(server.id).any { it.type != OutboxOp.CREATE }
        val row = if (morePending && local != null) {
            local.copy(id = server.id, createdAt = server.createdAt, pendingSync = true)
        } else {
            server.toEntity().copy(hidden = local?.hidden ?: false)
        }
        taskDao.upsert(listOf(row))
    }

    /** Replace the local row with the server copy unless more ops for it are queued. */
    private suspend fun applyServerCopy(op: OutboxEntity, server: TaskDto) = tx.run {
        val others = outboxDao.getForTask(op.taskId).filter { it.id != op.id }
        if (others.isEmpty()) {
            val local = taskDao.getById(server.id)
            taskDao.upsert(listOf(server.toEntity().copy(hidden = local?.hidden ?: false)))
        }
    }

    private suspend fun dropFailed(op: OutboxEntity, error: ApiError) {
        tx.run {
            outboxDao.delete(op.id)
            val id = resolveId(op.taskId)
            val remaining = outboxDao.getForTask(op.taskId)
            if (op.type == OutboxOp.CREATE) {
                // The task never made it; drop it and anything queued for it.
                remaining.forEach { outboxDao.delete(it.id) }
                val children = taskDao.getChildren(id).map { it.id }
                taskDao.deleteByIds(children + id)
            } else if (op.type == OutboxOp.REORDER) {
                // The payload covers every reordered task, not just the keyed one: clear the
                // pending flag on each that has nothing else queued.
                val pending = outboxDao.pendingTaskIds().map { resolveId(it) }.toSet()
                val items: List<TaskReorderItem> = runCatching<List<TaskReorderItem>> {
                    gson.fromJson(op.payload, REORDER_TYPE)
                }.getOrDefault(emptyList())
                (items.map { resolveId(it.id) } + id).distinct().filter { it !in pending }.forEach { tid ->
                    taskDao.getById(tid)?.let { taskDao.upsert(listOf(it.copy(pendingSync = false))) }
                }
            } else if (remaining.isEmpty()) {
                taskDao.getById(id)?.let { taskDao.upsert(listOf(it.copy(pendingSync = false, hidden = false))) }
            }
        }
        _errors.tryEmit(
            when (op.type) {
                OutboxOp.CREATE -> "Couldn't save a new todo: ${error.message}"
                OutboxOp.DELETE -> "Couldn't delete a todo: ${error.message}"
                else -> "Couldn't save a change: ${error.message}"
            }
        )
    }

    private fun requireServerId(id: String) {
        if (isLocalId(id)) throw UnresolvedLocalId(id)
    }

    /** A local id whose CREATE failed permanently; the op can never be sent. */
    private class UnresolvedLocalId(id: String) : IllegalStateException("Unknown local task $id")

    private companion object {
        // Not `object : TypeToken<...>() {}`: R8 full mode strips the anonymous class's generic
        // signature and Gson then throws at class init (release crash at startup).
        val REORDER_TYPE: Type = TypeToken.getParameterized(List::class.java, TaskReorderItem::class.java).type
    }
}

/** Something that can trigger an outbox flush soon (in-process, with a WorkManager fallback). */
interface FlushRequester {
    fun requestFlush()
}
