package com.orchestrator.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.orchestrator.app.data.api.SessionEvents
import com.orchestrator.app.data.store.TelemetryPrefs
import com.orchestrator.app.di.ApplicationScope
import com.orchestrator.app.notification.NotificationPoster
import com.orchestrator.app.notification.NotificationScheduler
import com.orchestrator.app.service.LocationTrackingService
import com.orchestrator.app.worker.SyncScheduler
import com.orchestrator.app.worker.TelemetryScheduler
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@HiltAndroidApp
class OrchestratorApp : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var telemetryPrefs: TelemetryPrefs

    @Inject
    lateinit var notificationPoster: NotificationPoster

    @Inject
    lateinit var notificationScheduler: NotificationScheduler

    @Inject
    lateinit var sessionEvents: SessionEvents

    @Inject
    @ApplicationScope
    lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        notificationPoster.ensureChannels()
        createLocationChannel()

        // Background sync + local notification alarms (no FCM). The sync worker is a no-op
        // while signed out; the scheduler re-plans alarms whenever cached data changes.
        SyncScheduler.enqueuePeriodic(this)
        SyncScheduler.syncWhenBackgrounded(this)
        notificationScheduler.start()
        // Session expired (JWT rejected, renewal failed): reminders keep running from the cache;
        // tell the user once to sign in again.
        sessionEvents.sessionExpired.onEach { notificationPoster.postSignInNeeded() }.launchIn(appScope)

        // Re-enqueue telemetry whenever opted in; the worker handles missing permissions.
        // NOTE: the location FGS is NOT started here — a location FGS needs a visible
        // context, so it's started from MainActivity.onStart (reboot recovery).
        if (telemetryPrefs.isEnabled()) {
            TelemetryScheduler.enqueue(this)
        }
    }

    /** Low-importance channel for the location foreground service. Created before any
     *  startForeground so the channel always exists first. */
    private fun createLocationChannel() {
        val channel = NotificationChannel(
            LocationTrackingService.CHANNEL_ID,
            LocationTrackingService.CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Ongoing location trail recording"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }
}
