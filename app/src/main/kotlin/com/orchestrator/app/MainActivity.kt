package com.orchestrator.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.repository.AuthRepository
import com.orchestrator.app.data.store.TelemetryPrefs
import com.orchestrator.app.nav.AppNavGraph
import com.orchestrator.app.service.LocationTrackingService
import com.orchestrator.app.ui.theme.OrchestratorTheme
import com.orchestrator.app.util.hasBackgroundLocationPermission
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableSharedFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var authRepository: AuthRepository
    @Inject lateinit var sessionEvents: SessionEvents
    @Inject lateinit var telemetryPrefs: TelemetryPrefs

    /** Deep links arriving while running (launchMode singleTop -> onNewIntent). */
    private val newIntents = MutableSharedFlow<Intent>(extraBufferCapacity = 4)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val loggedIn = authRepository.isLoggedIn()
        setContent {
            OrchestratorTheme {
                AppNavGraph(
                    isLoggedIn = loggedIn,
                    loggedOut = sessionEvents.loggedOut,
                    newIntents = newIntents
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // NEW_TASK (added by some launchers/PendingIntents) makes handleDeepLink recreate the
        // task; the activity is already running, so navigate in place.
        intent.flags = intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK.inv()
        setIntent(intent)
        newIntents.tryEmit(intent)
    }

    /**
     * Sole reboot-recovery path for the location FGS. A `location` foreground service cannot
     * start from BOOT_COMPLETED on API 31+, so it's started here from a visible context when
     * opted-in + perms present. Starting an already-running FGS is a safe no-op.
     */
    override fun onStart() {
        super.onStart()
        if (telemetryPrefs.isEnabled() && hasBackgroundLocationPermission(this)) {
            ContextCompat.startForegroundService(this, Intent(this, LocationTrackingService::class.java))
        }
    }
}
