package com.orchestrator.app.data.api

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.orchestrator.app.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Trades the long-lived device token (`odt_...`) for a fresh login JWT. */
interface DeviceSessionApi {
    /**
     * The new JWT, or null if the backend rejected the device token (401/403).
     * @throws IOException when offline or on a 5xx (try again later).
     */
    fun newSession(deviceToken: String): String?
}

/**
 * `POST /auth/device-session` with `Authorization: Bearer <device token>`. Uses its own
 * OkHttp client without [AuthInterceptor], since it is called from inside that interceptor.
 */
@Singleton
class DeviceSessionClient @Inject constructor(private val gson: Gson) : DeviceSessionApi {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private data class SessionResponse(@SerializedName("access_token") val accessToken: String?)

    override fun newSession(deviceToken: String): String? {
        val request = Request.Builder()
            .url(BuildConfig.BASE_URL.trimEnd('/') + "/auth/device-session")
            .header("Authorization", "Bearer $deviceToken")
            .post(ByteArray(0).toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            return when {
                response.isSuccessful ->
                    gson.fromJson(response.body?.string(), SessionResponse::class.java)?.accessToken
                        ?.takeIf { it.isNotEmpty() }
                response.code == 401 || response.code == 403 -> null
                else -> throw IOException("device-session HTTP ${response.code}")
            }
        }
    }
}
