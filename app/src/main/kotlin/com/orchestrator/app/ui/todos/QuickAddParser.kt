package com.orchestrator.app.ui.todos

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Result of parsing quick-add text. [matchStart] is where the recognized date/time words begin
 * in the original text (for highlighting), or -1 when nothing was recognized.
 */
data class QuickAddParse(
    val title: String,
    val date: LocalDate?,
    val time: LocalTime?,
    val matchStart: Int = -1
) {
    val recognized: Boolean get() = matchStart >= 0
}

/**
 * Light natural-language parse of *trailing* words in a quick-add title:
 * "Pay rent tomorrow", "Call mom fri 5pm", "Dentist next tuesday at 9:30", "Report today 17:00".
 * Only trailing words are read, so titles like "Today show tickets" stay intact. A time without
 * a date means today (or tomorrow if that time has already passed).
 */
object QuickAddParser {

    private val weekdays: Map<String, DayOfWeek> = buildMap {
        DayOfWeek.entries.forEach { d ->
            val full = d.name.lowercase()
            put(full, d)
            put(full.take(3), d)
        }
        put("tues", DayOfWeek.TUESDAY)
        put("weds", DayOfWeek.WEDNESDAY)
        put("thur", DayOfWeek.THURSDAY)
        put("thurs", DayOfWeek.THURSDAY)
    }

    private val time12 = Regex("""^(\d{1,2})(?::(\d{2}))?\s?(am|pm|a|p)$""")
    private val time24 = Regex("""^([01]?\d|2[0-3]):([0-5]\d)$""")

    private data class Token(val text: String, val start: Int)

    fun parse(input: String, today: LocalDate, now: LocalTime = LocalTime.now()): QuickAddParse {
        val tokens = Regex("""\S+""").findAll(input).map { Token(it.value, it.range.first) }.toMutableList()
        if (tokens.size < 2) return QuickAddParse(input.trim(), null, null)

        var date: LocalDate? = null
        var time: LocalTime? = null
        var cut = tokens.size // index of the first consumed token

        // Time at the very end ("5pm", "17:00", "5 pm", optionally preceded by "at").
        fun tryTime(): Boolean {
            if (cut < 2) return false
            val last = tokens[cut - 1].text.lowercase()
            var parsed = parseTime(last)
            var used = 1
            if (parsed == null && cut >= 3 && (last == "am" || last == "pm")) {
                parsed = parseTime(tokens[cut - 2].text.lowercase() + last)
                used = 2
            }
            parsed ?: return false
            cut -= used
            if (cut >= 2 && tokens[cut - 1].text.equals("at", ignoreCase = true)) cut -= 1
            time = parsed
            return true
        }

        fun tryDate(): Boolean {
            if (cut < 2) return false
            val word = tokens[cut - 1].text.lowercase().trimEnd(',', '.')
            val prev = tokens.getOrNull(cut - 2)?.text?.lowercase()
            val parsed: LocalDate? = when (word) {
                "today", "tonight" -> today
                "tomorrow", "tmr", "tmrw", "tomorow" -> today.plusDays(1)
                // Coming occurrence, never today ("fri" on a Friday = next week). "next fri" = same.
                else -> weekdays[word]?.let { dow -> today.with(TemporalAdjusters.next(dow)) }
            }
            parsed ?: return false
            cut -= if (prev == "next" && weekdays.containsKey(word) && cut >= 3) 2 else 1
            // "due tomorrow", "on friday", "by fri"
            if (cut >= 2 && tokens[cut - 1].text.lowercase() in setOf("on", "by", "due")) cut -= 1
            date = parsed
            return true
        }

        // Accept "<date> <time>" or "<time> <date>" or either alone.
        if (tryTime()) {
            tryDate()
        } else if (tryDate()) {
            tryTime()
        }

        if (date == null && time == null) return QuickAddParse(input.trim(), null, null)
        if (date == null && time != null) {
            date = if (time!!.isAfter(now)) today else today.plusDays(1)
        }
        val start = tokens[cut].start
        val title = input.substring(0, start).trim()
        if (title.isEmpty()) return QuickAddParse(input.trim(), null, null)
        return QuickAddParse(title, date, time, start)
    }

    fun parseTime(text: String): LocalTime? {
        time24.matchEntire(text)?.let { m ->
            return LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
        }
        time12.matchEntire(text)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            if (h !in 1..12 || min !in 0..59) return null
            val pm = m.groupValues[3].startsWith("p")
            val hour = when {
                h == 12 && !pm -> 0
                h == 12 && pm -> 12
                pm -> h + 12
                else -> h
            }
            return LocalTime.of(hour, min)
        }
        return null
    }
}
