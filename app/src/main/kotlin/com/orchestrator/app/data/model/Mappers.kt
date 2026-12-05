package com.orchestrator.app.data.model

import com.orchestrator.app.data.db.CalendarEntity
import com.orchestrator.app.data.db.CategoryEntity
import com.orchestrator.app.data.db.EventEntity
import com.orchestrator.app.data.db.SuggestionEntity
import com.orchestrator.app.data.db.TaskEntity
import com.orchestrator.app.util.DateTimes
import java.time.ZoneId

// ---- Tasks ----

/** Flattens a server task (with nested subtasks) into entity rows. */
fun TaskDto.toEntities(): List<TaskEntity> =
    listOf(toEntity()) + subtasks.orEmpty().map { it.copy(parentId = it.parentId ?: id).toEntity() }

fun TaskDto.toEntity(): TaskEntity = TaskEntity(
    id = id,
    title = title,
    description = description,
    status = status,
    dueDate = dueDate,
    dueTime = dueTime?.take(5),
    completedAt = completedAt,
    categoryId = categoryId,
    parentId = parentId,
    position = position,
    createdAt = createdAt,
    updatedAt = updatedAt,
    pendingSync = false,
    hidden = false
)

fun TaskEntity.toDomain(subtasks: List<Task> = emptyList()): Task = Task(
    id = id,
    title = title,
    description = description,
    status = TaskStatus.fromWire(status),
    dueDate = DateTimes.parseDate(dueDate),
    dueTime = DateTimes.parseTime(dueTime),
    completedAt = DateTimes.parseInstant(completedAt),
    categoryId = categoryId,
    parentId = parentId,
    position = position,
    createdAt = DateTimes.parseInstant(createdAt),
    updatedAt = DateTimes.parseInstant(updatedAt),
    pendingSync = pendingSync,
    subtasks = subtasks
)

/**
 * Builds the visible task tree: top-level tasks sorted by position with their subtasks nested.
 * Hidden rows and the children of hidden parents are dropped. Orphan subtasks (parent not in the
 * cache) are shown as top-level so nothing silently disappears.
 */
fun buildTaskTree(rows: List<TaskEntity>): List<Task> {
    val visible = rows.filterNot { it.hidden }
    val visibleIds = visible.mapTo(HashSet()) { it.id }
    val hiddenIds = rows.filter { it.hidden }.mapTo(HashSet()) { it.id }
    val children = visible
        .filter { it.parentId != null && it.parentId in visibleIds }
        .groupBy { it.parentId!! }
    return visible
        .filter { it.parentId == null || (it.parentId !in visibleIds && it.parentId !in hiddenIds) }
        .sortedWith(compareBy<TaskEntity> { it.position }.thenBy { it.createdAt ?: "" })
        .map { parent ->
            parent.toDomain(
                subtasks = children[parent.id].orEmpty()
                    .sortedWith(compareBy<TaskEntity> { it.position }.thenBy { it.createdAt ?: "" })
                    .map { it.toDomain() }
            )
        }
}

/** All visible tasks (top-level and subtasks) as a flat list, without nesting. */
fun visibleFlat(rows: List<TaskEntity>): List<Task> {
    val hiddenIds = rows.filter { it.hidden }.mapTo(HashSet()) { it.id }
    return rows.filter { !it.hidden && it.parentId !in hiddenIds }.map { it.toDomain() }
}

// ---- Categories ----

fun CategoryDto.toEntity() = CategoryEntity(id, name, position, taskCount, createdAt)

fun CategoryEntity.toDomain() = TaskCategory(id, name, position, taskCount)

// ---- Accounts / calendars ----

fun GoogleAccountDto.toDomain() = GoogleAccount(id, email, lastError)

fun CalendarDto.toEntity() = CalendarEntity(
    id = id,
    accountId = accountId,
    accountEmail = accountEmail,
    googleId = googleId,
    name = name,
    color = color,
    primary = primary,
    writable = writable,
    visible = visible
)

fun CalendarEntity.toDomain() = UserCalendar(
    id = id,
    accountId = accountId,
    accountEmail = accountEmail,
    name = name,
    color = parseHexColor(color),
    primary = primary,
    writable = writable,
    visible = visible
)

/** `#rrggbb` / `#aarrggbb` -> ARGB int. Falls back to Google blue. */
fun parseHexColor(hex: String?): Int {
    val clean = hex?.removePrefix("#") ?: return DEFAULT_EVENT_COLOR
    val value = clean.toLongOrNull(16) ?: return DEFAULT_EVENT_COLOR
    return when (clean.length) {
        6 -> (0xFF000000 or value).toInt()
        8 -> value.toInt()
        else -> DEFAULT_EVENT_COLOR
    }
}

const val DEFAULT_EVENT_COLOR: Int = 0xFF4285F4.toInt()

// ---- Events ----

/** Returns null for events without usable times. */
fun EventDto.toEntity(zone: ZoneId = ZoneId.systemDefault()): EventEntity? {
    val (startMs, endMs) = if (allDay) {
        val s = DateTimes.parseDate(startDate) ?: return null
        val e = DateTimes.parseDate(endDate) ?: s.plusDays(1)
        DateTimes.startOfDay(s, zone).toEpochMilli() to DateTimes.startOfDay(e, zone).toEpochMilli()
    } else {
        val s = DateTimes.parseInstant(start) ?: return null
        val e = DateTimes.parseInstant(end) ?: s
        s.toEpochMilli() to e.toEpochMilli()
    }
    return EventEntity(
        id = id,
        calendarId = calendarId,
        title = title,
        description = description,
        location = location,
        allDay = allDay,
        start = start,
        end = end,
        startDate = startDate,
        endDate = endDate,
        startMs = startMs,
        endMs = maxOf(endMs, startMs),
        color = color,
        status = status,
        responseStatus = responseStatus,
        recurring = recurring,
        htmlLink = htmlLink,
        meetLink = meetLink,
        reminders = reminders.orEmpty().joinToString(","),
        taskId = taskId,
        updated = updated
    )
}

fun EventEntity.toDomain() = CalendarEvent(
    id = id,
    calendarId = calendarId,
    title = title,
    description = description,
    location = location,
    allDay = allDay,
    start = java.time.Instant.ofEpochMilli(startMs),
    end = java.time.Instant.ofEpochMilli(endMs),
    startDate = DateTimes.parseDate(startDate),
    endDateExclusive = DateTimes.parseDate(endDate),
    color = parseHexColor(color),
    status = status,
    responseStatus = responseStatus,
    recurring = recurring,
    htmlLink = htmlLink,
    meetLink = meetLink,
    reminders = reminders.split(",").mapNotNull { it.trim().toIntOrNull() },
    taskId = taskId,
    updated = DateTimes.parseInstant(updated)
)

fun EventDraft.toWrite(zone: ZoneId = ZoneId.systemDefault()) = EventWrite(
    calendarId = calendarId,
    title = title,
    description = description,
    location = location,
    allDay = allDay,
    start = if (allDay) null else start?.let { DateTimes.formatInstant(it, zone) },
    end = if (allDay) null else end?.let { DateTimes.formatInstant(it, zone) },
    startDate = if (allDay) startDate?.toString() else null,
    endDate = if (allDay) (endDateExclusive ?: startDate?.plusDays(1))?.toString() else null,
    reminders = reminders,
    taskId = taskId
)

// ---- Suggestions ----

fun SuggestionDto.toEntity(): SuggestionEntity = SuggestionEntity(
    id = id,
    taskId = taskId,
    notifyAt = notifyAt,
    notifyAtMs = DateTimes.parseInstant(notifyAt)?.toEpochMilli() ?: 0L,
    slotStart = slotStart,
    slotEnd = slotEnd,
    message = message,
    reason = reason,
    status = status,
    createdAt = createdAt,
    respondedAt = respondedAt,
    eventId = eventId,
    eventCalendarId = eventCalendarId,
    taskTitle = task?.title,
    taskDueDate = task?.dueDate
)

fun SuggestionEntity.toDomain() = Suggestion(
    id = id,
    taskId = taskId,
    notifyAt = java.time.Instant.ofEpochMilli(notifyAtMs),
    slotStart = DateTimes.parseInstant(slotStart),
    slotEnd = DateTimes.parseInstant(slotEnd),
    message = message,
    reason = reason,
    status = SuggestionStatus.fromWire(status),
    eventId = eventId,
    eventCalendarId = eventCalendarId,
    taskTitle = taskTitle,
    taskDueDate = DateTimes.parseDate(taskDueDate)
)
