package com.orchestrator.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY position, createdAt")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks")
    suspend fun getAll(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getById(id: String): TaskEntity?

    @Query("SELECT * FROM tasks WHERE parentId = :parentId")
    suspend fun getChildren(parentId: String): List<TaskEntity>

    @Upsert
    suspend fun upsert(tasks: List<TaskEntity>)

    @Query("DELETE FROM tasks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("UPDATE tasks SET parentId = :newId WHERE parentId = :oldId")
    suspend fun reparent(oldId: String, newId: String)

    @Query("DELETE FROM tasks")
    suspend fun clear()
}

@Dao
interface OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY id")
    suspend fun getAll(): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeCount(): Flow<Int>

    @Insert
    suspend fun insert(op: OutboxEntity): Long

    @Update
    suspend fun update(op: OutboxEntity)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT DISTINCT taskId FROM outbox")
    suspend fun pendingTaskIds(): List<String>

    @Query("SELECT * FROM outbox WHERE taskId = :taskId ORDER BY id")
    suspend fun getForTask(taskId: String): List<OutboxEntity>

    @Query("UPDATE outbox SET taskId = :newId WHERE taskId = :oldId")
    suspend fun retarget(oldId: String, newId: String)

    @Query("DELETE FROM outbox")
    suspend fun clear()
}

@Dao
interface IdMapDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: IdMapEntity)

    @Query("SELECT serverId FROM id_map WHERE localId = :localId")
    suspend fun serverIdFor(localId: String): String?

    @Query("DELETE FROM id_map")
    suspend fun clear()
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY position, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Upsert
    suspend fun upsert(categories: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM categories")
    suspend fun clear()
}

@Dao
interface CalendarDao {
    @Query("SELECT * FROM calendars ORDER BY `primary` DESC, accountEmail, name")
    fun observeAll(): Flow<List<CalendarEntity>>

    @Query("SELECT * FROM calendars")
    suspend fun getAll(): List<CalendarEntity>

    @Query("SELECT * FROM calendars WHERE id = :id")
    suspend fun getById(id: String): CalendarEntity?

    @Upsert
    suspend fun upsert(calendars: List<CalendarEntity>)

    @Query("UPDATE calendars SET visible = :visible WHERE id = :id")
    suspend fun setVisible(id: String, visible: Boolean)

    @Query("DELETE FROM calendars WHERE id NOT IN (:keepIds)")
    suspend fun deleteNotIn(keepIds: List<String>)

    @Query("DELETE FROM calendars")
    suspend fun clear()
}

@Dao
interface EventDao {
    /** Events overlapping [startMs, endMs) on visible calendars. */
    @Query(
        """
        SELECT e.* FROM events e JOIN calendars c ON c.id = e.calendarId
        WHERE c.visible = 1 AND e.startMs < :endMs AND e.endMs > :startMs
        ORDER BY e.allDay DESC, e.startMs, e.title
        """
    )
    fun observeRange(startMs: Long, endMs: Long): Flow<List<EventEntity>>

    @Query(
        """
        SELECT e.* FROM events e JOIN calendars c ON c.id = e.calendarId
        WHERE c.visible = 1 AND e.startMs < :endMs AND e.endMs > :startMs
        ORDER BY e.startMs
        """
    )
    suspend fun getRange(startMs: Long, endMs: Long): List<EventEntity>

    @Query("SELECT * FROM events WHERE calendarId = :calendarId AND id = :eventId")
    fun observe(calendarId: String, eventId: String): Flow<EventEntity?>

    @Upsert
    suspend fun upsert(events: List<EventEntity>)

    @Query("DELETE FROM events WHERE calendarId = :calendarId AND id = :eventId")
    suspend fun delete(calendarId: String, eventId: String)

    /** Drop cached events of [calendarIds] overlapping the range (before inserting fresh ones). */
    @Query(
        "DELETE FROM events WHERE calendarId IN (:calendarIds) AND startMs < :endMs AND endMs > :startMs"
    )
    suspend fun deleteRange(calendarIds: List<String>, startMs: Long, endMs: Long)

    @Query("DELETE FROM events WHERE calendarId NOT IN (SELECT id FROM calendars)")
    suspend fun deleteOrphans()

    @Query("DELETE FROM events")
    suspend fun clear()
}

@Dao
interface SuggestionDao {
    @Query("SELECT * FROM suggestions WHERE status IN ('pending','delivered','snoozed') ORDER BY notifyAtMs")
    fun observeOpen(): Flow<List<SuggestionEntity>>

    @Query("SELECT * FROM suggestions WHERE id = :id")
    fun observe(id: String): Flow<SuggestionEntity?>

    @Query("SELECT * FROM suggestions WHERE id = :id")
    suspend fun getById(id: String): SuggestionEntity?

    @Upsert
    suspend fun upsert(items: List<SuggestionEntity>)

    @Query("DELETE FROM suggestions WHERE id NOT IN (:keepIds)")
    suspend fun deleteNotIn(keepIds: List<String>)

    @Query("DELETE FROM suggestions")
    suspend fun clear()
}
