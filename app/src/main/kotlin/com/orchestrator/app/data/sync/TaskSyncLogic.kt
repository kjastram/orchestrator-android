package com.orchestrator.app.data.sync

import com.orchestrator.app.data.db.TaskEntity
import com.orchestrator.app.data.db.isLocalId
import com.orchestrator.app.data.model.TaskChanges
import com.orchestrator.app.data.model.TaskStatus
import com.orchestrator.app.data.model.TaskUpdate
import com.orchestrator.app.util.DateTimes
import java.time.Instant

/** Pure task sync rules, kept free of Android/Room so they are unit-tested on the JVM. */
object TaskSyncLogic {

    data class MergePlan(val upserts: List<TaskEntity>, val deleteIds: List<String>)

    /**
     * Merge a full server snapshot into the local cache.
     * - Server rows overwrite local rows unless the task has unsent local changes
     *   ([pendingTaskIds] from the outbox, or [TaskEntity.pendingSync]).
     * - Local rows missing from the server are deleted, except local-only ids and rows with
     *   unsent changes.
     */
    fun planMerge(
        local: List<TaskEntity>,
        server: List<TaskEntity>,
        pendingTaskIds: Set<String>
    ): MergePlan {
        val localById = local.associateBy { it.id }
        val serverIds = server.mapTo(HashSet()) { it.id }
        fun hasLocalChanges(id: String) = id in pendingTaskIds || localById[id]?.pendingSync == true

        val upserts = server.filterNot { hasLocalChanges(it.id) }
        val deletes = local
            .filter { it.id !in serverIds && !isLocalId(it.id) && !hasLocalChanges(it.id) }
            .map { it.id }
        return MergePlan(upserts, deletes)
    }

    /** Wire PATCH body for [changes]; nulls go through `clear` because Gson drops nulls. */
    fun toTaskUpdate(changes: TaskChanges): TaskUpdate {
        val clear = buildList {
            if (changes.clearDescription) add("description")
            if (changes.clearDueDate) add("due_date")
            if (changes.clearDueTime && !changes.clearDueDate) add("due_time")
            if (changes.clearCategory) add("category_id")
        }
        return TaskUpdate(
            title = changes.title,
            description = changes.description.takeUnless { changes.clearDescription },
            status = changes.status?.wire,
            dueDate = changes.dueDate?.takeUnless { changes.clearDueDate }?.let(DateTimes::formatDate),
            dueTime = changes.dueTime
                ?.takeUnless { changes.clearDueTime || changes.clearDueDate }
                ?.let(DateTimes::formatTime),
            categoryId = changes.categoryId.takeUnless { changes.clearCategory },
            position = changes.position,
            clear = clear.ifEmpty { null }
        )
    }

    /** Optimistic local application of [changes]; mirrors the backend rules. */
    fun applyChanges(entity: TaskEntity, changes: TaskChanges, now: Instant): TaskEntity {
        var e = entity
        changes.title?.let { e = e.copy(title = it) }
        if (changes.clearDescription) e = e.copy(description = null)
        else changes.description?.let { e = e.copy(description = it) }
        if (changes.clearDueDate) e = e.copy(dueDate = null, dueTime = null)
        else changes.dueDate?.let { e = e.copy(dueDate = DateTimes.formatDate(it)) }
        if (changes.clearDueTime) e = e.copy(dueTime = null)
        else if (!changes.clearDueDate) changes.dueTime?.let { e = e.copy(dueTime = DateTimes.formatTime(it)) }
        if (changes.clearCategory) e = e.copy(categoryId = null)
        else changes.categoryId?.let { e = e.copy(categoryId = it) }
        changes.position?.let { e = e.copy(position = it) }
        changes.status?.let { status ->
            val wasDone = e.status == TaskStatus.DONE.wire
            e = e.copy(
                status = status.wire,
                completedAt = when {
                    status == TaskStatus.DONE && !wasDone -> DateTimes.formatInstant(now)
                    status == TaskStatus.DONE -> e.completedAt
                    else -> null
                }
            )
        }
        return e.copy(updatedAt = DateTimes.formatInstant(now), pendingSync = true)
    }
}
