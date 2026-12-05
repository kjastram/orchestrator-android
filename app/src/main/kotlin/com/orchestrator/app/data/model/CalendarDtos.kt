package com.orchestrator.app.data.model

import com.google.gson.annotations.SerializedName

data class GoogleAccountDto(
    @SerializedName("id") val id: String,
    @SerializedName("email") val email: String,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("last_error") val lastError: String? = null
)

data class CalendarDto(
    @SerializedName("id") val id: String,
    @SerializedName("account_id") val accountId: String,
    @SerializedName("account_email") val accountEmail: String? = null,
    @SerializedName("google_id") val googleId: String? = null,
    @SerializedName("name") val name: String,
    @SerializedName("color") val color: String = "#4285F4",
    @SerializedName("primary") val primary: Boolean = false,
    @SerializedName("writable") val writable: Boolean = false,
    @SerializedName("visible") val visible: Boolean = true
)

data class CalendarPatch(
    @SerializedName("visible") val visible: Boolean? = null,
    @SerializedName("color") val color: String? = null
)

data class EventDto(
    @SerializedName("id") val id: String,
    @SerializedName("calendar_id") val calendarId: String,
    @SerializedName("title") val title: String = "(No title)",
    @SerializedName("description") val description: String? = null,
    @SerializedName("location") val location: String? = null,
    @SerializedName("all_day") val allDay: Boolean = false,
    @SerializedName("start") val start: String? = null,         // datetime with offset (timed)
    @SerializedName("end") val end: String? = null,
    @SerializedName("start_date") val startDate: String? = null, // all-day
    @SerializedName("end_date") val endDate: String? = null,     // all-day, exclusive
    @SerializedName("color") val color: String? = null,
    @SerializedName("status") val status: String = "confirmed",
    @SerializedName("response_status") val responseStatus: String? = null,
    @SerializedName("recurring") val recurring: Boolean = false,
    @SerializedName("html_link") val htmlLink: String? = null,
    @SerializedName("meet_link") val meetLink: String? = null,
    @SerializedName("reminders") val reminders: List<Int>? = emptyList(),
    @SerializedName("task_id") val taskId: String? = null,
    @SerializedName("updated") val updated: String? = null
)

/** POST body / partial PATCH body. Null fields are omitted (Gson). */
data class EventWrite(
    @SerializedName("calendar_id") val calendarId: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("location") val location: String? = null,
    @SerializedName("all_day") val allDay: Boolean? = null,
    @SerializedName("start") val start: String? = null,
    @SerializedName("end") val end: String? = null,
    @SerializedName("start_date") val startDate: String? = null,
    @SerializedName("end_date") val endDate: String? = null,
    @SerializedName("reminders") val reminders: List<Int>? = null,
    @SerializedName("task_id") val taskId: String? = null
)

data class EventErrorDto(
    @SerializedName("calendar_id") val calendarId: String,
    @SerializedName("message") val message: String
)

data class EventsResponse(
    @SerializedName("events") val events: List<EventDto> = emptyList(),
    @SerializedName("errors") val errors: List<EventErrorDto> = emptyList()
)

data class BusyIntervalDto(
    @SerializedName("start") val start: String,
    @SerializedName("end") val end: String
)

data class FreeBusyResponse(@SerializedName("busy") val busy: List<BusyIntervalDto> = emptyList())
