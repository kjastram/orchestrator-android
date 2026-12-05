package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.api.requireSuccess
import com.orchestrator.app.data.db.CalendarDao
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.EventDao
import com.orchestrator.app.data.model.CalendarError
import com.orchestrator.app.data.model.CalendarEvent
import com.orchestrator.app.data.model.CalendarPatch
import com.orchestrator.app.data.model.EventDraft
import com.orchestrator.app.data.model.EventWrite
import com.orchestrator.app.data.model.TimeRange
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.model.toEntity
import com.orchestrator.app.data.model.toWrite
import com.orchestrator.app.di.ApplicationScope
import com.orchestrator.app.util.DateTimes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Google calendars and events through the backend. Events are cached per range in Room:
 * [events] emits the cache; [refreshEvents] replaces the cached range with fresh data.
 */
@Singleton
class CalendarRepository @Inject constructor(
    private val api: ApiService,
    private val calendarDao: CalendarDao,
    private val eventDao: EventDao,
    private val tx: DbTransactor,
    @ApplicationScope private val scope: CoroutineScope
) {
    val calendars: Flow<List<UserCalendar>> =
        calendarDao.observeAll().map { rows -> rows.map { it.toDomain() } }.distinctUntilChanged()

    /** Cached events overlapping [range] on visible calendars, ordered all-day first then by start. */
    fun events(range: TimeRange): Flow<List<CalendarEvent>> =
        eventDao.observeRange(range.start.toEpochMilli(), range.end.toEpochMilli())
            .map { rows -> rows.map { it.toDomain() } }
            .distinctUntilChanged()

    /** Like [events] but also starts a background refresh of [range] when collected. */
    fun eventsWithRefresh(range: TimeRange): Flow<List<CalendarEvent>> =
        events(range).onStart { scope.launch { refreshEvents(range) } }

    fun observeEvent(calendarId: String, eventId: String): Flow<CalendarEvent?> =
        eventDao.observe(calendarId, eventId).map { it?.toDomain() }.distinctUntilChanged()

    /** [force] asks the backend to re-read the calendar list from Google (`?refresh=true`). */
    suspend fun refreshCalendars(force: Boolean = false): Result<Unit> =
        apiCall { api.getCalendars(refresh = if (force) true else null) }.map { dtos ->
            tx.run {
                calendarDao.upsert(dtos.map { it.toEntity() })
                calendarDao.deleteNotIn(dtos.map { it.id })
                eventDao.deleteOrphans()
            }
        }

    /**
     * Fetches events for [range] (split into <=120-day chunks) and replaces the cached range
     * for every calendar that answered. Returns per-calendar errors (e.g. reauth needed).
     */
    suspend fun refreshEvents(range: TimeRange, zone: ZoneId = ZoneId.systemDefault()): Result<List<CalendarError>> {
        val errors = mutableListOf<CalendarError>()
        var cursor = range.start
        while (cursor < range.end) {
            val chunkEnd = minOf(cursor.plus(MAX_RANGE), range.end)
            val result = apiCall {
                api.getEvents(DateTimes.formatInstant(cursor, zone), DateTimes.formatInstant(chunkEnd, zone))
            }
            val response = result.getOrElse { return Result.failure(it) }
            val failed = response.errors.mapTo(HashSet()) { it.calendarId }
            errors += response.errors.map { CalendarError(it.calendarId, it.message) }
            val chunkStart = cursor
            tx.run {
                val visibleIds = calendarDao.getAll().filter { it.visible }.map { it.id }
                val answered = visibleIds.filterNot { it in failed }
                if (answered.isNotEmpty()) {
                    eventDao.deleteRange(answered, chunkStart.toEpochMilli(), chunkEnd.toEpochMilli())
                }
                eventDao.upsert(
                    response.events
                        .filter { it.status != "cancelled" }
                        .mapNotNull { it.toEntity(zone) }
                )
            }
            cursor = chunkEnd
        }
        return Result.success(errors)
    }

    /** Optimistic visibility toggle; reverted if the server rejects it. */
    suspend fun setVisible(calendarId: String, visible: Boolean): Result<Unit> {
        val previous = calendarDao.getById(calendarId)?.visible ?: return Result.success(Unit)
        calendarDao.setVisible(calendarId, visible)
        return apiCall { api.updateCalendar(calendarId, CalendarPatch(visible = visible)) }
            .map { calendarDao.upsert(listOf(it.toEntity())) }
            .onFailure { calendarDao.setVisible(calendarId, previous) }
    }

    /** [hex] like `#33b679`. */
    suspend fun setColor(calendarId: String, hex: String): Result<Unit> =
        apiCall { api.updateCalendar(calendarId, CalendarPatch(color = hex)) }
            .map { calendarDao.upsert(listOf(it.toEntity())) }

    suspend fun createEvent(draft: EventDraft): Result<CalendarEvent> =
        apiCall { api.createEvent(draft.toWrite()) }.mapCatching { dto ->
            val entity = dto.toEntity() ?: error("Event has no time")
            eventDao.upsert(listOf(entity))
            entity.toDomain()
        }

    /** Updates an event (or one instance of a recurring event). */
    suspend fun updateEvent(calendarId: String, eventId: String, draft: EventDraft): Result<CalendarEvent> =
        patchEvent(calendarId, eventId, draft.toWrite().copy(calendarId = null))

    /** Sends only the fields set in [patch]. */
    suspend fun patchEvent(calendarId: String, eventId: String, patch: EventWrite): Result<CalendarEvent> =
        apiCall { api.updateEvent(calendarId, eventId, patch) }.mapCatching { dto ->
            val entity = dto.toEntity() ?: error("Event has no time")
            tx.run {
                eventDao.delete(calendarId, eventId)
                eventDao.upsert(listOf(entity))
            }
            entity.toDomain()
        }

    suspend fun deleteEvent(calendarId: String, eventId: String): Result<Unit> =
        apiCall { api.deleteEvent(calendarId, eventId).requireSuccess() }
            .map { eventDao.delete(calendarId, eventId) }

    /** Busy intervals merged across visible calendars. */
    suspend fun freeBusy(range: TimeRange): Result<List<TimeRange>> =
        apiCall {
            api.getFreeBusy(DateTimes.formatInstant(range.start), DateTimes.formatInstant(range.end))
        }.map { r ->
            r.busy.mapNotNull { b ->
                val s = DateTimes.parseInstant(b.start)
                val e = DateTimes.parseInstant(b.end)
                if (s != null && e != null) TimeRange(s, e) else null
            }
        }

    private companion object {
        val MAX_RANGE: Duration = Duration.ofDays(120)
    }
}
