package com.orchestrator.app.data.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Domain models exposed by the repositories. UI code should use these, not DTOs/entities. */

enum class TaskStatus(val wire: String) {
    TODO("todo"), IN_PROGRESS("in_progress"), DONE("done");

    companion object {
        fun fromWire(value: String?): TaskStatus = entries.firstOrNull { it.wire == value } ?: TODO
    }
}

data class Task(
    val id: String,
    val title: String,
    val description: String?,
    val status: TaskStatus,
    val dueDate: LocalDate?,
    val dueTime: LocalTime?,
    val completedAt: Instant?,
    val categoryId: String?,
    val parentId: String?,
    val position: Int,
    val createdAt: Instant?,
    val updatedAt: Instant?,
    /** Local edits not yet confirmed by the server. */
    val pendingSync: Boolean,
    /** Only filled on top-level tasks from [com.orchestrator.app.data.repository.TaskRepository.tasks]. */
    val subtasks: List<Task> = emptyList()
) {
    val isDone: Boolean get() = status == TaskStatus.DONE
    val isSubtask: Boolean get() = parentId != null
    /** Created offline, not on the server yet. */
    val isLocalOnly: Boolean get() = id.startsWith(com.orchestrator.app.data.db.LOCAL_ID_PREFIX)

    /** Due moment: [dueTime] on [dueDate], or [defaultTime] when no time is set. */
    fun dueAt(defaultTime: LocalTime = LocalTime.of(9, 0), zone: ZoneId = ZoneId.systemDefault()): Instant? =
        dueDate?.let { LocalDateTime.of(it, dueTime ?: defaultTime).atZone(zone).toInstant() }
}

/** Partial task edit. Null = unchanged; use the `clearX` flags to remove a value. */
data class TaskChanges(
    val title: String? = null,
    val description: String? = null,
    val clearDescription: Boolean = false,
    val status: TaskStatus? = null,
    val dueDate: LocalDate? = null,
    val clearDueDate: Boolean = false,
    val dueTime: LocalTime? = null,
    val clearDueTime: Boolean = false,
    val categoryId: String? = null,
    val clearCategory: Boolean = false,
    val position: Int? = null
)

data class TaskCategory(
    val id: String,
    val name: String,
    val position: Int,
    val taskCount: Int
)

data class GoogleAccount(
    val id: String,
    val email: String,
    val lastError: String?
) {
    val needsReauth: Boolean get() = lastError != null
}

data class UserCalendar(
    val id: String,
    val accountId: String,
    val accountEmail: String?,
    val name: String,
    /** ARGB, use `Color(color)` in Compose. */
    val color: Int,
    val primary: Boolean,
    val writable: Boolean,
    val visible: Boolean
)

data class CalendarEvent(
    val id: String,
    val calendarId: String,
    val title: String,
    val description: String?,
    val location: String?,
    val allDay: Boolean,
    /** Timed: real start/end. All-day: local midnight of [startDate] / [endDateExclusive]. */
    val start: Instant,
    val end: Instant,
    val startDate: LocalDate?,
    val endDateExclusive: LocalDate?,
    /** ARGB. */
    val color: Int,
    val status: String,
    val responseStatus: String?,
    val recurring: Boolean,
    val htmlLink: String?,
    val meetLink: String?,
    val reminders: List<Int>,
    val taskId: String?,
    val updated: Instant?
) {
    val isCancelled: Boolean get() = status == "cancelled"
    val isDeclined: Boolean get() = responseStatus == "declined"
}

/** Input for creating/updating an event. Use [allDay] with dates, otherwise instants. */
data class EventDraft(
    val calendarId: String,
    val title: String,
    val description: String? = null,
    val location: String? = null,
    val allDay: Boolean = false,
    val start: Instant? = null,
    val end: Instant? = null,
    val startDate: LocalDate? = null,
    val endDateExclusive: LocalDate? = null,
    /** null = calendar default reminders. */
    val reminders: List<Int>? = null,
    val taskId: String? = null
)

data class CalendarError(val calendarId: String, val message: String)

data class TimeRange(val start: Instant, val end: Instant) {
    companion object {
        /** [from] 00:00 to the start of the day after [toInclusive], in [zone]. */
        fun ofDays(from: LocalDate, toInclusive: LocalDate, zone: ZoneId = ZoneId.systemDefault()) =
            TimeRange(
                from.atStartOfDay(zone).toInstant(),
                toInclusive.plusDays(1).atStartOfDay(zone).toInstant()
            )
    }
}

enum class SuggestionStatus(val wire: String) {
    PENDING("pending"), DELIVERED("delivered"), ACCEPTED("accepted"),
    DISMISSED("dismissed"), SNOOZED("snoozed"), EXPIRED("expired");

    companion object {
        fun fromWire(value: String?): SuggestionStatus =
            entries.firstOrNull { it.wire == value } ?: PENDING
    }
}

data class Suggestion(
    val id: String,
    val taskId: String,
    val notifyAt: Instant,
    val slotStart: Instant?,
    val slotEnd: Instant?,
    /** Notification body (<= 120 chars). */
    val message: String,
    val reason: String?,
    val status: SuggestionStatus,
    val eventId: String?,
    val eventCalendarId: String?,
    val taskTitle: String?,
    val taskDueDate: LocalDate?
)
