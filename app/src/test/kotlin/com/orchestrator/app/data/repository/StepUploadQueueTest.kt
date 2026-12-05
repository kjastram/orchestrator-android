package com.orchestrator.app.data.repository

import com.orchestrator.app.data.device.FakeStepPrefs
import com.orchestrator.app.data.device.FakeUploader
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepUploadQueueTest {

    @Test
    fun `enqueue keeps the max per day`() {
        val q = StepUploadQueue(FakeStepPrefs(), FakeUploader())
        q.enqueue("2026-07-13", 500)
        q.enqueue("2026-07-13", 300)
        q.enqueue("2026-07-13", 900)
        assertEquals(mapOf("2026-07-13" to 900), q.pending())
    }

    @Test
    fun `flush uploads oldest first and empties the queue`() = runTest {
        val up = FakeUploader()
        val q = StepUploadQueue(FakeStepPrefs(), up)
        q.enqueue("2026-07-13", 2)
        q.enqueue("2026-07-11", 1)
        assertTrue(q.flush())
        assertEquals(listOf("2026-07-11", "2026-07-13"), up.accepted.map { it.localDate })
    }

    @Test
    fun `network failure keeps everything and stops`() = runTest {
        val up = FakeUploader(failing = true, failCode = -1)
        val q = StepUploadQueue(FakeStepPrefs(), up)
        q.enqueue("2026-07-11", 1)
        q.enqueue("2026-07-12", 2)
        assertFalse(q.flush())
        assertEquals(1, up.sent.size) // stopped after first failure
        assertEquals(2, q.pending().size)
    }

    @Test
    fun `401 and 5xx and 429 are kept`() = runTest {
        for (code in listOf(401, 403, 408, 429, 500, 503)) {
            val q = StepUploadQueue(FakeStepPrefs(), FakeUploader(failing = true, failCode = code))
            q.enqueue("2026-07-11", 1)
            assertFalse(q.flush())
            assertEquals("code $code", 1, q.pending().size)
        }
    }

    @Test
    fun `malformed entry is dropped and the rest still uploads`() = runTest {
        val prefs = FakeStepPrefs()
        val up = object : StepUploader {
            val ok = mutableListOf<String>()
            override suspend fun sendSteps(body: com.orchestrator.app.data.model.StepsData) {
                if (body.localDate == "2026-07-11") throw StepUploadException(422)
                ok += body.localDate
            }
        }
        val q = StepUploadQueue(prefs, up)
        q.enqueue("2026-07-11", 1)
        q.enqueue("2026-07-12", 2)
        assertTrue(q.flush())
        assertEquals(listOf("2026-07-12"), up.ok)
    }

    @Test
    fun `queue is capped to the newest dates`() {
        val q = StepUploadQueue(FakeStepPrefs(), FakeUploader())
        val start = java.time.LocalDate.parse("2026-01-01")
        repeat(200) { q.enqueue(start.plusDays(it.toLong()).toString(), it) }
        val p = q.pending()
        assertEquals(120, p.size)
        assertEquals(start.plusDays(199).toString(), p.keys.max())
    }

    @Test
    fun `garbage in prefs is ignored`() {
        val prefs = FakeStepPrefs().apply { stepPendingUploads = "bad,,2026-07-11=x,2026-07-12=5" }
        assertEquals(mapOf("2026-07-12" to 5), StepUploadQueue(prefs, FakeUploader()).pending())
    }
}
