package com.orchestrator.app.data.model

import com.google.gson.annotations.SerializedName

data class SuggestionDto(
    @SerializedName("id") val id: String,
    @SerializedName("task_id") val taskId: String,
    @SerializedName("run_id") val runId: String? = null,
    @SerializedName("notify_at") val notifyAt: String,
    @SerializedName("slot_start") val slotStart: String? = null,
    @SerializedName("slot_end") val slotEnd: String? = null,
    @SerializedName("message") val message: String,
    @SerializedName("reason") val reason: String? = null,
    @SerializedName("status") val status: String, // pending|delivered|accepted|dismissed|snoozed|expired
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("responded_at") val respondedAt: String? = null,
    @SerializedName("event_id") val eventId: String? = null,
    @SerializedName("event_calendar_id") val eventCalendarId: String? = null,
    @SerializedName("task") val task: TaskDto? = null
)

data class SuggestionAccept(
    @SerializedName("calendar_id") val calendarId: String? = null,
    @SerializedName("start") val start: String? = null,
    @SerializedName("end") val end: String? = null
)

data class SuggestionSnooze(@SerializedName("minutes") val minutes: Int = 60)
