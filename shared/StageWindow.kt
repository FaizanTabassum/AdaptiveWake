package dev.adaptivewake

/** Request/reply contract shared by the watch and phone. No audio leaves the phone. */
data class StageWindow(val id: String, val latestMs: Long, val minutes: Int) {
    private val startMs = latestMs - minutes * 60_000L

    fun encode() = "$id:$latestMs:$minutes"
    fun allows(first: Long, second: Long, now: Long): Boolean =
        first in startMs until latestMs && second in startMs until latestMs &&
            second - first in 25_000L..35_000L && now in second until latestMs &&
            now - second <= MAX_AGE

    fun accepts(request: String, now: Long): Boolean {
        val fields = request.split(':')
        return fields.size == 3 && fields[0] == id &&
            allows(fields[1].toLongOrNull() ?: return false, fields[2].toLongOrNull() ?: return false, now)
    }

    companion object {
        const val PATH = "/adaptivewake/stages/v1"
        const val RING = "ring"
        const val MAX_AGE = 45_000L

        fun decode(reply: String, now: Long): StageWindow? {
            val fields = reply.split(':')
            if (fields.size != 3 || fields[0].isBlank()) return null
            val latest = fields[1].toLongOrNull() ?: return null
            val minutes = fields[2].toIntOrNull() ?: return null
            if (latest <= now || latest - now > 12 * 3_600_000L || minutes !in listOf(15, 30, 45, 60)) return null
            return StageWindow(fields[0], latest, minutes)
        }
    }
}

/** Only consecutive confident LIGHT estimates count. Reset on missing or unhealthy input. */
class LightDetector(private val window: StageWindow) {
    private var previous: Long? = null
    private var last = Long.MIN_VALUE

    fun reset() { previous = null }

    fun predict(endMs: Long, light: Boolean, probability: Double, now: Long): String? {
        if (endMs <= last || endMs > now || endMs < now - StageWindow.MAX_AGE) {
            reset()
            return null
        }
        last = endMs
        val first = previous
        previous = if (light && probability in 0.65..1.0) endMs else null
        if (previous == null || first == null || !window.allows(first, endMs, now)) return null
        return "${window.id}:$first:$endMs"
    }
}
