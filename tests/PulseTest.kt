import dev.adaptivewake.*
import java.io.File
import java.io.StringWriter
import kotlin.math.abs

fun main() {
    // A sample on the boundary belongs to the next epoch. No future input can revise a score.
    val emitted = mutableListOf<DoubleArray?>()
    val stream = PulseWindows { end, x ->
        check(end == (emitted.size + 1) * WINDOW_MS)
        emitted.add(x)
    }
    for (t in 0L until 120_000 step 5000) {
        stream.sample(t, 60.0, 3)
        stream.sample(t, 180.0, 3)
        stream.sample(t - 1, 150.0, 3)
    }
    check(emitted.size == 3 && emitted.all { it == null })
    stream.sample(120_000, 95.0, 3)
    val first = emitted.last()!!
    check(first[3] == 60.0 && first.size == PULSE_FEATURES && first.all { it.isFinite() })
    stream.sample(125_000, Double.NaN, 3)
    stream.sample(130_000, 60.0, 0)
    stream.sample(135_000, 250.0, 3)
    for (t in 140_000L..270_000 step 5000) stream.sample(t, 67.0, 3)
    check(emitted.slice(4..7).all { it == null })
    check(emitted.last()!![3] == 67.0)
    stream.sample(600_000, 70.0, 3)
    check(emitted.drop(9).all { it == null })
    val sparse = PulseWindows { _, x -> check(x == null) }
    for (t in 0L..600_000 step 30_000) sparse.sample(t, 70.0, 3)
    val changed = mutableListOf<DoubleArray?>()
    val onChange = PulseWindows { _, x -> changed.add(x) }
    for (t in 0L..120_000 step 15_000) onChange.sample(t, 60.0 + t / 15_000, 3)
    check(changed.last()!!.all { it.isFinite() })
    val real = File("wear/src/main/assets/pulse-v1.txt").reader().use { PulseModel(it) }
    val scores = real.scores(first)!!
    check(scores.size == 4 && scores.all { it in 0.0..1.0 } && abs(scores.sum() - 1) < 1e-9)
    real.scores(emitted[8])
    check(real.scores(null) == null && real.scores(first)!!.contentEquals(scores))

    val plan = WakePlan("pulse", WakeMode.PULSE, 600_000, 15)
    for (reason in Trigger.entries) {
        check(plan.accepts("pulse", 599_999, reason) == (reason == Trigger.LIGHT))
        check(plan.accepts("pulse", 600_000, reason) == (reason == Trigger.FIXED))
    }
    // Test the alarm boundary separately from model accuracy with a deterministic LIGHT network.
    fun simulate(lag: Long, withContact: Boolean, until: Int): List<String> {
        val weights = listOf(List(PULSE_FEATURES) { 0 }, List(PULSE_FEATURES) { 1 }, List(PULSE_FEATURES + 1) { 0 }) +
            List(4) { listOf(0, if (it == 1) 5 else 0) }
        val fixed = PulseModel(weights.joinToString("\n") { it.joinToString(" ") }.reader())
        val out = StringWriter()
        SessionLog(out, 0, 0, 90, fixed, StageWindow("pulse", 600_000, 15)).use { log ->
            log.motion(1, 1f, 2f, 3f, 3)
            for (s in 0..until step 5) {
                val ns = s * 1_000_000_000L
                log.pulse(ns, 70f, if (!withContact && s == 145) 0 else 3, ns + lag)
            }
            check(log.liveEstimate == null && log.motionCount == 0L)
            check("Light" !in log.live((until + 50) * 1_000_000_000L))
            val request = log.lightRequest
            if (lag == 0L && withContact && until == 300) {
                val window = StageWindow(plan.id, plan.latestMs, plan.windowMinutes)
                check(request != null && window.accepts(request, 150_000))
                check(!window.accepts(request, 196_000))
            } else check(request == null)
            val summary = log.finish((until + 5) * 1_000_000_000L + lag, 85, "Stopped")
            check("Motion" !in summary && "Sleep estimates" in summary)
        }
        if (lag == 0L && withContact && until == 300)
            File("build/offline/pulse-simulated.csv").writeText(out.toString())
        return out.toString().trim().lines().also { lines ->
            check(lines.all { it.split(',').size == 10 })
        }.filter { it.startsWith("candidate,") }
    }
    check(simulate(0, true, 300).single().startsWith("candidate,150000,"))
    check(simulate(0, false, 180).isEmpty())
    check(simulate(0, true, 145).isEmpty()) // A final flush alone cannot suggest an early wake.
    check(simulate(46_000_000_000L, true, 300).isEmpty())
    println("Pulse model, timestamp, contact, light sleep request and fixed alarm checks passed")
}
