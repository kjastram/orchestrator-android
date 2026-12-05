package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.model.GoogleAccount
import com.orchestrator.app.data.model.toDomain
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connected Google accounts (read-only in the app; accounts are connected with
 * `backend/scripts/google_connect.py` on the Linux box). Kept in memory.
 */
@Singleton
class AccountRepository @Inject constructor(
    private val api: ApiService,
    private val sessionEvents: SessionEvents
) {
    private val _accounts = MutableStateFlow<List<GoogleAccount>>(emptyList())
    val accounts: StateFlow<List<GoogleAccount>> = _accounts.asStateFlow()

    suspend fun refresh(): Result<List<GoogleAccount>> =
        apiCall { api.getGoogleAccounts() }.map { dtos ->
            val list = dtos.map { it.toDomain() }
            _accounts.value = list
            sessionEvents.setGoogleReauth(list.filter { it.needsReauth }.mapTo(HashSet()) { it.id })
            list
        }

    fun clear() {
        _accounts.value = emptyList()
    }
}
