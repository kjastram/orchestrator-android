package com.orchestrator.app.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.orchestrator.app.R
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.Task
import com.orchestrator.app.nav.DeepLinks
import com.orchestrator.app.ui.components.DateLabels
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Channels and the notifications themselves (events, todos, suggestions). */
@Singleton
class NotificationPoster @Inject constructor(@ApplicationContext private val context: Context) {

    private val nm get() = context.getSystemService(NotificationManager::class.java)

    fun ensureChannels() {
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_EVENTS, "Event reminders", NotificationManager.IMPORTANCE_HIGH)
                    .apply { description = "Reminders before calendar events" },
                NotificationChannel(CHANNEL_TODOS, "Todo reminders", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "When a todo is due" },
                NotificationChannel(CHANNEL_SUGGESTIONS, "Suggestions", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Nudges to schedule todos that are slipping" },
                NotificationChannel(CHANNEL_SYNC, "Sync", NotificationManager.IMPORTANCE_MIN)
                    .apply { description = "Shown briefly on older Android versions while syncing" },
                NotificationChannel(CHANNEL_ACCOUNT, "Account", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "When you need to sign in again" }
            )
        )
        // The v2 channel is gone; remove it so it doesn't linger in system settings.
        nm.deleteNotificationChannel(LEGACY_CHANNEL)
    }

    fun canPost(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED)

    // ---- Events ----

    fun postEvent(event: CalendarEvent, minutesBefore: Int, zone: ZoneId = ZoneId.systemDefault()) {
        val id = NotificationPlanner.notificationId(NotificationKind.EVENT, event.id, event.calendarId)
        val open = activityIntent(DeepLinks.event(event.calendarId, event.id), id)
        val text = listOfNotNull(eventTimeLabel(event, zone), event.location?.takeIf { it.isNotBlank() })
            .joinToString(" · ")
        val b = base(CHANNEL_EVENTS, TAG_EVENT, event.id, GROUP_EVENTS)
            .setContentTitle(event.title)
            .setContentText(text)
            .setSubText(startsInLabel(event, minutesBefore))
            .setColor(event.color)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .addAction(0, "Open", open)
        event.description?.takeIf { it.isNotBlank() }?.let {
            b.setStyle(NotificationCompat.BigTextStyle().bigText("$text\n${it.take(300)}"))
        }
        event.meetLink?.let { link ->
            val join = PendingIntent.getActivity(
                context, id, Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "Join", join)
        }
        notify(TAG_EVENT, id, b, event.calendarId)
    }

    private fun eventTimeLabel(e: CalendarEvent, zone: ZoneId): String =
        if (e.allDay) {
            val start = e.startDate ?: LocalDate.ofInstant(e.start, zone)
            val days = e.endDateExclusive?.let { java.time.temporal.ChronoUnit.DAYS.between(start, it) } ?: 1
            "All day · " + DateLabels.friendlyDate(start, LocalDate.now(zone)) +
                if (days > 1) " ($days days)" else ""
        } else {
            DateUtils.formatDateRange(
                context, e.start.toEpochMilli(), e.end.toEpochMilli(),
                DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL or
                    (if (LocalDate.ofInstant(e.start, zone) != LocalDate.now(zone)) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY else 0)
            )
        }

    private fun startsInLabel(e: CalendarEvent, minutesBefore: Int): String? = when {
        e.allDay -> null
        minutesBefore == 0 -> "Now"
        minutesBefore < 60 -> "In $minutesBefore min"
        minutesBefore % 60 == 0 && minutesBefore < 24 * 60 -> "In ${minutesBefore / 60} h"
        else -> null
    }

    // ---- Todos ----

    fun postTodo(task: Task, zone: ZoneId = ZoneId.systemDefault()) {
        val id = NotificationPlanner.notificationId(NotificationKind.TODO, task.id)
        val open = activityIntent(DeepLinks.todo(task.id), id)
        val due = task.dueDate?.let { date ->
            "Due " + DateLabels.friendlyDate(date, LocalDate.now(zone)).replaceFirstChar { it.lowercase() }
                .let { if (it == "today" || it == "tomorrow" || it == "yesterday") it else "on $it" } +
                (task.dueTime?.let { " at " + DateLabels.friendlyTime(it, DateFormat.is24HourFormat(context)) } ?: "")
        } ?: "Due"
        val b = base(CHANNEL_TODOS, TAG_TODO, task.id, GROUP_TODOS)
            .setContentTitle(task.title)
            .setContentText(due)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .addAction(0, "Done", actionIntent(NotificationActionReceiver.ACTION_TODO_DONE, task.id))
            .addAction(0, "Snooze 1h", actionIntent(NotificationActionReceiver.ACTION_TODO_SNOOZE, task.id))
        task.description?.takeIf { it.isNotBlank() }?.let {
            b.setStyle(NotificationCompat.BigTextStyle().bigText("$due\n${it.take(300)}"))
        }
        notify(TAG_TODO, id, b)
    }

    // ---- Suggestions ----

    fun postSuggestion(s: Suggestion, zone: ZoneId = ZoneId.systemDefault()) {
        val id = NotificationPlanner.notificationId(NotificationKind.SUGGESTION, s.id)
        val open = activityIntent(DeepLinks.suggestion(s.id), id)
        val slot = s.slotStart?.let { "Suggested: " + slotLabel(it, s.slotEnd, zone) }
        val big = listOfNotNull(s.message, slot).joinToString("\n")
        val b = base(CHANNEL_SUGGESTIONS, TAG_SUGGESTION, s.id, GROUP_SUGGESTIONS)
            .setContentTitle(s.taskTitle ?: "Todo suggestion")
            .setContentText(s.message)
            .setSubText("Suggestion")
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(open)
        if (s.slotStart != null) {
            b.addAction(0, "Schedule", actionIntent(NotificationActionReceiver.ACTION_SUGGESTION_ACCEPT, s.id))
        } else {
            b.addAction(0, "Pick a time", open)
        }
        b.addAction(0, "Snooze 1h", actionIntent(NotificationActionReceiver.ACTION_SUGGESTION_SNOOZE, s.id))
        b.addAction(0, "Dismiss", actionIntent(NotificationActionReceiver.ACTION_SUGGESTION_DISMISS, s.id))
        notify(TAG_SUGGESTION, id, b)
    }

    /**
     * Replaces the suggestion notification with a short status line ("Scheduled for 2:00 PM").
     * [timeoutMs] null keeps it until tapped (errors the user should see).
     */
    fun showSuggestionStatus(suggestionId: String, title: String, text: String, timeoutMs: Long? = 4_000, progress: Boolean = false) {
        val id = NotificationPlanner.notificationId(NotificationKind.SUGGESTION, suggestionId)
        val b = base(CHANNEL_SUGGESTIONS, TAG_SUGGESTION_STATUS, suggestionId, null)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(activityIntent(DeepLinks.suggestion(suggestionId), id))
        if (progress) b.setProgress(0, 0, true)
        timeoutMs?.let { b.setTimeoutAfter(it) }
        // Same id as the original, different tag: cancel the original first.
        nm.cancel(TAG_SUGGESTION, id)
        notify(TAG_SUGGESTION_STATUS, id, b)
    }

    fun slotLabel(start: Instant, end: Instant?, zone: ZoneId = ZoneId.systemDefault()): String {
        val flags = DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL or
            (if (LocalDate.ofInstant(start, zone) != LocalDate.now(zone)) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY else 0)
        return DateUtils.formatDateRange(context, start.toEpochMilli(), (end ?: start).toEpochMilli(), flags)
    }

    /** Session expired: one notification that opens the app (Login). */
    fun postSignInNeeded() {
        val open = PendingIntent.getActivity(
            context, SIGN_IN_ID,
            Intent(context, com.orchestrator.app.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(context, CHANNEL_ACCOUNT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Sign in to keep your calendar in sync")
            .setContentText("Reminders keep working from what's on the phone.")
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        notify(TAG_ACCOUNT, SIGN_IN_ID, b)
    }

    fun cancelSignInNeeded() = nm.cancel(TAG_ACCOUNT, SIGN_IN_ID)

    // ---- Cancelling ----

    fun cancel(kind: NotificationKind, itemId: String, calendarId: String? = null) {
        val tag = when (kind) {
            NotificationKind.EVENT -> TAG_EVENT
            NotificationKind.TODO -> TAG_TODO
            NotificationKind.SUGGESTION -> TAG_SUGGESTION
        }
        nm.cancel(tag, NotificationPlanner.notificationId(kind, itemId, calendarId))
        updateSummaries()
    }

    /** Our notifications only (leaves e.g. the telemetry service notification alone). */
    fun cancelAll() {
        for (sbn in nm.activeNotifications) {
            if (sbn.tag in OWN_TAGS) nm.cancel(sbn.tag, sbn.id)
        }
    }

    /** Removes posted todo/suggestion notifications whose item is gone or closed. */
    fun removeStale(openTaskIds: Set<String>, openSuggestionIds: Set<String>, eventsEnabled: Boolean) {
        var changed = false
        for (sbn in nm.activeNotifications) {
            val item = sbn.notification.extras.getString(EXTRA_ITEM_ID) ?: continue
            val stale = when (sbn.tag) {
                TAG_TODO -> item !in openTaskIds
                TAG_SUGGESTION -> item !in openSuggestionIds
                TAG_EVENT -> !eventsEnabled
                else -> false
            }
            if (stale) {
                nm.cancel(sbn.tag, sbn.id)
                changed = true
            }
        }
        if (changed) updateSummaries()
    }

    // ---- Internals ----

    private fun base(channel: String, tag: String, itemId: String, group: String?): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setAutoCancel(true)
            .setShowWhen(true)
            .addExtras(android.os.Bundle().apply {
                putString(EXTRA_ITEM_ID, itemId)
                putString(EXTRA_TAG, tag)
            })
            .apply { group?.let { setGroup(it) } }

    @SuppressLint("MissingPermission")
    private fun notify(tag: String, id: Int, builder: NotificationCompat.Builder, calendarId: String? = null) {
        if (!canPost()) return
        calendarId?.let { builder.extras.putString(EXTRA_CALENDAR_ID, it) }
        NotificationManagerCompat.from(context).notify(tag, id, builder.build())
        updateSummaries()
    }

    /** One summary per group once two or more of its notifications are showing. */
    @SuppressLint("MissingPermission")
    private fun updateSummaries() {
        if (!canPost()) return
        val active = nm.activeNotifications.filter { it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
        for ((group, spec) in GROUPS) {
            val children = active.filter { it.notification.group == group }
            val summaryId = group.hashCode()
            if (children.size < 2) {
                nm.cancel(TAG_SUMMARY, summaryId)
                continue
            }
            val style = NotificationCompat.InboxStyle()
            children.take(6).forEach { c ->
                style.addLine(c.notification.extras.getCharSequence(Notification.EXTRA_TITLE) ?: "")
            }
            val summary = NotificationCompat.Builder(context, spec.first)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("${children.size} ${spec.second}")
                .setStyle(style.setSummaryText(spec.second))
                .setGroup(group)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(TAG_SUMMARY, summaryId, summary)
        }
    }

    private fun activityIntent(uri: Uri, requestCode: Int): PendingIntent =
        PendingIntent.getActivity(
            context, requestCode, DeepLinks.intent(context, uri),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun actionIntent(action: String, itemId: String): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            Intent(context, NotificationActionReceiver::class.java)
                .setAction(action)
                .setData(Uri.Builder().scheme("orchestrator-action").authority(action).appendPath(itemId).build())
                .putExtra(NotificationActionReceiver.EXTRA_ID, itemId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    companion object {
        const val CHANNEL_EVENTS = "event_reminders"
        const val CHANNEL_TODOS = "todo_reminders"
        const val CHANNEL_SUGGESTIONS = "suggestions"
        const val CHANNEL_SYNC = "sync"
        const val CHANNEL_ACCOUNT = "account"
        private const val TAG_ACCOUNT = "account"
        private const val SIGN_IN_ID = 1
        private const val LEGACY_CHANNEL = "task_reminders"

        const val TAG_EVENT = "event"
        const val TAG_TODO = "todo"
        const val TAG_SUGGESTION = "suggestion"
        const val TAG_SUGGESTION_STATUS = "suggestion_status"
        private const val TAG_SUMMARY = "summary"
        private val OWN_TAGS = setOf(TAG_EVENT, TAG_TODO, TAG_SUGGESTION, TAG_SUGGESTION_STATUS, TAG_SUMMARY, TAG_ACCOUNT)

        private const val GROUP_EVENTS = "com.orchestrator.app.EVENTS"
        private const val GROUP_TODOS = "com.orchestrator.app.TODOS"
        private const val GROUP_SUGGESTIONS = "com.orchestrator.app.SUGGESTIONS"
        private val GROUPS = mapOf(
            GROUP_EVENTS to (CHANNEL_EVENTS to "upcoming events"),
            GROUP_TODOS to (CHANNEL_TODOS to "todos due"),
            GROUP_SUGGESTIONS to (CHANNEL_SUGGESTIONS to "suggestions")
        )

        private const val EXTRA_ITEM_ID = "orchestrator.item_id"
        private const val EXTRA_TAG = "orchestrator.tag"
        private const val EXTRA_CALENDAR_ID = "orchestrator.calendar_id"
    }
}
