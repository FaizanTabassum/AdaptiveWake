import dev.adaptivewake.*
import dev.adaptivewake.SleepState.*
import java.time.*

fun main() {
    val now = 1_800_000_000_000L
    val hour = WakePlan.HOUR_MS
    val plan = WakePlan("night-1", WakeMode.DEADLINE, now + 30 * 60_000L, 30)
    val movement = SleepEstimate(List(20) { ASLEEP } + listOf(AWAKE, AWAKE), 1)
    check(plan.decide(now - 1, movement, true) == null)
    check(plan.decide(now, movement, true) == Trigger.MOVEMENT)
    check(plan.decide(now, movement, false) == null)
    check(plan.decide(now, SleepEstimate(listOf(ASLEEP, UNKNOWN, AWAKE, AWAKE), 0), true) == null)
    check(plan.decide(now, SleepEstimate(listOf(ASLEEP, ASLEEP, AWAKE), 0), true) == null)
    check(plan.decide(plan.latestMs - 1, null, false) == null)
    check(plan.decide(plan.latestMs, null, false) == Trigger.FIXED)
    check(plan.decide(plan.latestMs + 1, movement, true) == Trigger.FIXED)
    check(plan.keepAfterTimeout(now + WakePlan.RING_MS))
    check(!plan.keepAfterTimeout(plan.latestMs))
    check(!plan.accepts("previous-night", plan.latestMs, Trigger.FIXED))
    check(!plan.accepts(plan.id, now, Trigger.FIXED))
    check(plan.accepts(plan.id, plan.latestMs, Trigger.FIXED))
    check(!plan.accepts(plan.id, plan.latestMs + WakePlan.RING_MS + 1, Trigger.FIXED))

    val recovery = plan.copy(mode = WakeMode.RECOVERY, latestMs = now + 11 * hour)
    fun result(sleep: Long, motion: Boolean) = SleepEstimate(
        List(30) { SETTLING } + List(60) { UNKNOWN } + List(10) { AWAKE } +
            List((sleep / WINDOW_MS).toInt()) { ASLEEP } +
            if (motion) listOf(AWAKE, AWAKE) else emptyList(), 1)
    check(recovery.decide(now + 9 * hour, result(8 * hour - WINDOW_MS, true), true) == null)
    check(recovery.decide(now + 9 * hour, result(8 * hour, true), true) == Trigger.MOVEMENT)
    check(recovery.decide(now + 9 * hour, result(8 * hour, false), true) == null)
    check(recovery.decide(now + 10 * hour, result(9 * hour, false), true) == Trigger.RECOVERED)
    check(recovery.decide(recovery.latestMs, null, false) == Trigger.FIXED)
    check(recovery.decide(recovery.latestMs, result(9 * hour, true), true) == Trigger.FIXED)

    fun checkTime(zone: String, at: String, choice: String, expected: String) {
        val next = WakePlan.next(LocalTime.parse(choice), Instant.parse(at).toEpochMilli(), ZoneId.of(zone))
        check(Instant.ofEpochMilli(next) == Instant.parse(expected))
    }
    checkTime("Asia/Kolkata", "2026-12-26T18:00:00Z", "07:00", "2026-12-27T01:30:00Z")
    checkTime("Asia/Singapore", "2026-12-26T00:00:00Z", "08:00", "2026-12-27T00:00:00Z")
    checkTime("America/New_York", "2026-03-08T05:30:00Z", "02:30", "2026-03-08T07:30:00Z")
    checkTime("America/New_York", "2026-11-01T05:45:00Z", "01:30", "2026-11-01T06:30:00Z")
    // One extra completed window accounts for the recorder's batching delay.
    check(runNight(WakeMode.DEADLINE, 36, 26..29) == (29 to Trigger.MOVEMENT))
    check(runNight(WakeMode.DEADLINE, 100, 26..29) == null)
    check(runNight(WakeMode.RECOVERY, 965, 960..964) == (963 to Trigger.MOVEMENT))
    check(runNight(WakeMode.RECOVERY, 965, 960..964, 300..419) == null)
    check(runNight(WakeMode.RECOVERY, 1082, IntRange.EMPTY) == (1081 to Trigger.RECOVERED))
    println("Alarm policy and live sensor simulation checks passed")
}

/** Feed batched 5 Hz samples through the same live estimator used by RecorderService. */
private fun runNight(mode: WakeMode, windows: Int, moving: IntRange, gap: IntRange = IntRange.EMPTY): Pair<Int, Trigger>? {
    val base = 1_800_000_000_000L
    val alarm = WakePlan("simulation", mode, base + (windows + 4) * WINDOW_MS, 15)
    SessionLog(java.io.Writer.nullWriter(), 0L, base, 90).use { log ->
        for (i in 0 until windows) {
            if (i !in gap) repeat(150) { n ->
                val x = if (i in moving && n % 2 == 0) 1.2f else 0.2f
                log.motion(i * WINDOW_MS * 1_000_000 + n * 200_000_000L, x, 0.4f, 9.8f, 3)
            }
            val ms = (i + 1) * WINDOW_MS
            val ns = ms * 1_000_000
            log.live(ns)
            val trigger = alarm.decide(base + ms, log.liveEstimate, log.freshMovement(ns))
            if (trigger != null) return (i + 1) to trigger
        }
    }
    return null
}
