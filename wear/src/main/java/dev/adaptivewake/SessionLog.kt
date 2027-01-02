package dev.adaptivewake

import java.io.Closeable
import java.io.Writer
import kotlin.math.roundToInt

/** Times are anchored once so a clock correction or delayed batch cannot shift individual samples. */
class SessionLog(
    private val out: Writer,
    private val originNs: Long,
    private val unixStartMs: Long,
    private val batteryStart: Int?,
    pulseModel: PulseModel? = null,
    wakeWindow: StageWindow? = null
) : Closeable {
    var motionCount = 0L
        private set
    var validPulseCount = 0L
        private set
    var lastPulse: Int? = null
        private set
    var pulseTimeNs = 0L
        private set
    private val estimator by lazy { SleepEstimator() }
    private val detector = wakeWindow?.let { LightDetector(it) }
    private var receivedMs = 0L
    private var candidate: Long? = null
    var lightRequest: String? = null
        private set
    private val totals = mutableMapOf<PulseStage?, Long>()
    private val stages = mutableListOf<PulseStage?>()
    private val marks = mutableSetOf<Int>()
    private var beats: BeatWindows? = null
    val beatStatus: String
        get() = beats?.let {
            if (it.intervals == 0) "Waiting for beats" else "Beat intervals  ${it.intervals}"
        } ?: "BPM only"
    var onStage: ((Long, PulsePrediction?) -> Unit)? = null
    private var stageEnd = 0L
    private var lastStage: PulsePrediction? = null
    private val windows = pulseModel?.let { model ->
        PulseWindows { end, features ->
            val prediction = model.predict(features)
            val stage = prediction?.stage
            totals[stage] = totals.getOrDefault(stage, 0L) + WINDOW_MS
            stages.add(stage)
            lastStage = prediction
            stageEnd = end
            if (receivedMs > 0) onStage?.invoke(unixStartMs + end, prediction)
            marker("stage", originNs + end * 1_000_000, null,
                if (prediction == null) "UNKNOWN" else "${prediction.stage} ${prediction.score}")
            if (candidate == null && receivedMs > 0) lightRequest = detector?.predict(
                    unixStartMs + end, stage == PulseStage.LIGHT, prediction?.score ?: 0.0,
                    unixStartMs + receivedMs)
            if (candidate == null && lightRequest != null) {
                candidate = unixStartMs + receivedMs
                marker("candidate", originNs + receivedMs * 1_000_000, null, "Light sleep candidate")
            }
        }
    }
    private var lastWindow = -1L
    var liveEstimate: SleepEstimate? = null
        private set
    private var liveSummary = ""
    private var lastCheckpoint = originNs
    private var lastMotion = originNs
    private var longestMotionGap = 0L

    init {
        out.write("event,elapsed_ms,unix_ms,x,y,z,bpm,accuracy,battery_pct,detail\n")
        marker("start", originNs, batteryStart)
        if (windows != null) sensor("Pulse lab v1")
        out.flush()
    }

    private fun prefix(event: String, ns: Long): String {
        val elapsed = (ns - originNs) / 1_000_000
        return "$event,$elapsed,${unixStartMs + elapsed}"
    }

    private fun marker(event: String, ns: Long, battery: Int?, detail: String = "") {
        val safeDetail = detail.replace(Regex("[,\\r\\n]"), " ")
        out.write("${prefix(event, ns)},,,,,,${battery ?: ""},$safeDetail\n")
    }

    fun sensor(description: String) = marker("sensor", originNs, null, description)

    fun enableBeats() {
        if (windows != null && beats == null) beats = BeatWindows()
    }

    fun beat(ns: Long, confidence: Float, receivedNs: Long) {
        val tracker = beats ?: return
        if (ns !in originNs..receivedNs || ns - originNs >= SleepEstimator.LIMIT_MS * 1_000_000L) return
        tracker.peak(ns - originNs, confidence)
        marker("beat", ns, null, "${ns - originNs} $confidence")
    }

    fun motion(ns: Long, x: Float, y: Float, z: Float, accuracy: Int) {
        if (ns < originNs || windows != null) return
        out.write("${prefix("motion", ns)},$x,$y,$z,,$accuracy,,\n")
        estimator.motion((ns - originNs) / 1_000_000, x, y, z)
        motionCount++
        longestMotionGap = maxOf(longestMotionGap, ns - lastMotion)
        lastMotion = ns
    }

    fun pulse(ns: Long, bpm: Float, accuracy: Int, receivedNs: Long = ns) {
        if (ns < originNs) return
        if (windows != null && (ns > receivedNs || (pulseTimeNs != 0L && ns <= pulseTimeNs))) return
        // Keep unreliable/off-wrist events in the log but never display them as a reading.
        out.write("${prefix("heart", ns)},,,,$bpm,$accuracy,,\n")
        val ms = (ns - originNs) / 1_000_000
        val valid = accuracy > 0 && bpm.isFinite() && bpm >= 1
        if (windows != null) {
            receivedMs = (receivedNs - originNs) / 1_000_000
            lastPulse = if (valid && bpm in 30f..200f) bpm.toInt() else null
            if (lastPulse == null) {
                detector?.reset()
                receivedMs = 0
            }
            beats?.pulse(ms, lastPulse != null)
            windows.sample(ms, bpm.toDouble(), accuracy)
            if (lastPulse == null) lastStage = null
        } else {
            estimator.pulse(ms, bpm, accuracy)
            lastPulse = if (valid) bpm.toInt() else null
        }
        pulseTimeNs = ns
        if (lastPulse != null) validPulseCount++
    }

    fun markAwake(nowNs: Long) {
        // Independent reference label. Never feed it into the estimator.
        if (windows != null && nowNs >= originNs)
            marks.add(((nowNs - originNs) / 1_000_000 / WINDOW_MS).toInt())
        marker("awake", nowNs, null, "User marked awake")
        out.flush()
    }

    fun live(nowNs: Long): String {
        if (windows != null) {
            val age = (nowNs - originNs) / 1_000_000 - stageEnd
            val stage = lastStage?.takeIf { age in 0..StageWindow.MAX_AGE }
            return when {
                stage != null -> "Estimated · ${stage.stage.label}"
                stageEnd < 120_000L -> "Learning pulse · 2 min"
                else -> "Stage unknown"
            }
        }
        // Leave one extra window for batched samples. Stop uses all complete windows.
        val elapsed = ((nowNs - originNs) / 1_000_000 - WINDOW_MS).coerceAtLeast(0)
        val complete = elapsed / WINDOW_MS
        if (complete != lastWindow) {
            lastWindow = complete
            val estimate = estimator.estimate(elapsed)
            liveEstimate = estimate
            val state = estimate.windows.lastOrNull()?.label ?: "Collecting data"
            liveSummary = "$state\nEst. sleep  ${span(estimate.sleepMs)}"
        }
        return liveSummary
    }

    fun freshMovement(nowNs: Long): Boolean = motionCount > 0 &&
        nowNs - lastMotion in 0..45_000_000_000L && !estimator.contactLost

    fun checkpoint(nowNs: Long, battery: () -> Int?) {
        if (nowNs - lastCheckpoint < 60_000_000_000L) return
        marker("battery", nowNs, battery())
        out.flush()
        lastCheckpoint = nowNs
    }

    fun finish(nowNs: Long, battery: Int?, reason: String): String {
        receivedMs = 0 // Closing a file can never generate an alarm candidate.
        windows?.advance((nowNs - originNs) / 1_000_000)
        val variability = stages.indices.mapNotNull { i ->
            val value = beats?.rmssd(i) ?: return@mapNotNull null
            marker("rmssd", originNs + (i + 1) * WINDOW_MS * 1_000_000L, null, value.toString())
            value
        }.sorted()
        marker("stop", nowNs, battery, reason)
        out.flush()
        val gap = maxOf(longestMotionGap, nowNs - lastMotion) / 1_000_000L
        val duration = (nowNs - originNs) / 1_000_000_000L
        return buildString {
            appendLine(reason)
            appendLine("${duration / 60} min ${duration % 60} sec")
            if (windows != null) {
                appendLine("Sleep estimates")
                if (stages.isNotEmpty()) {
                    val scored = stages.count { it != null }
                    appendLine("Stages scored  ${100 * scored / stages.size}%")
                }
                if (marks.isNotEmpty()) {
                    val known = marks.mapNotNull { stages.getOrNull(it) }
                    if (known.isNotEmpty())
                        appendLine("Awake checks  ${known.count { it == PulseStage.AWAKE }}/${known.size} matched")
                    if (known.size < marks.size) appendLine("Unscored checks  ${marks.size - known.size}")
                }
                for (stage in PulseStage.entries)
                    appendLine("${stage.label}  ${span(totals[stage] ?: 0)}")
                appendLine("Unknown  ${span(totals[null] ?: 0)}")
                if (variability.isNotEmpty()) {
                    val middle = variability.size / 2
                    val median = (variability[middle] + variability[(variability.size - 1) / 2]) / 2
                    appendLine("Median RMSSD  ${median.roundToInt()} ms")
                    appendLine("Beat quality  ${variability.size}/${stages.size} windows")
                } else appendLine(if (beats == null) "BPM only" else "No usable beat windows")
                if (detector != null) appendLine(candidate?.let { "Light sleep at  ${clockTime(it)}" } ?: "No early pick")
                if (batteryStart != null && battery != null) append("Battery  $batteryStart% → $battery%")
                return@buildString
            }
            val result = estimator.estimate((nowNs - originNs) / 1_000_000)
            appendLine(result.summary(unixStartMs))
            if (validPulseCount == 0L) appendLine("Motion only")
            appendLine()
            appendLine("Motion  $motionCount")
            append("Valid pulse  $validPulseCount")
            if (motionCount > 0) append("\nMax motion gap  ${gap / 1000}.${gap / 100 % 10} s")
            if (batteryStart != null && battery != null) append("\nBattery  $batteryStart% → $battery%")
        }
    }

    override fun close() = out.close()
}

/** Export only the derived timeline. Keep raw heart, beat and device data in private storage. */
fun writePulseSummary(input: Sequence<String>, output: Writer) {
    var lab = false
    var complete = false
    var hasStages = false
    for (line in input) {
        when (line.substringBefore(',')) {
            "event", "start", "awake", "candidate", "rmssd" -> Unit
            "sensor" -> if (line.substringAfterLast(',').startsWith("Pulse lab")) lab = true else continue
            "stage" -> hasStages = true
            "stop" -> complete = true
            else -> continue
        }
        output.write(line)
        output.write("\n")
    }
    check(lab && complete && hasStages) { "No completed Pulse lab windows" }
}
