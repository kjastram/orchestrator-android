package com.orchestrator.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local cache of a task (top-level or subtask; subtasks have [parentId]).
 * Ids starting with [LOCAL_ID_PREFIX] were created offline and have not reached the server yet.
 * [pendingSync] = local edits not yet confirmed by the server (server refresh won't overwrite).
 * [hidden] = deleted locally (pending DELETE, or inside the undo window).
 */
@Entity(tableName = "tasks", indices = [Index("parentId"), Index("dueDate")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String? = null,
    val status: String = "todo",
    val dueDate: String? = null,      // YYYY-MM-DD
    val dueTime: String? = null,      // HH:MM
    val completedAt: String? = null,  // ISO datetime
    val categoryId: String? = null,
    val parentId: String? = null,
    val position: Int = 0,
    val createdAt: String? = null,
    val updatedAt: String? = null,
    val pendingSync: Boolean = false,
    val hidden: Boolean = false
)

const val LOCAL_ID_PREFIX = "local-"

fun isLocalId(id: String): Boolean = id.startsWith(LOCAL_ID_PREFIX)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val position: Int = 0,
    val taskCount: Int = 0,
    val createdAt: String? = null
)

@Entity(tableName = "calendars")
data class CalendarEntity(
    @PrimaryKey val id: String,
    val accountId: String,
    val accountEmail: String? = null,
    val googleId: String? = null,
    val name: String,
    val color: String,
    val primary: Boolean = false,
    val writable: Boolean = false,
    val visible: Boolean = true
)

/**
 * Cached event instance. [startMs]/[endMs] are epoch millis used for range queries; for all-day
 * events they are local midnight of start_date / end_date (exclusive) in the device zone.
 */
@Entity(
    tableName = "events",
    primaryKeys = ["calendarId", "id"],
    indices = [Index("startMs"), Index("endMs")]
)
data class EventEntity(
    val id: String,
    val calendarId: String,
    val title: String,
    val description: String? = null,
    val location: String? = null,
    val allDay: Boolean = false,
    val start: String? = null,
    val end: String? = null,
    val startDate: String? = null,
    val endDate: String? = null,
    val startMs: Long,
    val endMs: Long,
    val color: String? = null,
    val status: String = "confirmed",
    val responseStatus: String? = null,
    val recurring: Boolean = false,
    val htmlLink: String? = null,
    val meetLink: String? = null,
    val reminders: String = "", // comma-separated minutes
    val taskId: String? = null,
    val updated: String? = null
)

@Entity(tableName = "suggestions")
data class SuggestionEntity(
    @PrimaryKey val id: String,
    val taskId: String,
    val notifyAt: String,
    val notifyAtMs: Long,
    val slotStart: String? = null,
    val slotEnd: String? = null,
    val message: String,
    val reason: String? = null,
    val status: String,
    val createdAt: String? = null,
    val respondedAt: String? = null,
    val eventId: String? = null,
    val eventCalendarId: String? = null,
    val taskTitle: String? = null,
    val taskDueDate: String? = null
)

/** Pending task write, sent FIFO by [com.orchestrator.app.data.sync.TaskOutbox]. */
@Entity(tableName = "outbox", indices = [Index("taskId")])
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,          // see OutboxOp
    val taskId: String,        // may be a local id until its CREATE is sent
    val payload: String,       // JSON of TaskCreate / TaskUpdate / List<TaskReorderItem> / TaskMove
    val createdAt: Long,
    val notBefore: Long = 0,   // epoch ms; ops wait until then (delete undo window)
    val attempts: Int = 0,
    val lastError: String? = null
)

object OutboxOp {
    const val CREATE = "create"
    const val UPDATE = "update"
    const val DELETE = "delete"
    const val REORDER = "reorder"
    const val MOVE = "move"
}

/** local id -> server id, recorded when an offline CREATE lands. */
@Entity(tableName = "id_map")
data class IdMapEntity(
    @PrimaryKey val localId: String,
    val serverId: String
)
