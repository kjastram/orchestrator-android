package com.orchestrator.app.data.api

import com.orchestrator.app.data.store.TokenStore
import okhttp3.Interceptor
import okhttp3.Response
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adds the JWT bearer header, and turns two backend answers into app-wide events:
 * 401 -> token cleared + [SessionEvents.loggedOut]; 409 google_reauth_required ->
 * [SessionEvents.reportGoogleReauth]. The response is passed on unchanged.
 */
@Singleton
class AuthInterceptor @Inject constructor(
    private val tokenStore: TokenStore,
    private val sessionEvents: SessionEvents
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()

        if (originalRequest.url.encodedPath.contains("/auth/login")) {
            return chain.proceed(originalRequest)
        }

        val token = tokenStore.getToken()
        val request = if (token != null) {
            originalRequest.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            originalRequest
        }
        val response = chain.proceed(request)

        when (response.code) {
            // Only end the session if the login JWT was what got rejected: telemetry uploads
            // swap in a device token further down the chain.
            401 -> if (token != null && response.request.header("Authorization") == "Bearer $token") {
                tokenStore.clearToken()
                sessionEvents.emitLoggedOut()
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

    companion object {
        const val GOOGLE_REAUTH = "google_reauth_required"
    }
}
