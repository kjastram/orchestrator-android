package com.orchestrator.app.data.api

import com.orchestrator.app.data.device.DeviceTokenSource
import com.orchestrator.app.data.store.AuthTokens
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adds the JWT bearer header and handles two backend answers:
 *
 * - 401 on a request sent with the JWT: renews the JWT once with the device token
 *   (`POST /auth/device-session`, one renewal at a time) and retries the request. If that is
 *   not possible the session is marked expired ([AuthTokens.markSessionExpired]: cached data
 *   and reminders stay) and [SessionEvents.loggedOut] / [SessionEvents.sessionExpired] fire.
 *   When offline during renewal the 401 is passed on and the token kept (try again later).
 * - 409 google_reauth_required -> [SessionEvents.reportGoogleReauth].
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokens: AuthTokens,
    private val deviceTokens: DeviceTokenSource,
    private val deviceSession: DeviceSessionApi,
    private val sessionEvents: SessionEvents
) : Interceptor {

    private val renewLock = Any()

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val path = originalRequest.url.encodedPath
        if (path.endsWith("/auth/login") || path.endsWith("/auth/device-session")) {
            return chain.proceed(originalRequest)
        }

        val token = tokens.getToken()
        val response = chain.proceed(originalRequest.withToken(token))

        when (response.code) {
            // Only the login JWT matters here: telemetry uploads swap in the device token
            // further down the chain, and its 401 is handled by the telemetry worker.
            401 -> if (token != null && response.request.header("Authorization") == "Bearer $token") {
                val renewed = renew(rejected = token) ?: return response
                response.close()
                val retry = chain.proceed(originalRequest.withToken(renewed))
                if (retry.code == 401 && retry.request.header("Authorization") == "Bearer $renewed") {
                    expire(renewed)
                }
                return retry
            }
            409 -> {
                val body = runCatching { response.peekBody(8 * 1024).string() }.getOrNull()
                if (body != null && body.contains(GOOGLE_REAUTH)) {
                    val accountId = runCatching {
                        JSONObject(body).optString("account_id").takeIf { it.isNotEmpty() }
                    }.getOrNull()
                    sessionEvents.reportGoogleReauth(accountId)
                }
            }
        }
        return response
    }

    /**
     * A JWT to retry with, or null to pass the 401 on. Another request may have renewed the
     * token while this one waited for the lock; then that token is used.
     */
    private fun renew(rejected: String): String? = synchronized(renewLock) {
        val current = tokens.getToken()
        if (current != null && current != rejected) return current
        if (current == null) return null // logged out or expired meanwhile
        val deviceToken = deviceTokens.get()
        if (deviceToken == null) {
            expire(rejected)
            return null
        }
        val fresh = try {
            deviceSession.newSession(deviceToken)
        } catch (e: IOException) {
            return null // offline: keep the session, the next request tries again
        }
        if (fresh == null) {
            deviceTokens.clear() // revoked or unknown
            expire(rejected)
            return null
        }
        tokens.saveToken(fresh)
        fresh
    }

    private fun expire(rejected: String) = synchronized(renewLock) {
        if (tokens.getToken() != rejected) return // already renewed, expired or logged out
        tokens.markSessionExpired()
        sessionEvents.emitSessionExpired()
    }

    private fun Request.withToken(token: String?): Request =
        if (token == null) this else newBuilder().header("Authorization", "Bearer $token").build()

    companion object {
        const val GOOGLE_REAUTH = "google_reauth_required"
    }
}
