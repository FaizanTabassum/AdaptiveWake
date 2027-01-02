import dev.adaptivewake.*
import java.time.*

fun main() {
    val now = 1_800_000_000_000L
    val plan = WakePlan("night-1", WakeMode.PULSE, now + 30 * 60_000L, 30)
    check(!plan.accepts(plan.id, now - 1, Trigger.LIGHT))
    check(plan.accepts(plan.id, now, Trigger.LIGHT))
    check(!plan.accepts("stale", now, Trigger.LIGHT))
    for (mode in WakeMode.entries) {
        val armed = plan.copy(mode = mode)
        check(!armed.accepts(plan.id, now, Trigger.MOVEMENT))
        check(!armed.accepts(plan.id, now, Trigger.RECOVERED))
        check(armed.accepts(plan.id, plan.latestMs, Trigger.FIXED))
    }
    check(plan.keepAfterTimeout(now + WakePlan.RING_MS))
    check(!plan.keepAfterTimeout(plan.latestMs))
    check(!plan.accepts("previous-night", plan.latestMs, Trigger.FIXED))
    check(!plan.accepts(plan.id, now, Trigger.FIXED))
    check(plan.accepts(plan.id, plan.latestMs, Trigger.FIXED))
    check(!plan.accepts(plan.id, plan.latestMs + WakePlan.RING_MS + 1, Trigger.FIXED))

    fun checkTime(zone: String, at: String, choice: String, expected: String) {
        val next = WakePlan.next(LocalTime.parse(choice), Instant.parse(at).toEpochMilli(), ZoneId.of(zone))
        check(Instant.ofEpochMilli(next) == Instant.parse(expected))
    }
    checkTime("Asia/Kolkata", "2026-12-26T18:00:00Z", "07:00", "2026-12-27T01:30:00Z")
    checkTime("Asia/Singapore", "2026-12-26T00:00:00Z", "08:00", "2026-12-27T00:00:00Z")
    checkTime("America/New_York", "2026-03-08T05:30:00Z", "02:30", "2026-03-08T07:30:00Z")
    checkTime("America/New_York", "2026-11-01T05:45:00Z", "01:30", "2026-11-01T06:30:00Z")
    println("Sleep-only alarm and fixed fallback checks passed")
}
