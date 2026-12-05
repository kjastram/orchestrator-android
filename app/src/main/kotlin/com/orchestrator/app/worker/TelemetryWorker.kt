package com.orchestrator.app.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.orchestrator.app.data.db.TelemetryDao
import com.orchestrator.app.data.db.TelemetrySample
import com.orchestrator.app.data.device.BatteryProvider
import com.orchestrator.app.data.device.DailyStepTracker
import com.orchestrator.app.data.device.LocationProvider
import com.orchestrator.app.data.model.DeviceTelemetryData
import com.orchestrator.app.data.repository.EnrollResult
import com.orchestrator.app.data.repository.StepUploadQueue
import com.orchestrator.app.data.repository.TelemetryRepository
import com.orchestrator.app.data.store.TelemetryPrefs
import com.orchestrator.app.data.store.TokenStore
import com.orchestrator.app.util.hasBackgroundLocationPermission
import com.orchestrator.app.util.isoFromEpochMillis
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Flush worker (15-min): samples battery, ticks the step counter, takes a fallback GPS fix when
 * the location service is not running, then uploads the Room buffer and the step queue.
 *
 * Credentials: uses the long-lived device token when it has one; otherwise asks for one with the
 * login JWT (once per hour at most). Without a device token, uploads stop 24 h after the last
 * login because the JWT expires.
 */
@HiltWorker
class TelemetryWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val dao: TelemetryDao,
    private val batteryProvider: BatteryProvider,
    private val locationProvider: LocationProvider,
    private val dailyStepTracker: DailyStepTracker,
    private val stepQueue: StepUploadQueue,
    private val telemetryRepository: TelemetryRepository,
    private val tokenStore: TokenStore,
    private val telemetryPrefs: TelemetryPrefs
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Only the opt-out cancels the schedule. A missing location grant used to cancel it too,
        // which silently stopped battery and steps as well, until the app was opened again.
        if (!telemetryPrefs.isEnabled()) {
            TelemetryScheduler.cancel(applicationContext)
            return Result.success()
        }

        // Sampling never depends on credentials: rows wait in the buffer until upload works.
        sampleBattery()
        trackSteps()
        if (hasBackgroundLocationPermission(applicationContext)) fallbackFix()
        dao.trimTo(TelemetryFlush.MAX_BUFFERED_ROWS)

        if (!ensureCredential()) return Result.success()

        stepQueue.flush()

        val outcome = TelemetryFlush(
            dao = dao,
            send = { rows -> telemetryRepository.sendBatch(rows.map { it.toDto() }) },
            onDrop = { n, code -> Log.w(TAG, "Dropping $n malformed telemetry row(s), HTTP $code") }
        ).run()

        return when (outcome) {
            FlushOutcome.DONE -> Result.success()
            FlushOutcome.RETRY -> Result.retry()
            FlushOutcome.UNAUTHORIZED -> {
                // A rejected device token means it was revoked: forget it so the next run
                // enrolls again. A rejected login JWT just waits for the next login.
                if (telemetryRepository.hasDeviceToken()) telemetryRepository.dropDeviceToken()
                Result.success()
            }
        }
    }

    /** True when some credential is available for uploads. */
    private suspend fun ensureCredential(): Boolean {
        if (telemetryRepository.hasDeviceToken()) return true
        if (tokenStore.getToken() == null) return false

        val now = System.currentTimeMillis()
        if (now - telemetryPrefs.lastEnrollAttemptMillis >= ENROLL_RETRY_MS) {
            telemetryPrefs.lastEnrollAttemptMillis = now
            when (telemetryRepository.enrollDevice()) {
                is EnrollResult.Issued -> Log.i(TAG, "Device token issued")
                EnrollResult.NeedsLogin -> Log.w(TAG, "Login JWT expired; open the app and log in")
                EnrollResult.NotSupported -> Log.i(TAG, "Backend has no device tokens; using JWT")
                EnrollResult.Failed -> Log.w(TAG, "Device token request failed")
            }
        }
        // Fall back to the login JWT (works until it expires).
        return true
    }

    private suspend fun sampleBattery() {
        val battery = batteryProvider.read()
        dao.insert(
            TelemetrySample(
                batteryPercent = battery.percent,
                isCharging = battery.isCharging,
                batteryTempC = battery.tempC,
                batteryHealth = battery.health,
                batteryCurrentUa = battery.currentUa,
                batteryVoltageMv = battery.voltageMv,
                chargeSource = battery.chargeSource
            )
        )
    }

    /**
     * The location service stops on reboot and on every app update, and on Android 14 it can
     * only be restarted from a visible activity. The app holds background location, so the
     * worker can take a fix itself whenever the service has not run recently.
     */
    private suspend fun fallbackFix() {
        val sinceService = System.currentTimeMillis() - telemetryPrefs.lastServiceCycleMillis
        if (sinceService < SERVICE_STALE_MS) return
        val fix = locationProvider.getFix() ?: return
        if (fix.time <= telemetryPrefs.lastFixTimeMillis) return // same last-known fix again
        dao.insert(
            TelemetrySample(
                latitude = fix.latitude,
                longitude = fix.longitude,
                accuracyM = if (fix.hasAccuracy()) fix.accuracy.toDouble() else null,
                fixTimestamp = isoFromEpochMillis(fix.time)
            )
        )
        telemetryPrefs.lastFixTimeMillis = fix.time
    }

    /**
     * Ticks the daily accumulator every run and queues the running total at most once per local
     * hour. Finished days are queued by the tracker. The queue retries until the server accepts.
     */
    private suspend fun trackSteps() {
        val total = dailyStepTracker.update() ?: return
        val hourStamp = LocalDateTime.now(ZoneId.systemDefault()).format(HOUR_FORMAT)
        if (hourStamp != telemetryPrefs.stepLastUploadHour) {
            stepQueue.enqueue(total.day, total.steps)
            telemetryPrefs.stepLastUploadHour = hourStamp
        }
    }

    private fun TelemetrySample.toDto() = DeviceTelemetryData(
        batteryPercent = batteryPercent,
        isCharging = isCharging,
        batteryTempC = batteryTempC,
        batteryHealth = batteryHealth,
        latitude = latitude,
        longitude = longitude,
        accuracyM = accuracyM,
        fixTimestamp = fixTimestamp,
        batteryCurrentUa = batteryCurrentUa,
        batteryVoltageMv = batteryVoltageMv,
        chargeSource = chargeSource
    )

    companion object {
        private const val TAG = "TelemetryWorker"
        private val HOUR_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH")
        private const val ENROLL_RETRY_MS = 60 * 60_000L
        private const val SERVICE_STALE_MS = 20 * 60_000L
    }
}
