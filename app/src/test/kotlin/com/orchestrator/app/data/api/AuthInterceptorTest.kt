package com.orchestrator.app.data.api

import com.orchestrator.app.data.device.DeviceTokenSource
import com.orchestrator.app.data.store.AuthTokens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AuthInterceptorTest {

    private class FakeTokens(@Volatile var jwt: String? = "jwt-old", @Volatile var expired: Boolean = false) : AuthTokens {
        override fun getToken() = jwt
        override fun saveToken(token: String) { jwt = token; expired = false }
        override fun clearToken() { jwt = null }
        override fun markSessionExpired() { jwt = null; expired = true }
        override fun isSessionExpired() = expired
        override fun clearSession() { jwt = null; expired = false }
    }

    private class FakeDeviceTokens(var token: String? = "odt_1") : DeviceTokenSource {
        override fun get() = token
        override fun save(token: String) { this.token = token }
        override fun clear() { token = null }
    }

    private class FakeSession(val answer: () -> String?) : DeviceSessionApi {
        val calls = AtomicInteger()
        override fun newSession(deviceToken: String): String? {
            calls.incrementAndGet()
            return answer()
        }
    }

    /** Terminal interceptor standing in for the server: 200 only for [validJwt]. */
    private class FakeServer(@Volatile var validJwt: String) : Interceptor {
        val seen = java.util.Collections.synchronizedList(mutableListOf<String?>())
        override fun intercept(chain: Interceptor.Chain): Response {
            val auth = chain.request().header("Authorization")
            seen += auth
            val ok = auth == "Bearer $validJwt"
            return Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (ok) 200 else 401)
                .message(if (ok) "OK" else "Unauthorized")
                .body("{}".toResponseBody(null))
                .build()
        }
    }

    private fun client(auth: AuthInterceptor, server: FakeServer) =
        OkHttpClient.Builder().addInterceptor(auth).addInterceptor(server).build()

    private fun get(client: OkHttpClient): Int =
        client.newCall(Request.Builder().url("http://test/api/tasks").build()).execute().use { it.code }

    @Test
    fun `401 renews the JWT with the device token and retries`() {
        val tokens = FakeTokens()
        val session = FakeSession { "jwt-new" }
        val events = SessionEvents()
        val server = FakeServer(validJwt = "jwt-new")
        val code = get(client(AuthInterceptor(tokens, FakeDeviceTokens(), session, events), server))
        assertEquals(200, code)
        assertEquals("jwt-new", tokens.jwt)
        assertFalse(tokens.expired)
        assertEquals(listOf("Bearer jwt-old", "Bearer jwt-new"), server.seen)
    }

    @Test
    fun `rejected device token expires the session but keeps it distinct from logout`() = runTest {
        val tokens = FakeTokens()
        val devices = FakeDeviceTokens()
        val events = SessionEvents()
        val server = FakeServer(validJwt = "never")
        val code = get(client(AuthInterceptor(tokens, devices, FakeSession { null }, events), server))
        assertEquals(401, code)
        assertNull(tokens.jwt)
        assertTrue(tokens.expired)
        assertNull("revoked device token is dropped", devices.token)
        assertNotNull(withTimeoutOrNull(1_000) { events.sessionExpired.first() } ?: Unit)
    }

    @Test
    fun `no device token expires the session without a renewal call`() {
        val tokens = FakeTokens()
        val session = FakeSession { "jwt-new" }
        get(client(AuthInterceptor(tokens, FakeDeviceTokens(null), session, SessionEvents()), FakeServer("never")))
        assertEquals(0, session.calls.get())
        assertTrue(tokens.expired)
    }

    @Test
    fun `offline during renewal keeps the session`() {
        val tokens = FakeTokens()
        val session = FakeSession { throw IOException("offline") }
        val code = get(client(AuthInterceptor(tokens, FakeDeviceTokens(), session, SessionEvents()), FakeServer("never")))
        assertEquals(401, code)
        assertEquals("jwt-old", tokens.jwt)
        assertFalse(tokens.expired)
    }

    @Test
    fun `concurrent 401s renew only once`() {
        val tokens = FakeTokens()
        val started = CountDownLatch(1)
        val session = FakeSession { started.await(2, TimeUnit.SECONDS); Thread.sleep(50); "jwt-new" }
        val server = FakeServer(validJwt = "jwt-new")
        val c = client(AuthInterceptor(tokens, FakeDeviceTokens(), session, SessionEvents()), server)
        val pool = Executors.newFixedThreadPool(4)
        val results = (1..4).map { pool.submit<Int> { get(c) } }
        started.countDown()
        val codes = results.map { it.get(5, TimeUnit.SECONDS) }
        pool.shutdown()
        assertEquals(listOf(200, 200, 200, 200), codes)
        assertEquals(1, session.calls.get())
    }

    @Test
    fun `requests sent without a token are passed through`() {
        val tokens = FakeTokens(jwt = null)
        val session = FakeSession { "jwt-new" }
        val code = get(client(AuthInterceptor(tokens, FakeDeviceTokens(), session, SessionEvents()), FakeServer("x")))
        assertEquals(401, code)
        assertEquals(0, session.calls.get())
        assertFalse(tokens.expired)
    }
}
