package dev.adaptivewake

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class SleepState(val label: String) {
    UNKNOWN("Unknown"), AWAKE("Awake"), SETTLING("Settling"), ASLEEP("Likely asleep")
}

const val WINDOW_MS = 30_000L

fun clockTime(unixMs: Long): String = Instant.ofEpochMilli(unixMs)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))

fun span(milliseconds: Long): String {
    val secs = milliseconds / 1000
    return buildString {
        if (secs >= 3600) append("${secs / 3600}h ")
        append("${secs / 60 % 60}m")
        if (secs % 60 != 0L) append(" ${secs % 60}s")
    }
}

class SleepEstimate(val windows: List<SleepState>, val awakenings: Int) {
    val onsetMs = windows.indexOf(SleepState.ASLEEP).takeIf { it >= 0 }?.times(WINDOW_MS)
    val sleepMs = windows.count { it == SleepState.ASLEEP } * WINDOW_MS
    val unknownMs = windows.count { it == SleepState.UNKNOWN } * WINDOW_MS

    fun summary(start: Long): String = buildString {
        if (onsetMs == null) append("No onset detected")
        else {
            appendLine("Est. sleep  ${span(sleepMs)}")
            appendLine("Onset  ${clockTime(start + onsetMs)}")
            append("Wake events  $awakenings")
        }
        if (unknownMs > 0) append("\nUnknown  ${span(unknownMs)}")
    }
}

/**
 * Experimental motion heuristic. Each window stores seconds with usable data and
 * seconds with movement as two bit masks. No raw samples are retained here.
 * Use elapsed sensor time, not callback time. Streams can be batched independently.
 */
class SleepEstimator {
    private class Window {
        var covered = 0
        var moved = 0
        var lostContact = false
        var endContact: Boolean? = null
        var latestContactMs = -1L
    }

    private val windows = mutableListOf<Window>()
    var contactLost = false
        private set
    private var lastContactMs = -1L
    private var previousMs = -1L
    private var px = 0f
    private var py = 0f
    private var pz = 0f

    private fun window(ms: Long): Window {
        val i = (ms / WINDOW_MS).toInt()
        while (windows.size <= i) windows.add(Window())
        return windows[i]
    }

    fun motion(ms: Long, x: Float, y: Float, z: Float) {
        if (ms !in 0 until LIMIT_MS || ms <= previousMs) return
        // Reject corrupt and zero-filled samples. A stationary accelerometer includes gravity.
        if (!x.isFinite() || !y.isFinite() || !z.isFinite() || x*x + y*y + z*z < 1f) return
        val w = window(ms)
        val bit = 1 shl ((ms % WINDOW_MS) / 1000).toInt()
        w.covered = w.covered or bit
        val dx = x - px
        val dy = y - py
        val dz = z - pz
        if (previousMs >= 0 && ms - previousMs <= 1000 &&
            dx*dx + dy*dy + dz*dz >= MOVEMENT * MOVEMENT) {
            w.moved = w.moved or bit
        }
        previousMs = ms
        px = x
        py = y
        pz = z
    }

    // A missing or delayed pulse is not itself evidence that the watch was removed.
    fun pulse(ms: Long, bpm: Float, accuracy: Int) {
        if (ms !in 0 until LIMIT_MS) return
        val contact = when {
            accuracy == -1 -> false // Android SENSOR_STATUS_NO_CONTACT
            accuracy > 0 && bpm.isFinite() && bpm >= 1 -> true
            else -> return
        }
        val w = window(ms)
        if (ms >= lastContactMs) {
            lastContactMs = ms
            contactLost = !contact
        }
        if (!contact) w.lostContact = true
        if (ms >= w.latestContactMs) {
            w.latestContactMs = ms
            w.endContact = contact
        }
    }

    /** Recompute from compact windows so late pulse batches can correct provisional labels. */
    fun estimate(elapsedMs: Long): SleepEstimate {
        val size = (elapsedMs.coerceIn(0, LIMIT_MS) / WINDOW_MS).toInt()
        val states = MutableList(size) { SleepState.UNKNOWN }
        var contact = true
        var asleep = false
        var quiet = 0
        var wakeCount = 0
        var pendingWake = false
        for (i in states.indices) {
            val w = windows.getOrNull(i)
            val offWrist = !contact || w?.lostContact == true
            contact = w?.endContact ?: contact
            if (w == null || offWrist || w.covered.countOneBits() < 24) {
                // Never bridge gaps with inferred sleep or count them as awakenings.
                quiet = 0
                asleep = false
                pendingWake = false
                continue
            }
            val still = w.moved.countOneBits() <= 2
            if (asleep) {
                if (still) {
                    if (pendingWake) states[i - 1] = SleepState.ASLEEP
                    states[i] = SleepState.ASLEEP
                    pendingWake = false
                } else if (pendingWake) {
                    states[i - 1] = SleepState.AWAKE
                    states[i] = SleepState.AWAKE
                    wakeCount++
                    asleep = false
                    pendingWake = false
                    quiet = 0
                } else {
                    // A single active window remains unknown until the next arrives.
                    pendingWake = true
                }
            } else if (!still) {
                quiet = 0
                states[i] = SleepState.AWAKE
            } else {
                quiet++
                states[i] = SleepState.SETTLING
                if (quiet == ONSET_WINDOWS) {
                    asleep = true
                    for (j in i + 1 - quiet..i) states[j] = SleepState.ASLEEP
                }
            }
        }
        return SleepEstimate(states, wakeCount)
    }

    companion object {
        const val LIMIT_MS = 12 * 3600_000L
        private const val MOVEMENT = 0.45f // m/s² change between adjacent samples
        private const val ONSET_WINDOWS = 20 // ten quiet minutes, backdated to first quiet window
    }
}
