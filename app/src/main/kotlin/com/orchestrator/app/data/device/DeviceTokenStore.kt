package com.orchestrator.app.data.device

import android.app.Application
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Holds the long-lived per-device telemetry token (`odt_...`) issued by
 * `POST /api/device-tokens`. It can only write telemetry and steps, so background uploads keep
 * working after the 24 h login JWT expires. Stored apart from the login token so logging in
 * again does not touch it.
 */
interface DeviceTokenSource {
    fun get(): String?
    fun save(token: String)
    fun clear()
}

@Singleton
class DeviceTokenStore @Inject constructor(context: Application) : DeviceTokenSource {

    private val prefs by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "orchestrator_device_token",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    override fun get(): String? = prefs.getString(KEY, null)

    override fun save(token: String) {
        prefs.edit().putString(KEY, token).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val KEY = "device_token"
    }
}
