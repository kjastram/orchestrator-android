package com.orchestrator.app.worker

import com.orchestrator.app.data.db.TelemetryDao
import com.orchestrator.app.data.db.TelemetrySample
import com.orchestrator.app.data.repository.BatchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeDao : TelemetryDao {
    val rows = sortedMapOf<Long, TelemetrySample>()
    private var next = 1L
    override suspend fun insert(sample: TelemetrySample) {
        val id = next++
        rows[id] = sample.copy(id = id)
    }
    override suspend fun getAll() = rows.values.toList()
    override suspend fun getOldest(limit: Int) = rows.values.take(limit)
    override suspend fun deleteByIds(ids: List<Long>) { ids.forEach { rows.remove(it) } }
    override suspend fun count() = rows.size
    override suspend fun trimTo(keep: Int) {
        while (rows.size > keep) rows.remove(rows.firstKey())
    }
}

class TelemetryFlushTest {

    private suspend fun dao(n: Int) = FakeDao().apply {
        repeat(n) { insert(TelemetrySample(batteryPercent = it)) }
    }

    @Test
    fun `uploads in chunks oldest first and deletes sent rows`() = runTest {
        val d = dao(7)
        val sizes = mutableListOf<Int>()
        val firstIds = mutableListOf<Long>()
        val out = TelemetryFlush(d, { sizes += it.size; firstIds += it.first().id; BatchResult.Sent }, chunkSize = 3).run()
        assertEquals(FlushOutcome.DONE, out)
        assertEquals(listOf(3, 3, 1), sizes)
        assertEquals(listOf(1L, 4L, 7L), firstIds)
        assertEquals(0, d.count())
    }

    @Test
    fun `401 keeps every row`() = runTest {
        val d = dao(5)
        val out = TelemetryFlush(d, { BatchResult.Unauthorized }, chunkSize = 2).run()
        assertEquals(FlushOutcome.UNAUTHORIZED, out)
        assertEquals(5, d.count())
    }

    @Test
    fun `transient failure keeps unsent rows and keeps sent ones deleted`() = runTest {
        val d = dao(5)
        var calls = 0
        val out = TelemetryFlush(d, {
            calls++
            if (calls == 1) BatchResult.Sent else BatchResult.Retryable(503)
        }, chunkSize = 2).run()
        assertEquals(FlushOutcome.RETRY, out)
        assertEquals(3, d.count())
    }

    @Test
    fun `413 is retryable and never deletes the backlog`() {
        assertEquals(BatchResult.Retryable(413), BatchResult.fromCode(413))
        assertEquals(BatchResult.Retryable(429), BatchResult.fromCode(429))
        assertEquals(BatchResult.Unauthorized, BatchResult.fromCode(401))
        assertEquals(BatchResult.Unauthorized, BatchResult.fromCode(403))
        assertEquals(BatchResult.Poison(422), BatchResult.fromCode(422))
        assertEquals(BatchResult.Retryable(502), BatchResult.fromCode(502))
        assertEquals(BatchResult.Sent, BatchResult.fromCode(201))
    }

    @Test
    fun `one malformed row is isolated and only it is dropped`() = runTest {
        val d = dao(8)
        val badId = 6L
        val dropped = mutableListOf<Int>()
        val out = TelemetryFlush(
            d,
            { rows -> if (rows.any { it.id == badId }) BatchResult.Poison(422) else BatchResult.Sent },
            chunkSize = 8,
            onDrop = { n, _ -> dropped += n }
        ).run()
        assertEquals(FlushOutcome.DONE, out)
        assertEquals(0, d.count())
        assertEquals(listOf(1), dropped)
    }

    @Test
    fun `stops after max chunks per run`() = runTest {
        val d = dao(10)
        TelemetryFlush(d, { BatchResult.Sent }, chunkSize = 2, maxChunks = 3).run()
        assertEquals(4, d.count())
    }
}
