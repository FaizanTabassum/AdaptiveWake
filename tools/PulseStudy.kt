import dev.adaptivewake.*
import java.io.File
import java.io.StringWriter
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Run exactly the watch's streaming features on the two required PhysioNet channels. */
fun main(args: Array<String>) {
    if (args[0] == "verify") {
        val model = File(args[1]).reader().use { PulseModel(it) }
        System.`in`.bufferedReader().forEachLine { line ->
            val x = if (line == "-") null else line.split(' ').map(String::toDouble).toDoubleArray()
            println(model.scores(x)?.joinToString(" ") ?: "-")
        }
        return
    }
    ZipFile(args[0]).use { zip ->
        val sums = zip.entries().asSequence().single { it.name.endsWith("/SHA256SUMS.txt") }
        val prefix = sums.name.removeSuffix("SHA256SUMS.txt")
        val checksums = zip.getInputStream(sums).bufferedReader().readLines()
            .associate { it.substringAfter(' ').trim() to it.substringBefore(' ') }
        fun lines(path: String): List<String> {
            val bytes = zip.getInputStream(zip.getEntry(prefix + path)).use { it.readBytes() }
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes)
            check(java.util.HexFormat.of().formatHex(sha) == checksums[path]) { "Checksum failed for $path" }
            return bytes.decodeToString().trim().lines()
        }
        val ids = checksums.keys.filter { it.endsWith("_labeled_sleep.txt") }
            .map { it.substringAfter('/').substringBefore('_') }.sorted()
        check(ids.size == 31)
        ids.forEachIndexed { subject, id ->
            val labels = lines("labels/${id}_labeled_sleep.txt").mapIndexed { i, line ->
                check(line.substringBefore(' ').toInt() == i * 30)
                when (line.substringAfter(' ').trim().toInt()) {
                    0 -> 0
                    1, 2 -> 1
                    3 -> 2
                    5 -> 3
                    -1, 4 -> -1
                    else -> error("Unexpected PSG code")
                }
            }
            val stop = labels.size * WINDOW_MS
            val input = lines("heart_rate/${id}_heartrate.txt").mapNotNull { line ->
                val t = line.substringBefore(',').toDouble()
                if (t < 0 || t * 1000 >= stop) null
                else (t * 1000).toLong() to line.substringAfter(',').toFloat()
            }
            if (args.size > 1) {
                val model = File(args[1], "${args[subject + 2]}.txt")
                replayNight(input, model, labels, false)
                replayNight(input, model, labels, true)
                return@forEachIndexed
            }
            // Both views always belong to the same fold. No imputation of missing BPM.
            for (sparse in listOf(false, true)) {
                val stream = PulseWindows { end, features ->
                    val i = (end / WINDOW_MS).toInt() - 1
                    val output = features ?: DoubleArray(PULSE_FEATURES) { Double.NaN }
                    println("$subject ${if (sparse) 1 else 0} ${labels[i]} ${output.joinToString(" ")}")
                }
                var last = -1f
                for ((ms, bpm) in input) {
                    if (!sparse || bpm != last) stream.sample(ms, bpm.toDouble(), 3)
                    last = bpm
                }
                stream.advance(stop)
            }
        }
    }
}

/** Score the actual delivery instant. A delayed batch may arrive in a different stage. */
private fun replayNight(input: List<Pair<Long, Float>>, file: File, labels: List<Int>, stress: Boolean) {
    val stop = labels.size * WINDOW_MS
    val output = StringWriter()
    val model = file.reader().use { PulseModel(it) }
    SessionLog(output, 0, 0, null, model, StageWindow("test", stop, 30)).use { log ->
        var last = -1f
        for ((ms, bpm) in input) {
            if (stress && bpm == last) continue
            last = bpm
            val arrival = ms + if (stress) 30_000 else 0
            if (arrival < stop) log.pulse(ms * 1_000_000, bpm, 3, arrival * 1_000_000)
        }
        log.finish(stop * 1_000_000, null, "Replay")
    }
    val rows = output.toString().lineSequence()
    val pick = rows.filter { it.startsWith("candidate,") }.toList()
    check(pick.size <= 1)
    val at = pick.singleOrNull()?.split(',')?.get(1)?.toLong()
    val scored = rows.filter { it.startsWith("stage,") }.mapIndexed { i, line ->
        if (line.endsWith("UNKNOWN") || labels[i] < 0) -1
        else if (line.substringAfterLast(',').substringBefore(' ') == PulseStage.entries[labels[i]].name) 1 else 0
    }.toList()
    check(scored.size == labels.size)
    val reference = if (at == null) -2 else labels[(at / WINDOW_MS).toInt()]
    println("$reference ${scored.count { it >= 0 }} ${scored.count { it == 1 }}")
}
