package com.orchestrator.app.worker

import com.orchestrator.app.data.db.TelemetryDao
import com.orchestrator.app.data.db.TelemetrySample
import com.orchestrator.app.data.repository.BatchResult

/** What the flush worker should do after trying to empty the buffer. */
enum class FlushOutcome {
    /** Buffer empty (or only poison rows were dropped). */
    DONE,
    /** Network / server trouble: rows kept, ask WorkManager to retry. */
    RETRY,
    /** Credential rejected: rows kept, wait for a valid token. */
    UNAUTHORIZED
}

/**
 * Uploads the Room buffer oldest-first in chunks of [chunkSize] and deletes only rows the server
 * accepted. Pure logic over [TelemetryDao] and a send function so it runs on the JVM in tests.
 *
 * Changes from the old single-request flush:
 * - Bounded requests. After a long outage (e.g. a week of 401s) the buffer holds thousands of
 *   rows; sending all of them in one POST risked a 413 or a timeout, and a 413 was treated as
 *   "poison" and deleted the whole backlog.
 * - A poison response (422 etc.) on a multi-row chunk is split in halves until the bad row is
 *   found, so one malformed row no longer deletes every good row sent with it.
 */
class TelemetryFlush(
    private val dao: TelemetryDao,
    private val send: suspend (List<TelemetrySample>) -> BatchResult,
    private val chunkSize: Int = CHUNK_SIZE,
    private val maxChunks: Int = MAX_CHUNKS_PER_RUN,
    private val onDrop: (rows: Int, code: Int) -> Unit = { _, _ -> }
) {

    suspend fun run(): FlushOutcome {
        repeat(maxChunks) {
            val rows = dao.getOldest(chunkSize)
            if (rows.isEmpty()) return FlushOutcome.DONE
            val outcome = sendRows(rows)
            if (outcome != FlushOutcome.DONE) return outcome
        }
        // Still more rows: let the next periodic run continue rather than hold the worker.
        return FlushOutcome.DONE
    }

    private suspend fun sendRows(rows: List<TelemetrySample>): FlushOutcome {
        return when (val result = send(rows)) {
            is BatchResult.Sent -> {
                dao.deleteByIds(rows.map { it.id })
                FlushOutcome.DONE
            }
            is BatchResult.Retryable -> FlushOutcome.RETRY
            is BatchResult.Unauthorized -> FlushOutcome.UNAUTHORIZED
            is BatchResult.Poison -> {
                if (rows.size == 1) {
                    onDrop(1, result.code)
                    dao.deleteByIds(rows.map { it.id })
                    FlushOutcome.DONE
                } else {
                    val mid = rows.size / 2
                    val first = sendRows(rows.subList(0, mid))
                    if (first != FlushOutcome.DONE) first else sendRows(rows.subList(mid, rows.size))
                }
            }
        }
    }

    companion object {
        const val CHUNK_SIZE = 500
        const val MAX_CHUNKS_PER_RUN = 40
        /** ~6 months of 5-minute fixes plus 15-minute battery rows. */
        const val MAX_BUFFERED_ROWS = 60_000
    }
}
