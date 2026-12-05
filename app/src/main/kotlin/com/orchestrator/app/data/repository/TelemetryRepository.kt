package com.orchestrator.app.data.repository

import android.os.Build
import com.google.gson.annotations.SerializedName
import com.orchestrator.app.data.device.DeviceTokenSource
import com.orchestrator.app.data.device.DeviceTokenStore
import com.orchestrator.app.data.model.DeviceTelemetryData
import com.orchestrator.app.data.model.StepsData
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Outcome of a batch upload, surfacing the HTTP status **class** so the flush worker can
 * branch retryable-vs-poison exhaustively.
 */
sealed interface BatchResult {
    /** 2xx — rows accepted, safe to delete by id. */
    data object Sent : BatchResult
    /** 401/403 — no valid credential; keep rows, don't spin. */
    data object Unauthorized : BatchResult
    /** Network/IO, 5xx, 408, 413, 429 — transient or size-related; keep rows. */
    data class Retryable(val code: Int?) : BatchResult
    /** Other 4xx (e.g. 422 malformed sample) — the rows themselves are bad. */
    data class Poison(val code: Int) : BatchResult

    companion object {
        fun fromCode(code: Int): BatchResult = when {
            code in 200..299 -> Sent
            code == 401 || code == 403 -> Unauthorized
            code == 408 || code == 413 || code == 429 -> Retryable(code)
            code in 400..499 -> Poison(code)
            else -> Retryable(code)
        }
    }
}

/** Result of asking the backend for a device token. */
sealed interface EnrollResult {
    data class Issued(val token: String) : EnrollResult
    /** 401: the login JWT is missing or expired. Kyle has to log in once. */
    data object NeedsLogin : EnrollResult
    /** 404/405: backend without the device-token endpoint. Keep using the login JWT. */
    data object NotSupported : EnrollResult
    data object Failed : EnrollResult
}

data class DeviceTokenCreate(@SerializedName("name") val name: String)

data class DeviceTokenIssued(
    @SerializedName("id") val id: String,
    @SerializedName("token") val token: String
)

/** Telemetry-only endpoints, kept here so the shared ApiService does not need to change. */
interface TelemetryApi {
    @POST("api/device-telemetry/batch")
    suspend fun sendTelemetryBatch(@Body body: List<DeviceTelemetryData>): Response<Unit>

    @POST("api/steps")
    suspend fun sendSteps(@Body body: StepsData): Response<Unit>

    @POST("api/device-tokens")
    suspend fun createDeviceToken(@Body body: DeviceTokenCreate): Response<DeviceTokenIssued>
}

/**
 * Replaces the login JWT (added earlier in the chain by AuthInterceptor) with the device token
 * on the telemetry upload paths. Application interceptors run in the order added, and this one
 * is added last, so its header wins. The enrollment call keeps the login JWT.
 */
internal class DeviceTokenInterceptor(private val tokens: DeviceTokenSource) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val req = chain.request()
        val path = req.url.encodedPath
        val upload = path.endsWith("/api/device-telemetry/batch") || path.endsWith("/api/steps")
        val token = if (upload) tokens.get() else null
        return if (token != null) {
            chain.proceed(req.newBuilder().header("Authorization", "Bearer $token").build())
        } else {
            chain.proceed(req)
        }
    }
}

@Singleton
class TelemetryRepository @Inject constructor(
    retrofit: Retrofit,
    okHttpClient: OkHttpClient,
    // Concrete type on purpose: no DI-module binding needed for the interface.
    deviceTokenStore: DeviceTokenStore
) : StepUploader {

    private val deviceTokens: DeviceTokenSource = deviceTokenStore

    private val api: TelemetryApi = retrofit.newBuilder()
        .client(okHttpClient.newBuilder().addInterceptor(DeviceTokenInterceptor(deviceTokens)).build())
        .build()
        .create(TelemetryApi::class.java)

    fun hasDeviceToken(): Boolean = deviceTokens.get() != null

    /** Called when the device token itself is rejected (revoked): forget it and re-enroll. */
    fun dropDeviceToken() = deviceTokens.clear()

    suspend fun sendBatch(batch: List<DeviceTelemetryData>): BatchResult {
        return try {
            BatchResult.fromCode(api.sendTelemetryBatch(batch).code())
        } catch (e: IOException) {
            BatchResult.Retryable(null)
        }
    }

    override suspend fun sendSteps(body: StepsData) {
        val response = api.sendSteps(body)
        if (!response.isSuccessful) throw StepUploadException(response.code())
    }

    /** Asks for a device token using the login JWT. Saves it on success. */
    suspend fun enrollDevice(): EnrollResult {
        return try {
            val response = api.createDeviceToken(
                DeviceTokenCreate(name = "android ${Build.MANUFACTURER} ${Build.MODEL}".take(64))
            )
            val body = response.body()
            when {
                response.isSuccessful && body != null && body.token.isNotEmpty() -> {
                    deviceTokens.save(body.token)
                    EnrollResult.Issued(body.token)
                }
                response.code() == 401 -> EnrollResult.NeedsLogin
                response.code() == 404 || response.code() == 405 -> EnrollResult.NotSupported
                else -> EnrollResult.Failed
            }
        } catch (e: IOException) {
            EnrollResult.Failed
        }
    }
}
