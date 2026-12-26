package dev.adaptivewake

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

enum class WakeMode(val label: String) {
    DEADLINE("Deadline"), RECOVERY("Recovery"), LIGHT("Light sleep"), PULSE("Pulse lab")
}
enum class Trigger(val label: String) {
    MOVEMENT("Waking movement"), RECOVERED("9h estimated sleep"), FIXED("Latest wake time"),
    LIGHT("Likely light sleep")
}

/** A single night. The fixed instant is resolved once when the user arms the alarm. */
data class WakePlan(
    val id: String,
    val mode: WakeMode,
    val latestMs: Long,
    val windowMinutes: Int
) {
    fun decide(nowMs: Long, estimate: SleepEstimate?, fresh: Boolean): Trigger? {
        if (nowMs >= latestMs) return Trigger.FIXED
        if (estimate == null) return null
        when (mode) {
            WakeMode.PULSE -> return null // Shadow predictions never schedule an early alarm.
            WakeMode.LIGHT -> return null // Only the paired phone can request this early alarm.
            WakeMode.DEADLINE -> if (latestMs - nowMs > windowMinutes * 60_000L) return null
            WakeMode.RECOVERY -> {
                if (estimate.sleepMs >= 9 * HOUR_MS) return Trigger.RECOVERED
                if (estimate.sleepMs < 8 * HOUR_MS) return null
            }
        }
        // Two consecutive active windows directly following sleep, never a gap or a single turn.
        val states = estimate.windows
        val n = states.size
        if (!fresh || n < 3 || states[n - 3] != SleepState.ASLEEP ||
            states[n - 2] != SleepState.AWAKE || states[n - 1] != SleepState.AWAKE) return null
        return Trigger.MOVEMENT
    }

    fun accepts(token: String?, nowMs: Long, trigger: Trigger): Boolean =
        id == token && nowMs <= latestMs + RING_MS &&
            when (trigger) {
                Trigger.FIXED -> nowMs >= latestMs
                Trigger.LIGHT -> mode == WakeMode.LIGHT && nowMs in latestMs - windowMinutes * 60_000L until latestMs
                else -> mode == WakeMode.DEADLINE || mode == WakeMode.RECOVERY
            }

    // Never silently drop the backup when an early alarm times out unacknowledged.
    fun keepAfterTimeout(nowMs: Long): Boolean = nowMs < latestMs

    companion object {
        const val HOUR_MS = 3_600_000L
        const val RING_MS = 5 * 60_000L

        fun next(time: LocalTime, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
            val day = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            for (offset in 0L..1L) {
                val local = day.plusDays(offset).atTime(time)
                val first = local.atZone(zone)
                // Gap times shift forward. During a repeated hour choose the next occurrence.
                for (candidate in listOf(first, first.withLaterOffsetAtOverlap())) {
                    val at = candidate.toInstant().toEpochMilli()
                    if (at > nowMs) return at
                }
            }
            error("No upcoming alarm time")
        }
    }
}
