import dev.adaptivewake.*
import java.io.File

/** Replay the watch's own comma-free fields with exactly the same estimator as the APK. */
fun main(args: Array<String>) {
    val estimator = SleepEstimator()
    val marks = mutableListOf<Long>()
    var start: Long? = null
    var duration = 0L
    var complete = false
    var pulseLab = false
    val stages = mutableListOf<String>()
    var pick: Long? = null
    File(args.single()).forEachLine { line ->
        val fields = line.split(',', limit = 10)
        if (fields.size < 10) return@forEachLine
        val ms = fields[1].toLongOrNull() ?: return@forEachLine
        if (ms < 0) return@forEachLine
        duration = maxOf(duration, ms)
        when (fields[0]) {
            "start" -> start = fields[2].toLong()
            "sensor" -> if (fields[9].startsWith("Pulse lab")) pulseLab = true
            "stage" -> stages.add(fields[9].substringBefore(' '))
            "candidate" -> pick = ms
            "motion" -> estimator.motion(ms, fields[3].toFloat(), fields[4].toFloat(), fields[5].toFloat())
            "heart" -> estimator.pulse(ms, fields[6].toFloat(), fields[7].toInt())
            "awake" -> marks.add(ms)
            "stop" -> complete = true
        }
    }
    val origin = requireNotNull(start) { "Missing session start" }
    println("\nExperimental sleep estimate • ${java.time.ZoneId.systemDefault()}")
    if (!complete) println("Partial log. Results end at the last available sensor timestamp.")
    val states = if (pulseLab) {
        println("Pulse lab · recorded predictions")
        for ((stage, count) in stages.groupingBy { it }.eachCount())
            println("$stage  ${span(count * WINDOW_MS)}")
        pick?.let { println("Light sleep candidate  ${clockTime(origin + it)}") }
        stages
    } else {
        val result = estimator.estimate(duration)
        println(result.summary(origin))
        result.windows.map { it.label }
    }
    println("\nTimeline")
    var from = 0
    for (i in 1..states.size) {
        if (i == states.size || states[i] != states[from]) {
            val begin = clockTime(origin + from * WINDOW_MS)
            val end = clockTime(origin + i * WINDOW_MS)
            println("$begin – $end  ${states[from]}  ${span((i - from) * WINDOW_MS)}")
            from = i
        }
    }
    val unscored = duration - states.size * WINDOW_MS
    if (unscored > 0) println("Unscored tail  ${unscored / 1000}s")
    for (mark in marks) {
        val state = states.getOrNull((mark / WINDOW_MS).toInt())
        val flag = if (state == SleepState.ASLEEP.label || state in listOf("LIGHT", "DEEP", "REM")) " (mismatch)" else ""
        println("${clockTime(origin + mark)}  Marked awake • estimate: ${state ?: "Unscored"}$flag")
    }
}
