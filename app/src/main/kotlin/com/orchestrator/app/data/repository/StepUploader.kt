package com.orchestrator.app.data.repository

import android.util.Log
import com.orchestrator.app.data.model.StepsData
import com.orchestrator.app.data.store.StepPrefs
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Narrow upload surface for daily step totals. Extracted from [TelemetryRepository] so
 * [com.orchestrator.app.data.device.DailyStepTracker] can be unit-tested with a fake that
 * records — or throws on — uploads. Implementations throw [StepUploadException] on non-2xx and
 * [IOException] on network failure.
 */
interface StepUploader {
    suspend fun sendSteps(body: StepsData)
}

/** Non-2xx response from the steps endpoint. */
class StepUploadException(val code: Int) : IOException("Steps POST failed with code: $code")

/**
 * Durable queue of day totals to upload. Every finished day and every hourly "so far today"
 * total goes through here, so a failed upload (expired token, no network, 5xx) is retried on the
 * next worker run instead of being dropped. One entry per date; a newer total for the same date
 * replaces the older one only if it is larger (the backend keeps the max per date anyway).
 */
@Singleton
class StepUploadQueue @Inject constructor(
    private val prefs: StepPrefs,
    private val uploader: StepUploader
) {

    fun enqueue(day: String, steps: Int) {
        if (day.isEmpty() || steps < 0) return
        val entries = read()
        val current = entries[day]
        if (current == null || steps > current) entries[day] = steps
        write(entries)
    }

    fun pending(): Map<String, Int> = read()

    /**
     * Uploads queued totals oldest date first. Stops at the first transient failure (network,
     * 5xx, 401, 408, 429) and keeps everything not yet sent. Drops only an entry the server
     * rejects as malformed (other 4xx), so one bad row cannot block the queue forever.
     * Returns true when the queue is empty afterwards.
     */
    suspend fun flush(): Boolean {
        val entries = read()
        for (day in entries.keys.sorted()) {
            val steps = entries.getValue(day)
            try {
                uploader.sendSteps(StepsData(localDate = day, stepsToday = steps))
                entries.remove(day)
            } catch (e: StepUploadException) {
                if (isRetryable(e.code)) {
                    write(entries)
                    return false
                }
                Log.w(TAG, "Dropping step total for $day: HTTP ${e.code}")
                entries.remove(day)
            } catch (e: Exception) {
                write(entries)
                return false
            }
        }
        write(entries)
        return entries.isEmpty()
    }

    private fun read(): MutableMap<String, Int> {
        val out = sortedMapOf<String, Int>()
        prefs.stepPendingUploads.split(',').forEach { pair ->
            val parts = pair.split('=')
            if (parts.size == 2) {
                val steps = parts[1].toIntOrNull()
                if (parts[0].isNotEmpty() && steps != null) out[parts[0]] = steps
            }
        }
        return out
    }

    private fun write(entries: Map<String, Int>) {
        // Keep the newest MAX_ENTRIES dates so a months-long outage can't grow prefs forever.
        val kept = entries.keys.sorted().takeLast(MAX_ENTRIES)
        prefs.stepPendingUploads = kept.joinToString(",") { "$it=${entries.getValue(it)}" }
    }

    companion object {
        private const val TAG = "StepUploadQueue"
        private const val MAX_ENTRIES = 120

        fun isRetryable(code: Int): Boolean =
            code == 401 || code == 403 || code == 408 || code == 429 || code >= 500
    }
}
