package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.db.AppDatabase
import com.orchestrator.app.data.device.DeviceTokenStore
import com.orchestrator.app.data.model.LoginRequest
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.store.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepository @Inject constructor(
    private val api: ApiService,
    private val tokenStore: TokenStore,
    private val appPrefs: AppPrefs,
    private val db: AppDatabase,
    private val accountRepository: AccountRepository,
    private val deviceTokenStore: DeviceTokenStore
) {

    suspend fun login(username: String, password: String): Result<Unit> =
        apiCall { api.login(LoginRequest(username, password)) }.map { response ->
            tokenStore.saveToken(response.accessToken)
            appPrefs.setUsername(username)
        }

    /** Clears the login + device tokens and all cached calendar/todo data (telemetry buffer untouched). */
    suspend fun logout() {
        tokenStore.clearToken()
        deviceTokenStore.clear()
        appPrefs.clearSession()
        accountRepository.clear()
        withContext(Dispatchers.IO) { db.clearAllTables() }
    }

    fun isLoggedIn(): Boolean = tokenStore.getToken() != null
}
