package com.orchestrator.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline cache + task outbox for calendar/todos. Kept separate from [TelemetryDatabase]
 * so the two can migrate independently. It is a cache: schema changes may use destructive
 * migration (only unsent outbox ops would be lost).
 */
@Database(
    entities = [
        TaskEntity::class,
        CategoryEntity::class,
        CalendarEntity::class,
        EventEntity::class,
        SuggestionEntity::class,
        OutboxEntity::class,
        IdMapEntity::class
    ],
    version = 1,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun outboxDao(): OutboxDao
    abstract fun idMapDao(): IdMapDao
    abstract fun categoryDao(): CategoryDao
    abstract fun calendarDao(): CalendarDao
    abstract fun eventDao(): EventDao
    abstract fun suggestionDao(): SuggestionDao
}

/** Runs a block in a DB transaction. Interface so repositories can be unit-tested with fakes. */
interface DbTransactor {
    suspend fun <R> run(block: suspend () -> R): R
}

@Singleton
class RoomTransactor @Inject constructor(private val db: AppDatabase) : DbTransactor {
    override suspend fun <R> run(block: suspend () -> R): R = db.withTransaction { block() }
}
