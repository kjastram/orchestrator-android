package com.orchestrator.app.notification

import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.SuggestionStatus
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.data.store.NotificationPrefs
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

enum class NotificationKind { EVENT, TODO, SUGGESTION }

/**
 * One alarm to set. [key] is stable for the same item and fire time, so re-planning gives the
 * same keys (idempotent) and a changed time gives a new key (the old one gets cancelled).
 */
data class PlannedNotification(
    val key: String,
    val kind: NotificationKind,
    val fireAt: Instant,
    /** Event: calendar id. */
    val calendarId: String? = null,
    /** Event id, task id or suggestion id. */
    val itemId: String
)

/** Pure planning: which notifications fire in the next [horizon]. Unit-tested with a fixed clock. */
object NotificationPlanner {

    val HORIZON: Duration = Duration.ofHours(48)

    /** Event/todo reminders missed by up to this much (phone asleep, late sync) still fire now. */
    val GRACE: Duration = Duration.ofMinutes(10)

    /** Suggestions stay useful longer (the backend expires them after 24 h). */
    val SUGGESTION_GRACE: Duration = Duration.ofHours(6)

    /** How far ahead events must be loaded so every reminder inside [HORIZON] is seen. */
    val EVENT_LOOKAHEAD: Duration = HORIZON.plusDays(29)

    fun plan(
        now: Instant,
        zone: ZoneId,
        prefs: NotificationPrefs,
        events: List<CalendarEvent>,
        visibleCalendarIds: Set<String>,
        tasks: List<Task>,
        suggestions: List<Suggestion>,
        /** Local "Snooze 1h" on todo notifications: task id -> new fire time. */
        todoSnoozes: Map<String, Instant> = emptyMap(),
        /** Keys that already fired; never fire twice. */
        fired: Set<String> = emptySet()
    ): List<PlannedNotification> {
        val end = now.plus(HORIZON)
        val out = LinkedHashMap<String, PlannedNotification>()

        fun add(p: PlannedNotification, grace: Duration) {
            if (p.key in fired) return
            if (p.fireAt.isBefore(now.minus(grace)) || p.fireAt.isAfter(end)) return
            out.putIfAbsent(p.key, p)
        }

        if (prefs.eventReminders) {
            for (e in events) {
                if (e.calendarId !in visibleCalendarIds || e.isCancelled || e.isDeclined) continue
                val start = eventStart(e, zone)
                for (minutes in e.reminders.distinct()) {
                    if (minutes < 0) continue
                    val at = start.minus(Duration.ofMinutes(minutes.toLong()))
                    add(
                        PlannedNotification(
                            key = "event:${e.calendarId}:${e.id}:${start.toEpochMilli()}:$minutes",
                            kind = NotificationKind.EVENT,
                            fireAt = at,
                            calendarId = e.calendarId,
                            itemId = e.id
                        ),
                        GRACE
                    )
                }
            }
        }

        if (prefs.todoReminders) {
            for (t in tasks) {
                if (t.isDone) continue
                val date = t.dueDate ?: continue
                val at = LocalDateTime.of(date, t.dueTime ?: prefs.todoDefaultTime).atZone(zone).toInstant()
                add(
                    PlannedNotification(todoKey(t.id, at), NotificationKind.TODO, at, itemId = t.id),
                    GRACE
                )
                todoSnoozes[t.id]?.let { snoozedAt ->
                    add(
                        PlannedNotification(
                            "${todoKey(t.id, snoozedAt)}:snooze",
                            NotificationKind.TODO,
                            snoozedAt,
                            itemId = t.id
                        ),
                        GRACE
                    )
                }
            }
        }

        if (prefs.suggestions) {
            for (s in suggestions) {
                if (s.status != SuggestionStatus.PENDING && s.status != SuggestionStatus.SNOOZED) continue
                add(
                    PlannedNotification(
                        key = "suggestion:${s.id}:${s.notifyAt.toEpochMilli()}",
                        kind = NotificationKind.SUGGESTION,
                        fireAt = s.notifyAt,
                        itemId = s.id
                    ),
                    SUGGESTION_GRACE
                )
            }
        }

        return out.values.sortedBy { it.fireAt }
    }

    /**
     * Timed events: the real start. All-day events: local midnight of the start date in [zone]
     * (Google's all-day reminders count back from midnight), recomputed so a timezone change or
     * DST shift moves the reminder with the wall clock.
     */
    fun eventStart(e: CalendarEvent, zone: ZoneId): Instant =
        if (e.allDay && e.startDate != null) e.startDate.atStartOfDay(zone).toInstant() else e.start

    private fun todoKey(taskId: String, at: Instant) = "todo:$taskId:${at.toEpochMilli()}"

    /** Stable notification id per item, so a later reminder replaces an earlier one. */
    fun notificationId(kind: NotificationKind, itemId: String, calendarId: String? = null): Int = when (kind) {
        NotificationKind.EVENT -> "event:$calendarId:$itemId".hashCode()
        NotificationKind.TODO -> "todo:$itemId".hashCode()
        NotificationKind.SUGGESTION -> "suggestion:$itemId".hashCode()
    }
}
