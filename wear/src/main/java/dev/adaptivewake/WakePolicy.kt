package dev.adaptivewake

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

enum class WakeMode(val label: String) {
    // Preserve old plan names for fixed alarms already armed during an upgrade.
    DEADLINE("Fixed alarm"), RECOVERY("Fixed alarm"), LIGHT("Phone sleep"), PULSE("Light sleep")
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
    fun accepts(token: String?, nowMs: Long, trigger: Trigger): Boolean =
        id == token && nowMs <= latestMs + RING_MS &&
            when (trigger) {
                Trigger.FIXED -> nowMs >= latestMs
                Trigger.LIGHT -> mode in setOf(WakeMode.LIGHT, WakeMode.PULSE) && nowMs in latestMs - windowMinutes * 60_000L until latestMs
                else -> false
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
