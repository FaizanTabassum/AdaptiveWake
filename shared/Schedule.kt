package dev.adaptivewake

import java.time.*
import java.util.UUID
import java.time.format.DateTimeFormatter
import java.util.Locale

const val MINUTE = 60_000L
const val CHECK_MS = 3 * MINUTE
const val EVERY_DAY = 127
val weekdays = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

fun displayTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))

// Day zero is Monday. A zero mask is a one-time alarm.
data class Rule(
    val id: String = UUID.randomUUID().toString(),
    val hour: Int = 7, val minute: Int = 0, val days: Int = EVERY_DAY,
    val window: Int = 30, val enabled: Boolean = true, val label: String = "",
    val snooze: Int = 5, val mode: String = "PULSE"
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9-]{1,64}")) && hour in 0..23 && minute in 0..59)
        require(days in 0..127 && window in listOf(15,30,45,60) && snooze in listOf(5,10,15))
        require(label.length <= 32 && label.none { it.isISOControl() })
        require(mode in listOf("PULSE", "LIGHT", "DEADLINE", "RECOVERY"))
    }
    val time get() = String.format(Locale.US,"%02d:%02d",hour,minute)
    val repeat get() = when (days) {
        0 -> "Once"
        EVERY_DAY -> "Every day"
        31 -> "Weekdays"
        96 -> "Weekends"
        else -> weekdays.filterIndexed { i,_ -> days and (1 shl i) != 0 }.joinToString(" ")
    }

    // Pick a local calendar day, never add a fixed 24 h across DST changes.
    fun next(now: Long, zone: ZoneId = ZoneId.systemDefault(), completed: Long = 0): Long {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val done = if (completed == 0L) null else Instant.ofEpochMilli(completed).atZone(zone).toLocalDate()
        for (i in 0L..8) {
            val date = today.plusDays(i)
            if (done != null && date <= done) continue
            if (days != 0 && days and (1 shl (date.dayOfWeek.value - 1)) == 0) continue
            val local = date.atTime(hour, minute).atZone(zone)
            for (z in listOf(local,local.withLaterOffsetAtOverlap())) {
                val at = z.toInstant().toEpochMilli()
                if (at > now) return at
            }
        }
        error("No alarm in the next week")
    }
}

enum class Step { WAITING, RINGING, CHECKING, SNOOZED, UNANSWERED }
data class Episode(
    val step: Step = Step.WAITING, val first: Long = 0, val firstDismiss: Long = 0,
    val rings: Int = 0, val snoozes: Int = 0, val dismissals: Int = 0,
    val early: Boolean = false, val since: Long = 0, val due: Long = 0
) {
    fun ring(now: Long, light: Boolean) = copy(step = Step.RINGING, first = if (rings == 0) now else first,
        rings = rings + 1, early = if (rings == 0) light else early, since = now, due = now + 5 * MINUTE)
    fun pause(now: Long, latest: Long, action: Step, minutes: Int): Episode {
        require(step == Step.RINGING && action in listOf(Step.CHECKING, Step.SNOOZED, Step.UNANSWERED))
        val dismiss = action == Step.CHECKING
        val snooze = action == Step.SNOOZED
        val next = now + if (snooze) minutes * MINUTE else CHECK_MS
        return copy(step = action, since = now, due = if (latest > now) minOf(next, latest) else next,
            firstDismiss = if (dismiss && firstDismiss == 0L) now else firstDismiss,
            snoozes = snoozes + if (snooze) 1 else 0, dismissals = dismissals + if (dismiss) 1 else 0)
    }
}

data class Entry(val rule: Rule, val at: Long, val token: String = UUID.randomUUID().toString(),
                 val session: Episode = Episode()) {
    val active get() = session.step != Step.WAITING
    val due get() = if (active) session.due else at
    fun acceptsAction(id: String?, count: Int) = id == token && session.step == Step.RINGING && session.rings == count
    fun advance(now: Long, zone: ZoneId = ZoneId.systemDefault()): Entry =
        if (rule.days == 0) Entry(rule.copy(enabled = false), 0)
        else Entry(rule, rule.next(now, zone, at))
}
data class Morning(val label: String, val scheduled: Long, val ended: Long, val result: String,
                   val session: Episode, val zone: String = ZoneId.systemDefault().id) {
    val latency get() = (ended - session.first).coerceAtLeast(0)
}
