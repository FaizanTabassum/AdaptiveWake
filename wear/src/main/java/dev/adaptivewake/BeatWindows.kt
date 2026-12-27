package dev.adaptivewake

import kotlin.math.abs
import kotlin.math.sqrt

/** Independent, non-overlapping segments of observed peak timestamps. No BPM interpolation. */
class BeatWindows {
    private class Segment {
        var hasPulse = false
        var rejected = false
        var previous = -1L
        var lastInterval = 0.0
        var covered = 0.0
        var pairs = 0
        var squares = 0.0
    }

    private val segments = mutableMapOf<Int, Segment>()
    private var latest = -1L
    var intervals = 0
        private set

    private fun segment(ms: Long) = segments.getOrPut((ms / WINDOW_MS).toInt()) { Segment() }

    // Heart rate and beat batches may arrive in either order. Finalize only after sensor flush.
    fun pulse(ms: Long, valid: Boolean) {
        if (ms !in 0 until SleepEstimator.LIMIT_MS) return
        val s = segment(ms)
        if (valid) s.hasPulse = true else s.rejected = true
    }

    fun peak(elapsedNs: Long, confidence: Float) {
        if (elapsedNs <= latest || elapsedNs >= SleepEstimator.LIMIT_MS * 1_000_000L) return
        latest = elapsedNs
        val s = segment(elapsedNs / 1_000_000L)
        if (confidence !in 0.8f..1f) {
            s.rejected = true
            s.previous = -1L
            return
        }
        val previous = s.previous
        s.previous = elapsedNs
        if (previous < 0) return
        val ms = (elapsedNs - previous) / 1_000_000.0
        if (ms !in 300.0..2000.0) {
            s.rejected = true
            s.lastInterval = 0.0
            return
        }
        intervals++
        s.covered += ms
        if (s.lastInterval > 0) {
            val delta = ms - s.lastInterval
            if (abs(delta) > 0.2 * s.lastInterval) s.rejected = true
            s.squares += delta * delta
            s.pairs++
        }
        s.lastInterval = ms
    }

    fun rmssd(index: Int): Double? {
        val s = segments[index] ?: return null
        if (s.rejected || !s.hasPulse || s.covered < 20_000 || s.pairs < 12) return null
        return sqrt(s.squares / s.pairs)
    }
}
