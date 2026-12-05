package com.orchestrator.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.orchestrator.app.data.store.TelemetryPrefs
import com.orchestrator.app.worker.TelemetryScheduler
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Re-enqueues the telemetry worker after a reboot and after every app update (Obtainium
 * install). It does not start the location service: on Android 14 a location foreground service
 * started from a broadcast throws a SecurityException. The worker takes fallback fixes until the
 * app is next opened.
 */
@AndroidEntryPoint
class TelemetryBootReceiver : BroadcastReceiver() {

    @Inject
    lateinit var telemetryPrefs: TelemetryPrefs

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (telemetryPrefs.isEnabled()) TelemetryScheduler.enqueue(context)
            }
        }
    }
}
