package com.orchestrator.app.data.device

import com.orchestrator.app.data.repository.StepUploadQueue
import com.orchestrator.app.data.store.StepPrefs
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** A day total: the date it belongs to and the steps counted on it so far. */
data class DayTotal(val day: String, val steps: Int)

/**
 * Turns the reboot-relative, cumulative-since-boot step counter into a device-local daily total.
 *
 * The hardware [StepReader.readCumulative] returns steps-since-boot, which resets to 0 on
 * reboot. We persist the last raw reading and add the delta on each tick. A reboot is detected
 * by a changed boot count (or, when that is unknown, by the reading going down); after a reboot
 * the whole new reading is the delta.
 *
 * Day attribution rules:
 * - The delta since the last tick always goes to the day of the current tick. When ticks are
 *   hours apart (Doze), the gap's steps land on the later day instead of being thrown away (the
 *   old code dropped every step taken between the last tick of a day and the first tick of the
 *   next one).
 * - Days only move forward. If the clock or time zone moves back to an earlier date, we keep
 *   counting on the stored day instead of resetting and losing that day's total.
 * - A finished day is put on the [StepUploadQueue], which retries until the server accepts it.
 */
@Singleton
class DailyStepTracker @Inject constructor(
    private val stepReader: StepReader,
    private val prefs: StepPrefs,
    private val queue: StepUploadQueue
) {

    /**
     * One accumulator tick. Returns the total for the day being counted, or null when the sensor
     * could not be read and no total for [today] is known. Never returns another day's total
     * under [today]'s date (the old code returned yesterday's total after midnight when the read
     * timed out, and the worker uploaded it as today's).
     */
    suspend fun update(
        today: String = LocalDate.now(ZoneId.systemDefault()).toString()
    ): DayTotal? {
        val storedDay = prefs.stepDay
        val sensor = stepReader.readCumulative()
        if (sensor == null) {
            return if (storedDay.isNotEmpty() && storedDay >= today) {
                DayTotal(storedDay, prefs.stepAccumulated)
            } else {
                null
            }
        }

        val boot = stepReader.bootCount()
        val last = prefs.stepLastSensor
        val delta = when {
            storedDay.isEmpty() || last < 0 -> 0 // first reading ever: baseline only
            boot != null && prefs.stepBootCount >= 0 && boot != prefs.stepBootCount -> sensor
            sensor < last -> sensor // counter went down: reboot without a known boot count
            else -> sensor - last
        }

        // ISO dates compare correctly as strings.
        val day = if (storedDay.isNotEmpty() && today < storedDay) storedDay else today

        if (day != storedDay) {
            if (storedDay.isNotEmpty() && prefs.stepAccumulated > 0) {
                queue.enqueue(storedDay, prefs.stepAccumulated)
            }
            prefs.stepDay = day
            prefs.stepAccumulated = delta
        } else {
            prefs.stepAccumulated += delta
        }
        prefs.stepLastSensor = sensor
        prefs.stepBootCount = boot ?: -1
        return DayTotal(day, prefs.stepAccumulated)
    }
}
