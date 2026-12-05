package com.orchestrator.app.data.model

import com.google.gson.annotations.SerializedName

data class LoginRequest(
    @SerializedName("username") val username: String,
    @SerializedName("password") val password: String
)

data class LoginResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("token_type") val tokenType: String
)

/** Error body FastAPI returns, e.g. `{"detail": "google_reauth_required", "account_id": "..."}`. */
data class ApiErrorBody(
    @SerializedName("detail") val detail: Any? = null,
    @SerializedName("account_id") val accountId: String? = null
)
