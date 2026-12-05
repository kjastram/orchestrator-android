package com.orchestrator.app.ui.settings

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.orchestrator.app.BuildConfig
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.model.GoogleAccount
import com.orchestrator.app.data.model.UserCalendar
import com.orchestrator.app.data.repository.AccountRepository
import com.orchestrator.app.data.repository.AuthRepository
import com.orchestrator.app.data.repository.CalendarRepository
import com.orchestrator.app.data.store.AppPrefs
import com.orchestrator.app.data.store.NotificationPrefs
import com.orchestrator.app.data.store.TelemetryPrefs
import com.orchestrator.app.service.LocationTrackingService
import com.orchestrator.app.util.hasBackgroundLocationPermission
import com.orchestrator.app.worker.TelemetryScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalTime
import javax.inject.Inject

data class TelemetryUiState(
    val enabled: Boolean = false,
    /** Fully granted and running. */
    val active: Boolean = false,
    /** Foreground granted, still needs "Allow all the time". */
    val awaitingBackgroundGrant: Boolean = false,
    val activityRecognitionGranted: Boolean = false,
    val ignoringBatteryOptimizations: Boolean = false
)

data class SettingsUiState(
    val username: String? = null,
    val accounts: List<GoogleAccount> = emptyList(),
    val accountsLoading: Boolean = true,
    val reauthAccountIds: Set<String> = emptySet(),
    val calendars: List<UserCalendar> = emptyList(),
    val notifications: NotificationPrefs = NotificationPrefs(),
    val lastSyncAt: Instant? = null,
    val versionName: String = BuildConfig.VERSION_NAME,
    val versionCode: Int = BuildConfig.VERSION_CODE,
    val baseUrl: String = BuildConfig.BASE_URL,
    val isDebug: Boolean = BuildConfig.DEBUG
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val application: Application,
    private val telemetryPrefs: TelemetryPrefs,
    private val appPrefs: AppPrefs,
    private val authRepository: AuthRepository,
    private val accountRepository: AccountRepository,
    private val calendarRepository: CalendarRepository,
    sessionEvents: SessionEvents
) : ViewModel() {

    private val accountsLoading = MutableStateFlow(true)

    val uiState: StateFlow<SettingsUiState> = combine(
        combine(appPrefs.username, appPrefs.notificationPrefs, appPrefs.lastSyncAt, ::Triple),
        accountRepository.accounts,
        accountsLoading,
        sessionEvents.googleReauthRequired,
        calendarRepository.calendars
    ) { (username, notif, lastSync), accounts, loading, reauth, calendars ->
        SettingsUiState(
            username = username,
            accounts = accounts,
            accountsLoading = loading && accounts.isEmpty(),
            reauthAccountIds = reauth,
            calendars = calendars,
            notifications = notif,
            lastSyncAt = lastSync
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    private val _telemetry = MutableStateFlow(readTelemetry())
    val telemetry: StateFlow<TelemetryUiState> = _telemetry.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        viewModelScope.launch {
            accountRepository.refresh()
            accountsLoading.value = false
        }
        viewModelScope.launch { calendarRepository.refreshCalendars() }
    }

    // ---- Account ----

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            if (telemetryPrefs.isEnabled()) disableTelemetry()
            authRepository.logout()
            onDone()
        }
    }

    // ---- Calendars ----

    fun setCalendarVisible(id: String, visible: Boolean) {
        viewModelScope.launch {
            calendarRepository.setVisible(id, visible)
                .onFailure { _messages.send("Couldn't update calendar: ${it.message}") }
        }
    }

    fun refreshCalendars() {
        viewModelScope.launch {
            accountsLoading.value = true
            accountRepository.refresh()
            calendarRepository.refreshCalendars(force = true)
                .onFailure { _messages.send("Couldn't refresh calendars: ${it.message}") }
            accountsLoading.value = false
        }
    }

    // ---- Notifications ----

    fun setEventReminders(enabled: Boolean) = launchPref { appPrefs.setEventReminders(enabled) }
    fun setTodoReminders(enabled: Boolean) = launchPref { appPrefs.setTodoReminders(enabled) }
    fun setTodoDefaultTime(time: LocalTime) = launchPref { appPrefs.setTodoDefaultTime(time) }
    fun setSuggestions(enabled: Boolean) = launchPref { appPrefs.setSuggestions(enabled) }

    private fun launchPref(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ---- Telemetry (prefs + scheduling owned by the telemetry code) ----

    /** User flipped the switch on: persist intent; the screen drives the permission steps. */
    fun onEnableRequested() {
        telemetryPrefs.setEnabled(true)
        _telemetry.update { it.copy(enabled = true) }
    }

    fun onDisable() = disableTelemetry()

    /** After the foreground [FINE, COARSE] request resolves. */
    fun onForegroundResult() {
        if (!hasForegroundLocationPermission()) {
            disableTelemetry()
            return
        }
        if (hasBackgroundLocationPermission(application)) activateTelemetry()
        else _telemetry.update { it.copy(awaitingBackgroundGrant = true) }
    }

    /** ON_RESUME: pick up grants made in system settings, stop if revoked. */
    fun refreshOnResume() {
        if (telemetryPrefs.isEnabled()) {
            if (hasBackgroundLocationPermission(application)) {
                activateTelemetry()
            } else if (_telemetry.value.active) {
                stopTracking()
                _telemetry.update { it.copy(active = false) }
            }
        }
        _telemetry.update {
            readTelemetry().copy(awaitingBackgroundGrant = it.awaitingBackgroundGrant && !it.active)
        }
    }

    private fun readTelemetry() = TelemetryUiState(
        enabled = telemetryPrefs.isEnabled(),
        active = telemetryPrefs.isEnabled() && hasBackgroundLocationPermission(application),
        activityRecognitionGranted = hasActivityRecognitionPermission(),
        ignoringBatteryOptimizations = isIgnoringBatteryOptimizations()
    )

    private fun activateTelemetry() {
        if (!_telemetry.value.active) {
            ContextCompat.startForegroundService(
                application,
                Intent(application, LocationTrackingService::class.java)
            )
            TelemetryScheduler.enqueue(application)
        }
        _telemetry.update { it.copy(enabled = true, active = true, awaitingBackgroundGrant = false) }
    }

    private fun disableTelemetry() {
        telemetryPrefs.setEnabled(false)
        stopTracking()
        _telemetry.update { it.copy(enabled = false, active = false, awaitingBackgroundGrant = false) }
    }

    private fun stopTracking() {
        application.stopService(Intent(application, LocationTrackingService::class.java))
        TelemetryScheduler.cancel(application)
    }

    fun hasForegroundLocationPermission(): Boolean =
        granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    fun hasActivityRecognitionPermission(): Boolean = granted(Manifest.permission.ACTIVITY_RECOGNITION)

    private fun isIgnoringBatteryOptimizations(): Boolean =
        application.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(application.packageName) == true

    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(application, permission) == PackageManager.PERMISSION_GRANTED
}
