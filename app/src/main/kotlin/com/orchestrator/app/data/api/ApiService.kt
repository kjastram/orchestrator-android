package com.orchestrator.app.data.api

import com.orchestrator.app.data.model.CalendarDto
import com.orchestrator.app.data.model.CalendarPatch
import com.orchestrator.app.data.model.CategoryCreate
import com.orchestrator.app.data.model.CategoryDto
import com.orchestrator.app.data.model.CategoryUpdate
import com.orchestrator.app.data.model.DeviceTelemetryData
import com.orchestrator.app.data.model.EventDto
import com.orchestrator.app.data.model.EventWrite
import com.orchestrator.app.data.model.EventsResponse
import com.orchestrator.app.data.model.FreeBusyResponse
import com.orchestrator.app.data.model.GoogleAccountDto
import com.orchestrator.app.data.model.LoginRequest
import com.orchestrator.app.data.model.LoginResponse
import com.orchestrator.app.data.model.StepsData
import com.orchestrator.app.data.model.SuggestionAccept
import com.orchestrator.app.data.model.SuggestionDto
import com.orchestrator.app.data.model.SuggestionSnooze
import com.orchestrator.app.data.model.TaskCreate
import com.orchestrator.app.data.model.TaskDto
import com.orchestrator.app.data.model.TaskMove
import com.orchestrator.app.data.model.TaskReorderItem
import com.orchestrator.app.data.model.TaskUpdate
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Orchestrator backend routes. Calendar/todo/suggestion routes follow
 * `../orchestrator/docs/calendar-todos-api.md`. Datetimes are ISO 8601 strings.
 */
interface ApiService {

    // ---- Auth ----

    @POST("auth/login")
    suspend fun login(@Body req: LoginRequest): LoginResponse

    // ---- Tasks ----

    /** Top-level tasks with subtasks nested. [includeDone] null = backend default (all). */
    @GET("api/tasks")
    suspend fun getTasks(
        @Query("status") status: String? = null,
        @Query("category_id") categoryId: String? = null,
        @Query("include_done") includeDone: Boolean? = null,
        @Query("updated_since") updatedSince: String? = null
    ): List<TaskDto>

    @POST("api/tasks")
    suspend fun createTask(@Body task: TaskCreate): TaskDto

    @PATCH("api/tasks/{id}")
    suspend fun updateTask(@Path("id") id: String, @Body update: TaskUpdate): TaskDto

    @DELETE("api/tasks/{id}")
    suspend fun deleteTask(@Path("id") id: String): Response<Unit>

    @POST("api/tasks/reorder")
    suspend fun reorderTasks(@Body items: List<TaskReorderItem>): List<TaskDto>

    @POST("api/tasks/{id}/move")
    suspend fun moveTask(@Path("id") id: String, @Body body: TaskMove): TaskDto

    // ---- Task categories ----

    @GET("api/task-categories")
    suspend fun getCategories(): List<CategoryDto>

    @POST("api/task-categories")
    suspend fun createCategory(@Body body: CategoryCreate): CategoryDto

    @PATCH("api/task-categories/{id}")
    suspend fun updateCategory(@Path("id") id: String, @Body body: CategoryUpdate): CategoryDto

    @DELETE("api/task-categories/{id}")
    suspend fun deleteCategory(@Path("id") id: String): Response<Unit>

    // ---- Google accounts ----

    @GET("api/google/accounts")
    suspend fun getGoogleAccounts(): List<GoogleAccountDto>

    // ---- Calendars & events ----

    @GET("api/calendar/calendars")
    suspend fun getCalendars(@Query("refresh") refresh: Boolean? = null): List<CalendarDto>

    @PATCH("api/calendar/calendars/{id}")
    suspend fun updateCalendar(@Path("id") id: String, @Body body: CalendarPatch): CalendarDto

    /** [start]/[end] are datetimes with offset; max range 120 days. */
    @GET("api/calendar/events")
    suspend fun getEvents(
        @Query("start") start: String,
        @Query("end") end: String
    ): EventsResponse

    @POST("api/calendar/events")
    suspend fun createEvent(@Body body: EventWrite): EventDto

    @PATCH("api/calendar/events/{calendarId}/{eventId}")
    suspend fun updateEvent(
        @Path("calendarId") calendarId: String,
        @Path("eventId") eventId: String,
        @Body body: EventWrite
    ): EventDto

    @DELETE("api/calendar/events/{calendarId}/{eventId}")
    suspend fun deleteEvent(
        @Path("calendarId") calendarId: String,
        @Path("eventId") eventId: String
    ): Response<Unit>

    @GET("api/calendar/freebusy")
    suspend fun getFreeBusy(
        @Query("start") start: String,
        @Query("end") end: String
    ): FreeBusyResponse

    // ---- Suggestions ----

    /** [status] comma-separated; null = backend default (pending,snoozed,delivered). */
    @GET("api/suggestions")
    suspend fun getSuggestions(@Query("status") status: String? = null): List<SuggestionDto>

    @POST("api/suggestions/{id}/delivered")
    suspend fun markSuggestionDelivered(@Path("id") id: String): SuggestionDto

    @POST("api/suggestions/{id}/accept")
    suspend fun acceptSuggestion(@Path("id") id: String, @Body body: SuggestionAccept): SuggestionDto

    @POST("api/suggestions/{id}/dismiss")
    suspend fun dismissSuggestion(@Path("id") id: String): SuggestionDto

    @POST("api/suggestions/{id}/snooze")
    suspend fun snoozeSuggestion(@Path("id") id: String, @Body body: SuggestionSnooze): SuggestionDto

    // ---- Device telemetry (owned by the telemetry code) ----

    @POST("api/device-telemetry")
    suspend fun sendTelemetry(@Body body: DeviceTelemetryData): Response<Unit>

    @POST("api/device-telemetry/batch")
    suspend fun sendTelemetryBatch(@Body body: List<DeviceTelemetryData>): Response<Unit>

    @POST("api/steps")
    suspend fun sendSteps(@Body body: StepsData): Response<Unit>
}
