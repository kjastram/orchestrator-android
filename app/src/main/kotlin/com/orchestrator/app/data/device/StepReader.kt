package com.orchestrator.app.data.device

/**
 * Cumulative-since-boot step reader. Seam over [StepProvider] so [DailyStepTracker] can be
 * unit-tested with a scripted fake instead of Android's SensorManager.
 */
interface StepReader {
    suspend fun readCumulative(): Int?

    /**
     * Number of boots since factory reset (Settings.Global.BOOT_COUNT), or null if unknown.
     * Lets the tracker see a reboot even when the new since-boot count has already passed the
     * last stored reading (the "sensor < last" check alone misses that case).
     */
    fun bootCount(): Int? = null
}
