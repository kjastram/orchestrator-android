package com.orchestrator.app.data.device

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

@Singleton
class StepProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : StepReader {

    private val sensorManager: SensorManager? =
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    /**
     * Reads the cumulative-since-boot step count from [Sensor.TYPE_STEP_COUNTER]. The sensor
     * is async/on-change, so we register a listener and wait up to [TIMEOUT_MS] for the first
     * event. Returns null on timeout, missing sensor, or missing ACTIVITY_RECOGNITION grant.
     * Never throws.
     */
    override suspend fun readCumulative(): Int? {
        val sm = sensorManager ?: return null
        if (!hasActivityRecognitionPermission()) return null
        val sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null

        // The listener must be unregistered on every path. The old code only unregistered on
        // cancel/timeout, so every successful read leaked a SENSOR_DELAY_FASTEST listener for the
        // life of the process (kept alive by the location service).
        var listener: SensorEventListener? = null
        return try {
            withTimeout(TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    val delivered = AtomicBoolean(false)
                    val l = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent) {
                            if (delivered.compareAndSet(false, true) && cont.isActive) {
                                cont.resume(event.values.firstOrNull()?.toInt())
                            }
                        }

                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                    }
                    listener = l

                    val registered = sm.registerListener(
                        l, sensor, SensorManager.SENSOR_DELAY_NORMAL
                    )
                    if (!registered && cont.isActive) {
                        cont.resume(null)
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            null
        } finally {
            listener?.let {
                try {
                    sm.unregisterListener(it)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun bootCount(): Int? = try {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
            .takeIf { it >= 0 }
    } catch (_: Exception) {
        null
    }

    private fun hasActivityRecognitionPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        private const val TIMEOUT_MS = 5_000L
    }
}
