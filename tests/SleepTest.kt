import dev.adaptivewake.*
import dev.adaptivewake.SleepState.*

/** A half minute of 5 Hz motion. Moving samples rotate the gravity vector at constant norm. */
private fun SleepEstimator.feed(index: Int, moving: Boolean = false, seconds: Int = 30) {
    repeat(seconds * 5) { n ->
        val x = if (moving && n % 2 == 0) -1f else 1f
        motion(index * WINDOW_MS + n * 200, x, 0f, 9.7f)
    }
}

fun main() {
    val onset = SleepEstimator()
    repeat(20) { onset.feed(it) }
    check(onset.estimate(599_999).onsetMs == null)
    check(onset.estimate(600_000).onsetMs == 0L)
    check(onset.estimate(600_000).sleepMs == 600_000L)
    onset.feed(20, moving = true)
    check(onset.estimate(21 * WINDOW_MS).windows.last() == UNKNOWN)
    onset.feed(21)
    check(onset.estimate(22 * WINDOW_MS).sleepMs == 22 * WINDOW_MS)
    check(onset.estimate(22 * WINDOW_MS).awakenings == 0)

    val night = SleepEstimator()
    repeat(54) { night.feed(it, moving = it < 4 || it in 26..29) }
    val r = night.estimate(54 * WINDOW_MS + 28_000)
    check(r.onsetMs == 120_000L && r.awakenings == 1)
    check(r.sleepMs == 46 * WINDOW_MS)
    check(r.windows.slice(26..29).all { it == AWAKE })
    check(r.windows[30] == ASLEEP)
    check(night.estimate(32 * WINDOW_MS).windows.last() == SETTLING)

    val gaps = SleepEstimator()
    repeat(40) { if (it != 20) gaps.feed(it) }
    val interrupted = gaps.estimate(40 * WINDOW_MS)
    check(interrupted.unknownMs == WINDOW_MS && interrupted.awakenings == 0)
    check(interrupted.sleepMs == 20 * WINDOW_MS)
    check(interrupted.windows.last() == SETTLING)
    gaps.feed(40, seconds = 23)
    check(gaps.estimate(41 * WINDOW_MS).windows.last() == UNKNOWN)

    // Delayed heart batches after motion. No-contact persists until a reliable reading.
    val removal = SleepEstimator()
    repeat(45) { removal.feed(it) }
    removal.pulse(20 * WINDOW_MS, 0f, -1)
    removal.pulse(21 * WINDOW_MS, 70f, 0)
    removal.pulse(22 * WINDOW_MS, Float.NaN, 3)
    removal.pulse(24 * WINDOW_MS, 64f, 3)
    val off = removal.estimate(45 * WINDOW_MS)
    check(off.windows.slice(20..24).all { it == UNKNOWN })
    check(off.sleepMs == 40 * WINDOW_MS && off.awakenings == 0)

    val bad = SleepEstimator()
    repeat(3000) {
        bad.motion(it * 200L, Float.NaN, 1f, 2f)
        bad.motion(it * 200L, 0f, 0f, 0f)
    }
    check(bad.estimate(600_000).unknownMs == 600_000L)
    check(bad.estimate(Long.MAX_VALUE).windows.size == 1440)
    println("Sleep estimator checks passed")
}
