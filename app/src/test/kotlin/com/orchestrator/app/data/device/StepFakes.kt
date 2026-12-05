package com.orchestrator.app.data.device

import com.orchestrator.app.data.model.StepsData
import com.orchestrator.app.data.repository.StepUploadException
import com.orchestrator.app.data.repository.StepUploader
import com.orchestrator.app.data.store.StepPrefs

class FakeStepPrefs : StepPrefs {
    override var stepDay: String = ""
    override var stepAccumulated: Int = 0
    override var stepLastSensor: Int = -1
    override var stepLastUploadHour: String = ""
    override var stepBootCount: Int = -1
    override var stepPendingUploads: String = ""
}

/** Scripted readings; each entry is (steps, bootCount). */
class FakeStepReader(private val readings: MutableList<Pair<Int?, Int?>>) : StepReader {
    private var boot: Int? = null
    override suspend fun readCumulative(): Int? {
        if (readings.isEmpty()) return null
        val (steps, b) = readings.removeAt(0)
        boot = b
        return steps
    }
    override fun bootCount(): Int? = boot
}

fun steps(vararg values: Int?): MutableList<Pair<Int?, Int?>> =
    values.map { it to null as Int? }.toMutableList()

/** Fails with [failCode] (or an IOException when failCode == -1) while [failing] is true. */
class FakeUploader(var failing: Boolean = false, var failCode: Int = 500) : StepUploader {
    val sent = mutableListOf<StepsData>()
    val accepted = mutableListOf<StepsData>()
    override suspend fun sendSteps(body: StepsData) {
        sent += body
        if (failing) {
            if (failCode == -1) throw java.io.IOException("offline")
            throw StepUploadException(failCode)
        }
        accepted += body
    }
}
