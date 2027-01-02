package dev.adaptivewake

import java.io.Reader
import kotlin.math.*

const val PULSE_FEATURES = 37

/** One stream per session. Only a later sample or an explicit final flush closes a window. */
class PulseWindows(private val emit: (endMs: Long, features: DoubleArray?) -> Unit) {
    // One average per five seconds, irrespective of how frequently the sensor reports.
    private val bins = DoubleArray(360) { Double.NaN }
    private var bin = 0
    private var count = 0
    private var sum = 0.0
    private var previousMs = -1L
    private var latestValid = -1L
    private var first = 0

    fun sample(ms: Long, bpm: Double, accuracy: Int) {
        if (ms !in 0 until SleepEstimator.LIMIT_MS || ms <= previousMs) return
        advance(ms)
        previousMs = ms
        if (accuracy <= 0 || bpm !in 30.0..200.0) {
            first = bin + 1
            latestValid = -1
            return
        }
        if (latestValid >= 0 && ms - latestValid > 2 * WINDOW_MS) first = bin
        latestValid = ms
        sum += bpm
        count++
    }

    fun advance(ms: Long) {
        val stop = (ms.coerceIn(0, SleepEstimator.LIMIT_MS) / 5000).toInt()
        while (bin < stop) {
            bins[bin % bins.size] = if (count == 0) Double.NaN else sum / count
            count = 0
            sum = 0.0
            bin++
            if (bin % 6 == 0) {
                val end = bin * 5000L
                val valid = bin - first >= 24 && latestValid >= end - 15_000
                emit(end, if (valid) features() else null)
            }
        }
    }

    private fun features(): DoubleArray? {
        val minutes = bin / 12.0
        val values = mutableListOf(minutes, ln(1 + minutes))
        var recent = 0.0
        // Trailing 30 s, 2, 5, 15 and 30 min. BPM changes here are not beat-to-beat HRV.
        for (width in intArrayOf(6, 24, 60, 180, 360)) {
            val samples = (max(first, bin - width) until bin).map { bins[it % bins.size] }
                .filter { it.isFinite() }
            if (samples.size < 2 || (width == 24 && samples.size < 6)) return null
            values.add(samples.size.toDouble() / min(width, bin - first))
            val mean = samples.average()
            val sd = sqrt(samples.sumOf { (it - mean).pow(2) } / samples.size)
            val change = samples.zipWithNext { a, b -> abs(b - a) }.average()
            if (width == 6) recent = mean
            val sorted = samples.sorted()
            val low = sorted[samples.size / 10]
            val high = sorted[samples.size * 9 / 10]
            values.add(if (width == 6) mean else recent - mean)
            values.add(ln(1 + sd))
            values.add(ln(1 + change))
            values.add(ln(1 + high - low))
            values.add((recent - low) / (1 + high - low))
            values.add((samples.last() - samples.first()) / (1 + sd))
        }
        return values.toDoubleArray()
    }
}

enum class PulseStage(val label: String) { AWAKE("Awake"), LIGHT("Light"), DEEP("Deep"), REM("REM") }

data class PulsePrediction(val stage: PulseStage, val score: Double)

/** Small on-device classifier. Never reuse the smoothed scores across nights or missing windows. */
class PulseModel(reader: Reader) {
    private val rows = reader.readLines().map { line ->
        line.split(' ').map { it.toDouble().also { x -> require(x.isFinite()) } }.toDoubleArray()
    }
    private val hidden = rows.size - 6
    private var history: DoubleArray? = null

    init {
        require(hidden > 0 && rows[0].size == PULSE_FEATURES && rows[1].size == PULSE_FEATURES && rows[1].all { it > 0 })
        require(rows.drop(2).take(hidden).all { it.size == PULSE_FEATURES + 1 })
        require(rows.takeLast(4).all { it.size == hidden + 1 })
    }

    fun scores(features: DoubleArray?): DoubleArray? {
        if (features == null) {
            history = null
            return null
        }
        val input = DoubleArray(features.size) { i ->
            ((features[i] - rows[0][i]) / rows[1][i]).coerceIn(-4.0, 4.0)
        }
        fun layer(x: DoubleArray, weights: DoubleArray) =
            weights.last() + x.indices.sumOf { x[it] * weights[it] }
        val h = DoubleArray(hidden) { tanh(layer(input, rows[2 + it])) }
        val logits = DoubleArray(4) { layer(h, rows[2 + hidden + it]) }
        val maximum = logits.max()
        val exp = DoubleArray(4) { exp(logits[it] - maximum) }
        val total = exp.sum()
        val previous = history
        return DoubleArray(4) {
            val score = exp[it] / total
            if (previous == null) score else 0.55 * score + 0.45 * previous[it]
        }.also { history = it }
    }

    fun predict(features: DoubleArray?): PulsePrediction? {
        val scores = scores(features) ?: return null
        val i = scores.indices.maxBy { scores[it] }
        return PulsePrediction(PulseStage.entries[i], scores[i])
    }
}
