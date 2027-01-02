package dev.adaptivewake

import kotlin.math.sqrt

/** Evidence is scoped to one dismissal. No samples from the alarm vibration or earlier sleep. */
class WakeCheck(val since: Long) {
    private var previous = 0L
    private var last = 0L
    private var sample = 0L
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private val bursts = IntArray(18)
    private var lastMovement = 0L

    @Synchronized fun lostContact() {
        previous = 0L
        last = 0L
        bursts.fill(0)
        lastMovement = 0L
    }
    @Synchronized fun prediction(end: Long, awake: Boolean, score: Double) {
        if (end < since + 30_000 || end <= last) return
        previous = last
        last = if (awake && score in 0.65..1.0) end else 0L
    }
    @Synchronized fun motion(at: Long, a: Float, b: Float, c: Float) {
        // Ignore the motor settling and reject samples delivered from before the dismissal.
        if (at - since !in 5_000L until CHECK_MS || at - sample < 75L) return
        val delta = sqrt((a-x)*(a-x) + (b-y)*(b-y) + (c-z)*(c-z))
        if (at - sample <= 500 && delta in 1.2f..35f) {
            val slot = ((at-since)/10_000).toInt()
            bursts[slot]++
            if (bursts[slot] >= 4) lastMovement = at
        }
        sample = at
        x = a
        y = b
        z = c
    }
    @Synchronized fun ready(now: Long) = now - since in CHECK_MS..(CHECK_MS + 45_000) &&
        previous > 0 && last - previous in 25_000..35_000 && now - last in 0..45_000 &&
        bursts.count { it >= 4 } >= 3 && now - lastMovement in 0..60_000
}
