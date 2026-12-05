package com.orchestrator.app.ui.components

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Human date/time labels shared by chips, lists and the calendar. Pure, so unit-tested. */
object DateLabels {
    /** "Today", "Tomorrow", "Yesterday", "Fri" (within 6 days ahead), "Dec 5", "Dec 5, 2027". */
    fun friendlyDate(date: LocalDate, today: LocalDate = LocalDate.now(), locale: Locale = Locale.getDefault()): String {
        val days = ChronoUnit.DAYS.between(today, date)
        return when {
            days == 0L -> "Today"
            days == 1L -> "Tomorrow"
            days == -1L -> "Yesterday"
            days in 2..6 -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
            date.year == today.year -> date.format(DateTimeFormatter.ofPattern("MMM d", locale))
            else -> date.format(DateTimeFormatter.ofPattern("MMM d, yyyy", locale))
        }
    }

    /** "9:00 AM" or "09:00" depending on [is24Hour]. */
    fun friendlyTime(time: LocalTime, is24Hour: Boolean, locale: Locale = Locale.getDefault()): String =
        time.format(DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", locale))

    /** "Overdue by 3 days" style hint; null when not overdue. */
    fun overdueLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String? {
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0 -> null
            days == 1L -> "1 day overdue"
            else -> "$days days overdue"
        }
    }
}
