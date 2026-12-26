import dev.adaptivewake.*

fun main() {
    val open = 1_800_000_000_000L
    val step = 30_000L
    val window = StageWindow("night-a", open + 30 * 60_000, 30)
    val plan = WakePlan(window.id, WakeMode.LIGHT, window.latestMs, window.minutes)
    val detector = LightDetector(window)
    fun sample(at: Long, light: Boolean = true, confidence: Double = 0.9) =
        detector.predict(at, light, confidence, at + 1_000)
    check(StageWindow.decode(window.encode(), open) == window)
    check(StageWindow.decode(window.encode(), window.latestMs) == null)
    check(StageWindow.decode(window.encode(), window.latestMs - 43_200_001) == null)
    check(StageWindow.decode("night-a:oops:30", open) == null)
    check(StageWindow.decode("night-a:${window.latestMs}:0", open) == null)
    check(!window.accepts("night-a:1:unknown", open))
    check(sample(open - step) == null)
    check(sample(open) == null) // Both predictions must finish within the window.
    check(sample(open + step, confidence = 0.64) == null)
    check(sample(open + 2 * step) == null)
    check(sample(open + 3 * step, light = false) == null)
    check(sample(open + 4 * step) == null)
    check(sample(open + 6 * step) == null) // Missing prediction.
    detector.reset()
    check(sample(open + 7 * step) == null)
    check(sample(open + 7 * step) == null) // Duplicate.
    check(sample(open + 8 * step) == null)
    check(sample(open + 9 * step, confidence = Double.NaN) == null)
    check(sample(open + 10 * step) == null)
    val end = open + 11 * step
    val request = checkNotNull(sample(end, confidence = 0.65))
    check(window.accepts(request, end + 1_000))
    check(!window.accepts(request, end - 1))
    check(!window.accepts(request, end + 45_001))
    check(!window.copy(id = "night-b").accepts(request, end))
    check(!window.allows(window.latestMs - step, window.latestMs, window.latestMs))
    check(!window.allows(window.latestMs - step - 1, window.latestMs - 1, window.latestMs))
    val movement = SleepEstimate(listOf(SleepState.ASLEEP, SleepState.AWAKE, SleepState.AWAKE), 1)
    check(plan.decide(end, movement, true) == null)
    check(plan.decide(plan.latestMs, null, false) == Trigger.FIXED)
    check(plan.accepts(plan.id, end, Trigger.LIGHT))
    check(!plan.accepts(plan.id, open - 1, Trigger.LIGHT))
    check(!plan.accepts(plan.id, plan.latestMs, Trigger.LIGHT))
    check(!plan.accepts(plan.id, end, Trigger.MOVEMENT))
    check(!plan.copy(mode = WakeMode.DEADLINE).accepts(plan.id, end, Trigger.LIGHT))
    check(plan.keepAfterTimeout(end))
    println("Simulated stage, message freshness and fixed alarm checks passed")
}
