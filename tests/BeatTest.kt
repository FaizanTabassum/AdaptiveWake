import dev.adaptivewake.*
import java.io.File
import java.io.StringWriter
import kotlin.math.abs

fun main() {
    // Alternating 990 and 1010 ms intervals give an exact 20 ms RMSSD.
    fun series(window: BeatWindows, count: Int = 29, noisy: Boolean = false) {
        var t = 0L
        window.peak(t, 1f)
        repeat(count) { i ->
            t += if (i % 2 == 0) 990_000_000L else 1_010_000_000L
            window.peak(t, if (noisy && i == 10) 0.2f else 1f)
            window.peak(t, 0f) // A duplicate or older event cannot change the sequence.
            window.peak(t - 100, 1f)
        }
    }
    val signal = BeatWindows()
    series(signal)
    check(signal.rmssd(0) == null) // BPM batch has not arrived.
    signal.pulse(10_000, true)
    check(signal.intervals == 29 && abs(signal.rmssd(0)!! - 20.0) < 1e-9)
    signal.pulse(21_000, false)
    check(signal.rmssd(0) == null)
    val weak = BeatWindows()
    weak.pulse(0, true)
    series(weak, noisy = true)
    check(weak.rmssd(0) == null)
    val short = BeatWindows()
    short.pulse(0, true)
    series(short, 14)
    check(short.rmssd(0) == null)
    for (jump in listOf(100L, 1500L, 3000L)) {
        val gap = BeatWindows()
        gap.pulse(0, true)
        repeat(25) { gap.peak(it * 1_000_000_000L, 1f) }
        gap.peak((24_000 + jump) * 1_000_000, 1f)
        check(gap.rmssd(0) == null)
        gap.pulse(30_000, true)
        for (s in 30..59) gap.peak(s * 1_000_000_000L, 1f)
        check(gap.rmssd(1) == 0.0) // No intervals cross the boundary.
    }
    val model = File("wear/src/main/assets/pulse-v1.txt").reader().use { PulseModel(it) }
    val raw = StringWriter()
    val origin = 1_000_000_000L
    SessionLog(raw, origin, 1_800_000_000_000L, 92, model).use { log ->
        check(log.beatStatus == "BPM only")
        log.enableBeats()
        log.sensor("Private watch serial")
        for (s in 0L until 150) {
            val ns = origin + s * 1_000_000_000
            log.beat(ns, 1f, ns + 30_000_000_000)
        }
        for (s in 0L until 150 step 5) {
            val ns = origin + s * 1_000_000_000
            log.pulse(ns, 65f, 3, ns + 30_000_000_000)
        }
        log.markAwake(origin + 130_000_000_000)
        val message = log.finish(origin + 150_000_000_000, 89, "Stopped")
        check("Median RMSSD  0 ms" in message && "5/5 windows" in message)
        check("Stages scored  40%" in message && "matched" in message)
    }
    val summary = StringWriter()
    writePulseSummary(raw.toString().lineSequence(), summary)
    val csv = summary.toString()
    check("heart," !in csv && "beat," !in csv && "Private" !in csv)
    check(csv.lines().count { it.startsWith("rmssd,") } == 5 && "awake," in csv)
    check(runCatching {
        writePulseSummary(csv.substringBefore("stop,").lineSequence(), StringWriter())
    }.isFailure)
    File("build/offline/summary-simulated.csv").writeText(csv)
    println("Beat timing, contact, cross-batch alignment and summary export checks passed")
}
