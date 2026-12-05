package com.orchestrator.app.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Wire-format helpers. The backend sends ISO 8601; dates `YYYY-MM-DD`, times `HH:MM`. */
object DateTimes {
    private val HH_MM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** Parses a datetime with offset or `Z`; naive datetimes are treated as UTC. */
    fun parseInstant(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(value).toInstant() }
            .recoverCatching { Instant.parse(value) }
            .recoverCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC) }
            .getOrNull()
    }

    fun parseDate(value: String?): LocalDate? =
        if (value.isNullOrBlank()) null else runCatching { LocalDate.parse(value.take(10)) }.getOrNull()

    /** Accepts `HH:MM` or `HH:MM:SS`. */
    fun parseTime(value: String?): LocalTime? =
        if (value.isNullOrBlank()) null else runCatching { LocalTime.parse(value) }.getOrNull()

    fun formatDate(date: LocalDate): String = date.toString()

    fun formatTime(time: LocalTime): String = time.format(HH_MM)

    /** `2026-12-05T14:00:00-05:00` in [zone]. */
    fun formatInstant(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        OffsetDateTime.ofInstant(instant, zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun startOfDay(date: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Instant =
        date.atStartOfDay(zone).toInstant()
}
