package dev.adaptivewake

// A mechanical notch can be fractional. Count samples, not driver-specific magnitudes.
internal fun bezelStep(scroll: Float, vertical: Float): Int {
    val delta = if (scroll == 0f) vertical else scroll
    return when {
        !delta.isFinite() || delta == 0f -> 0
        delta < 0f -> 1
        else -> -1
    }
}

internal fun turnWheel(value: Int, steps: Int, count: Int) = Math.floorMod(value + steps, count)

internal enum class Tick { SOFT, NORMAL, ACCENT }

internal class TickCadence {
    private var last = -1_000L

    // Throttle the motor during fast turns without dropping any time changes.
    fun next(now: Long, accent: Boolean): Tick? {
        val gap = now - last
        if (gap < 32) return null
        last = now
        return when {
            accent -> Tick.ACCENT
            gap < 90 -> Tick.SOFT
            else -> Tick.NORMAL
        }
    }
}

// The picker owns the draft until the user accepts it. Selecting a field never steps it.
internal class TimeDraft(var hour: Int, var minute: Int, var window: Int, var field: Field) {
    enum class Field { HOUR, MINUTE, WINDOW }

    fun turn(steps: Int) {
        when (field) {
            Field.HOUR -> hour = turnWheel(hour, steps, 24)
            Field.MINUTE -> minute = turnWheel(minute, steps, 60)
            Field.WINDOW -> window = (turnWheel(window / 15 - 1, steps, 4) + 1) * 15
        }
    }

    fun next(): Boolean {
        if (field != Field.HOUR) return false
        field = Field.MINUTE
        return true
    }
}

internal fun wakeRange(latestMs: Long, minutes: Int) =
    "${clockTime(latestMs - minutes * 60_000L).take(5)} – ${clockTime(latestMs).take(5)}"
