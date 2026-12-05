package com.orchestrator.app.data.store

/**
 * Persisted daily-step accumulator state. Extracted from [TelemetryPrefs] so [com.orchestrator
 * .app.data.device.DailyStepTracker] can be unit-tested on the JVM with a map-backed fake.
 */
interface StepPrefs {
    var stepDay: String
    var stepAccumulated: Int
    var stepLastSensor: Int
    var stepLastUploadHour: String

    /** Settings.Global.BOOT_COUNT at the last sensor reading, or -1 when unknown. */
    var stepBootCount: Int

    /**
     * Day totals waiting to be uploaded, encoded as `yyyy-MM-dd=steps` pairs joined by `,`.
     * Owned by [com.orchestrator.app.data.repository.StepUploadQueue].
     */
    var stepPendingUploads: String
}
