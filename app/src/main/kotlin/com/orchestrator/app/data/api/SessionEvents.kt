package com.orchestrator.app.data.api

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * App-wide auth/session signals raised from the network layer.
 *
 * - [loggedOut] fires when the session ended (401 that could not be renewed; token cleared
 *   already). The nav graph listens and returns to Login. [sessionExpired] fires with it.
 * - [googleReauthRequired] holds Google account ids whose refresh token the backend reported
 *   as dead (`409 {detail: "google_reauth_required", account_id}`). Settings/Calendar show a
 *   banner telling the user to rerun the connect script.
 */
@Singleton
class SessionEvents @Inject constructor() {

    private val _loggedOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val loggedOut: SharedFlow<Unit> = _loggedOut.asSharedFlow()

    private val _googleReauthRequired = MutableStateFlow<Set<String>>(emptySet())
    val googleReauthRequired: StateFlow<Set<String>> = _googleReauthRequired.asStateFlow()

    private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The JWT was rejected and could not be renewed (the app posts a sign-in notification). */
    val sessionExpired: SharedFlow<Unit> = _sessionExpired.asSharedFlow()

    fun emitLoggedOut() {
        _loggedOut.tryEmit(Unit)
    }

    /** Session expired: also sends the UI to Login ([loggedOut]). */
    fun emitSessionExpired() {
        _sessionExpired.tryEmit(Unit)
        _loggedOut.tryEmit(Unit)
    }

    /** [accountId] may be null when the backend did not say which account failed. */
    fun reportGoogleReauth(accountId: String?) {
        _googleReauthRequired.update { it + (accountId ?: UNKNOWN_ACCOUNT) }
    }

    /** Replace the set from fresh account data (accounts whose `last_error` is set). */
    fun setGoogleReauth(accountIds: Set<String>) {
        _googleReauthRequired.value = accountIds
    }

    companion object {
        const val UNKNOWN_ACCOUNT = "unknown"
    }
}
