import dev.adaptivewake.SessionLog
import java.io.File
import java.io.StringWriter

fun main(args: Array<String>) {
    val t0 = 30_000_000_000L
    val unix = 1_800_000_000_000L
    val text = StringWriter()
    SessionLog(text, t0, unix, null).use { log ->
        log.motion(t0 - 1, 1f, 2f, 3f, 3)
        check(log.motionCount == 0L)
        log.sensor("model, with\nline break")
        log.pulse(t0 + 5_000_000, 72f, 3)
        check(log.lastPulse == 72)
        log.pulse(t0 + 6_000_000, 85f, 0)
        check(log.lastPulse == null)
        log.pulse(t0 + 7_000_000, 0f, -1)
        check(log.validPulseCount == 1L)
        log.checkpoint(t0 + 59_999_999_999) { error("early battery poll") }
        log.checkpoint(t0 + 60_000_000_000) { 87 }
        log.checkpoint(t0 + 60_000_000_001) { error("duplicate poll") }
        log.finish(t0 + 70_000_000_000, 86, "manual")
    }
    val rows = text.toString().trim().lines().map { it.split(',') }
    check(rows.size == 8 && rows.all { it.size == 10 })
    check(rows[3][2] == "1800000000005" && rows[3][6] == "72.0")
    check(rows[6][8] == "87" && rows.last()[9] == "manual")

    // Accelerometer batches arrive after pulse events. Simulate a 90 s motion outage.
    File(args.single()).bufferedWriter().use { writer ->
        SessionLog(writer, t0, unix, 95).use { log ->
            for (s in 0 until 9 * 3600 step 30) {
                val base = t0 + s * 1_000_000_000L
                val moving = s < 600 || s in 10800 until 11040
                log.pulse(base + 29_000_000_000L, if (moving) 82f else 60f, 3)
                if (s !in 3600 until 3690) repeat(150) { n ->
                    val x = if (moving && n % 2 == 0) 1.2f else 0.2f
                    log.motion(base + n * 200_000_000L, x, 0.4f, 9.8f, 3)
                }
                // Two independent observations, including a quiet-awake false positive.
                if (s == 1800 || s == 10860) log.markAwake(base + 20_000_000_000L)
                val now = base + 30_000_000_000L
                log.checkpoint(now) { 95 - (s + 30) / 1800 }
                val live = log.live(now)
                if (s == 1200) check("Likely asleep" in live)
                if (s == 10920) check("Awake" in live)
            }
            check(log.motionCount == 161550L && log.validPulseCount == 1080L)
            val result = log.finish(t0 + 32_400_000_000_000L, 77, "manual")
            check("90.2 s" in result && "95% → 77%" in result)
            check("8h 44m 30s" in result && "Wake events  1" in result)
            check("Unknown  1m 30s" in result)
        }
    }
    println("Session checks passed")
}
