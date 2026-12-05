package com.orchestrator.app.data.device

import com.orchestrator.app.data.repository.StepUploadQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyStepTrackerTest {

    private fun tracker(
        prefs: FakeStepPrefs,
        readings: MutableList<Pair<Int?, Int?>>,
        uploader: FakeUploader = FakeUploader()
    ) = DailyStepTracker(FakeStepReader(readings), prefs, StepUploadQueue(prefs, uploader))

    @Test
    fun `normal increments accumulate`() = runTest {
        val prefs = FakeStepPrefs()
        val t = tracker(prefs, steps(100, 150, 170))

        assertEquals(DayTotal(TODAY, 0), t.update(TODAY)) // baseline
        assertEquals(DayTotal(TODAY, 50), t.update(TODAY))
        assertEquals(DayTotal(TODAY, 70), t.update(TODAY))
        assertEquals(170, prefs.stepLastSensor)
    }

    @Test
    fun `reboot mid-day detected by counter going down`() = runTest {
        val prefs = FakeStepPrefs()
        val t = tracker(prefs, steps(100, 500, 30))

        t.update(TODAY)
        assertEquals(400, t.update(TODAY)!!.steps)
        assertEquals(430, t.update(TODAY)!!.steps) // reboot: +30
    }

    @Test
    fun `reboot detected by boot count even when new count passed the old one`() = runTest {
        val prefs = FakeStepPrefs()
        // Before reboot: 100 -> 500 (boot 7). After reboot the counter already reached 600.
        val t = tracker(prefs, mutableListOf(100 to 7, 500 to 7, 600 to 8))

        t.update(TODAY)
        assertEquals(400, t.update(TODAY)!!.steps)
        // Old code: 600 >= 500 -> +100. Correct: whole 600 since the reboot.
        assertEquals(1000, t.update(TODAY)!!.steps)
        assertEquals(8, prefs.stepBootCount)
    }

    @Test
    fun `null read on the same day returns the stored total`() = runTest {
        val prefs = FakeStepPrefs().apply {
            stepDay = TODAY; stepAccumulated = 55; stepLastSensor = 900
        }
        val t = tracker(prefs, steps(null))

        assertEquals(DayTotal(TODAY, 55), t.update(TODAY))
        assertEquals(900, prefs.stepLastSensor)
    }

    @Test
    fun `null read after midnight does not report yesterday's total as today's`() = runTest {
        val prefs = FakeStepPrefs().apply {
            stepDay = YESTERDAY; stepAccumulated = 12000; stepLastSensor = 30000
        }
        val t = tracker(prefs, steps(null))

        // Old code returned 12000 here and the worker posted it as TODAY's count.
        assertNull(t.update(TODAY))
        assertEquals(YESTERDAY, prefs.stepDay)
    }

    @Test
    fun `null read on fresh state returns null and mutates nothing`() = runTest {
        val prefs = FakeStepPrefs()
        val t = tracker(prefs, steps(null))

        assertNull(t.update(TODAY))
        assertEquals("", prefs.stepDay)
        assertEquals(-1, prefs.stepLastSensor)
    }

    @Test
    fun `steps between the last tick and the first tick of the next day go to the new day`() =
        runTest {
            val prefs = FakeStepPrefs().apply {
                stepDay = YESTERDAY; stepAccumulated = 8000; stepLastSensor = 12000
            }
            val uploader = FakeUploader()
            val t = tracker(prefs, steps(12500), uploader)

            // Doze gap: 500 steps walked before the first tick of the new day.
            // Old code threw these 500 away (returned 0).
            assertEquals(DayTotal(TODAY, 500), t.update(TODAY))
            assertEquals(TODAY, prefs.stepDay)
            assertEquals(12500, prefs.stepLastSensor)
            // Finished day is queued, not uploaded inline.
            assertEquals(mapOf(YESTERDAY to 8000), StepUploadQueue(prefs, uploader).pending())
        }

    @Test
    fun `rollover with reboot in between counts the post-reboot steps on the new day`() = runTest {
        val prefs = FakeStepPrefs().apply {
            stepDay = YESTERDAY; stepAccumulated = 8000; stepLastSensor = 12000; stepBootCount = 3
        }
        val t = tracker(prefs, mutableListOf(40 to 4))

        assertEquals(DayTotal(TODAY, 40), t.update(TODAY))
    }

    @Test
    fun `clock moving back a day keeps counting on the stored day`() = runTest {
        val prefs = FakeStepPrefs().apply {
            stepDay = TODAY; stepAccumulated = 5000; stepLastSensor = 20000
        }
        val uploader = FakeUploader()
        val t = tracker(prefs, steps(20300, 20400), uploader)

        // Time zone change west across midnight: device date is now YESTERDAY.
        assertEquals(DayTotal(TODAY, 5300), t.update(YESTERDAY))
        assertEquals(TODAY, prefs.stepDay)
        // Back to TODAY: no reset, no lost steps.
        assertEquals(DayTotal(TODAY, 5400), t.update(TODAY))
        assertEquals(emptyMap<String, Int>(), StepUploadQueue(prefs, uploader).pending())
    }

    @Test
    fun `failed flush of a finished day is retried until accepted`() = runTest {
        val prefs = FakeStepPrefs().apply {
            stepDay = YESTERDAY; stepAccumulated = 3000; stepLastSensor = 9000
        }
        val uploader = FakeUploader(failing = true, failCode = 401) // expired JWT
        val queue = StepUploadQueue(prefs, uploader)
        val t = DailyStepTracker(FakeStepReader(steps(9100)), prefs, queue)

        t.update(TODAY)
        queue.flush()
        assertEquals(mapOf(YESTERDAY to 3000), queue.pending()) // kept, not dropped

        uploader.failing = false
        queue.flush()
        assertEquals(emptyMap<String, Int>(), queue.pending())
        assertEquals(YESTERDAY, uploader.accepted.single().localDate)
        assertEquals(3000, uploader.accepted.single().stepsToday)
    }

    companion object {
        private const val TODAY = "2026-07-13"
        private const val YESTERDAY = "2026-07-12"
    }
}
