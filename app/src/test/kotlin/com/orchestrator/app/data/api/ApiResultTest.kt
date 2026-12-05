package com.orchestrator.app.data.api

import com.orchestrator.app.data.fakes.httpError
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ApiResultTest {

    @Test
    fun `409 google_reauth_required maps to GoogleReauthRequired with account id`() {
        val e = httpError(409, """{"detail": "google_reauth_required", "account_id": "acc-1"}""").toApiError()
        assertTrue(e is ApiError.GoogleReauthRequired)
        assertEquals("acc-1", (e as ApiError.GoogleReauthRequired).accountId)
        assertFalse(e.isRetryable)
    }

    @Test
    fun `status codes map to error kinds`() {
        assertTrue(httpError(401).toApiError() is ApiError.Unauthorized)
        assertTrue(httpError(404).toApiError() is ApiError.NotFound)
        val server = httpError(502, """{"detail": "Google is down"}""").toApiError()
        assertEquals("Google is down", server.message)
        assertTrue(server.isRetryable)
        assertTrue(httpError(429).toApiError().isRetryable)
        assertFalse(httpError(400).toApiError().isRetryable)
        assertTrue(IOException("x").toApiError().isRetryable)
    }

    @Test
    fun `apiCall wraps failures`() = runTest {
        val result = apiCall<Int> { throw IOException("offline") }
        assertTrue(result.exceptionOrNull() is ApiError.Network)
        assertEquals(3, apiCall { 3 }.getOrThrow())
    }
}
