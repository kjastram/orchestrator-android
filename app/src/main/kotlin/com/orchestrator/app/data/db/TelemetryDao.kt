package com.orchestrator.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface TelemetryDao {

    @Insert
    suspend fun insert(sample: TelemetrySample)

    @Query("SELECT * FROM telemetry_samples")
    suspend fun getAll(): List<TelemetrySample>

    /** Oldest rows first, so a long backlog is uploaded in order and in bounded requests. */
    @Query("SELECT * FROM telemetry_samples ORDER BY id ASC LIMIT :limit")
    suspend fun getOldest(limit: Int): List<TelemetrySample>

    @Query("DELETE FROM telemetry_samples WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM telemetry_samples")
    suspend fun count(): Int

    /** Drops the oldest rows beyond [keep] so a months-long outage can't fill the disk. */
    @Query(
        "DELETE FROM telemetry_samples WHERE id NOT IN " +
            "(SELECT id FROM telemetry_samples ORDER BY id DESC LIMIT :keep)"
    )
    suspend fun trimTo(keep: Int)
}
