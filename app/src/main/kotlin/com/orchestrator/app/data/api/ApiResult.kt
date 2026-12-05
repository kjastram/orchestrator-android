package com.orchestrator.app.data.api

import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

/** Classified API failure. Repositories return these inside [Result.failure]. */
sealed class ApiError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No connection / timeout. Safe to retry later. */
    class Network(cause: Throwable) : ApiError("You're offline", cause)

    /** 401: renewal failed or offline during renewal; see [AuthInterceptor]. */
    class Unauthorized : ApiError("Session expired, please sign in again")

    /** 409 google_reauth_required: rerun the Google connect script for [accountId]. */
    class GoogleReauthRequired(val accountId: String?) :
        ApiError("Google account needs to be reconnected")

    class NotFound : ApiError("Not found")

    /** Any other HTTP error. 5xx and 429 are retryable. */
    class Http(val code: Int, detail: String?) : ApiError(detail ?: "Server error ($code)") {
        val retryable: Boolean get() = code >= 500 || code == 429
    }

    class Unknown(cause: Throwable) : ApiError(cause.message ?: "Something went wrong", cause)
}

/** True when the same call may succeed later without changes (offline, 5xx, 429). */
val Throwable.isRetryable: Boolean
    get() = this is ApiError.Network || (this is ApiError.Http && this.retryable)

fun Throwable.toApiError(): ApiError = when (this) {
    is ApiError -> this
    is IOException -> ApiError.Network(this)
    is HttpException -> {
        val body = runCatching { response()?.errorBody()?.string() }.getOrNull()
        when (code()) {
            401 -> ApiError.Unauthorized()
            404 -> ApiError.NotFound()
            409 -> if (body?.contains(AuthInterceptor.GOOGLE_REAUTH) == true) {
                ApiError.GoogleReauthRequired(parseField(body, "account_id"))
            } else {
                ApiError.Http(409, parseField(body, "detail"))
            }
            else -> ApiError.Http(code(), parseField(body, "detail"))
        }
    }
    else -> ApiError.Unknown(this)
}

/** Runs [block], mapping failures to [ApiError]. Never swallows cancellation. */
suspend inline fun <T> apiCall(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e.toApiError())
}

/** For `Response<Unit>` endpoints (DELETE): non-2xx becomes an [HttpException]. */
fun retrofit2.Response<Unit>.requireSuccess() {
    if (!isSuccessful) throw HttpException(this)
}

private fun parseField(body: String?, field: String): String? {
    if (body.isNullOrBlank()) return null
    // Minimal parse without org.json so it also works in JVM unit tests.
    val regex = Regex("\"" + Regex.escape(field) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
    return regex.find(body)?.groupValues?.get(1)
}
