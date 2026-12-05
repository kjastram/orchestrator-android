package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.db.SuggestionDao
import com.orchestrator.app.data.model.Suggestion
import com.orchestrator.app.data.model.SuggestionAccept
import com.orchestrator.app.data.model.SuggestionDto
import com.orchestrator.app.data.model.SuggestionSnooze
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.model.toEntity
import com.orchestrator.app.util.DateTimes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** AI todo suggestions produced on the Linux box. Open ones are cached in Room. */
@Singleton
class SuggestionRepository @Inject constructor(
    private val api: ApiService,
    private val dao: SuggestionDao,
    private val tx: DbTransactor
) {
    /** pending / delivered / snoozed, ordered by notify time. */
    val open: Flow<List<Suggestion>> =
        dao.observeOpen().map { rows -> rows.map { it.toDomain() } }.distinctUntilChanged()

    fun observe(id: String): Flow<Suggestion?> = dao.observe(id).map { it?.toDomain() }

    suspend fun get(id: String): Suggestion? = dao.getById(id)?.toDomain()

    suspend fun refresh(): Result<List<Suggestion>> = apiCall { api.getSuggestions() }.map { dtos ->
        tx.run {
            dao.upsert(dtos.map { it.toEntity() })
            dao.deleteNotIn(dtos.map { it.id })
        }
        dtos.map { it.toEntity().toDomain() }
    }

    /** Call once the notification was shown. */
    suspend fun markDelivered(id: String): Result<Suggestion> = save { api.markSuggestionDelivered(id) }

    /** Schedules the todo: creates a calendar event (slot time / primary calendar by default). */
    suspend fun accept(
        id: String,
        calendarId: String? = null,
        start: Instant? = null,
        end: Instant? = null
    ): Result<Suggestion> = save {
        api.acceptSuggestion(
            id,
            SuggestionAccept(
                calendarId = calendarId,
                start = start?.let { DateTimes.formatInstant(it) },
                end = end?.let { DateTimes.formatInstant(it) }
            )
        )
    }

    suspend fun dismiss(id: String): Result<Suggestion> = save { api.dismissSuggestion(id) }

    suspend fun snooze(id: String, minutes: Int = 60): Result<Suggestion> =
        save { api.snoozeSuggestion(id, SuggestionSnooze(minutes)) }

    private suspend inline fun save(crossinline call: suspend () -> SuggestionDto): Result<Suggestion> =
        apiCall { call() }.map { dto ->
            val entity = dto.toEntity()
            dao.upsert(listOf(entity))
            entity.toDomain()
        }
}
