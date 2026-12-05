package com.orchestrator.app.data.store

import android.app.Application
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import javax.inject.Inject
import javax.inject.Singleton

/** Login JWT plus the "session expired" flag (see [AuthTokens]). */
interface AuthTokens {
    fun getToken(): String?
    /** Saves a fresh JWT and clears the expired flag. */
    fun saveToken(token: String)
    fun clearToken()
    /**
     * The JWT was rejected and couldn't be renewed. Unlike an explicit logout, the cached data
     * and reminders stay until the user signs in again.
     */
    fun markSessionExpired()
    fun isSessionExpired(): Boolean
    /** Explicit logout: no token, not expired. */
    fun clearSession()
}

@Singleton
class TokenStore @Inject constructor(private val context: Application) : AuthTokens {

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "orchestrator_secure_prefs",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun saveToken(token: String) {
        prefs.edit().putString(KEY_AUTH_TOKEN, token).remove(KEY_SESSION_EXPIRED).apply()
    }

    override fun getToken(): String? = prefs.getString(KEY_AUTH_TOKEN, null)

    override fun clearToken() {
        prefs.edit().remove(KEY_AUTH_TOKEN).apply()
    }

    override fun markSessionExpired() {
        prefs.edit().remove(KEY_AUTH_TOKEN).putBoolean(KEY_SESSION_EXPIRED, true).apply()
    }

    override fun isSessionExpired(): Boolean = prefs.getBoolean(KEY_SESSION_EXPIRED, false)

    override fun clearSession() {
        prefs.edit().remove(KEY_AUTH_TOKEN).remove(KEY_SESSION_EXPIRED).apply()
    }

    companion object {
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_SESSION_EXPIRED = "session_expired"
    }
}
