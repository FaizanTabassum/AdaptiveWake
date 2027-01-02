package dev.adaptivewake.phone

import android.content.Context
import com.sleepcycle.sdk.*
import dev.adaptivewake.LightDetector
import dev.adaptivewake.StageWindow
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// The SDK is process-wide. Do not let a rapid stop/start race an older session's cleanup.
private val sdkLock = Mutex()

internal suspend fun analyze(
    context: Context, key: String, plan: StageWindow, request: suspend (String) -> String
): Unit = sdkLock.withLock {
    var started = false
    try {
        val features = withContext(Dispatchers.IO) {
            SleepCycleSdk.initialize(context = context, apiKey = key,
                telemetry = TelemetryConfig(analytics = false, errorReporting = false))
        }
        if (!features.realTimeSleepStaging) throw NightEnded("This key lacks real-time sleep staging.")
        suspend fun confirmPlan() {
            if (request(plan.id) != plan.encode()) throw NightEnded("Watch alarm ended or changed.")
        }
        confirmPlan()
        val detector = LightDetector(plan)
        coroutineScope {
            var healthy = true
            launch(start = CoroutineStart.UNDISPATCHED) {
                SleepCycleSdk.audioHealthFlow.collect { update ->
                    healthy = update.status == AudioHealthStatus.HEALTHY
                    if (!healthy) {
                        detector.reset()
                        StageService.status = "No usable audio. The watch keeps its fixed alarm."
                    }
                }
            }
            val night = withContext(Dispatchers.IO) {
                SleepCycleSdk.clearActiveSessions()
                SleepCycleSdk.startAnalysis(config = SleepAnalysisConfig(
                    useAudio = true, useAccelerometer = false
                )).also { started = true }
            }
            StageService.status = "Listening · Waiting for a sleep estimate"
            launch {
                while (isActive) {
                    delay(60_000)
                    confirmPlan()
                }
            }
            SleepCycleSdk.sleepStageFlow.collect { prediction ->
                if (!healthy || prediction.sessionId != night) return@collect
                val end = (prediction.interval.endSecondsUtc * 1000.0).toLong()
                val light = prediction.stage == SleepStage.LIGHT
                StageService.status = "Listening · Estimated ${prediction.stage.name.lowercase()}"
                val candidate = detector.predict(end, light, prediction.probabilities.light.toDouble(),
                    System.currentTimeMillis()) ?: return@collect
                val reply = request(candidate)
                if (reply == StageWindow.RING) throw NightEnded("Light sleep detected. Watch alarm requested.")
                throw NightEnded("Early alarm not confirmed. Check the fixed alarm on the watch.")
            }
        }
    } finally {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                if (started) SleepCycleSdk.stopAnalysis()
            } finally {
                SleepCycleSdk.clear(context)
            }
        }
    }
}
