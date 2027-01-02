package dev.adaptivewake

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.*
import android.os.*
import java.io.File
import java.io.IOException

val pulsePermission: String
    get() = if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE"
            else android.Manifest.permission.BODY_SENSORS

enum class Phase { IDLE, STARTING, RECORDING, STOPPING }

data class Status(
    val phase: Phase = Phase.IDLE,
    val startNs: Long = 0,
    val heart: Long = 0,
    val pulse: Int? = null,
    val pulseNs: Long = 0,
    val heartEnabled: Boolean = false,
    val beatStatus: String = "",
    val estimate: String = "",
    val marked: Int = 0,
    val message: String = ""
)

class RecorderService : Service(), SensorEventListener2 {
    companion object {
        private const val CHANNEL = "recordings"
        const val PLAN_ID = "plan_id"
        private var instance: RecorderService? = null
        fun awake(entry: Entry, now: Long): Boolean {
            val service = instance ?: return false
            if (service.plan?.id != entry.token || status.phase != Phase.RECORDING) return false
            return service.checking?.takeIf { it.since == entry.session.since }?.ready(now) == true
        }
        fun verify(entry: Entry) {
            val service = instance ?: return
            service.worker.post {
                if (service.plan?.id == entry.token) service.observe(entry)
            }
        }
        fun end(reason: String) {
            instance?.let { service -> service.worker.post { service.requestStop(reason) } }
        }
        const val STOP = "dev.adaptivewake.STOP"
        const val MARK = "dev.adaptivewake.MARK"
        private const val LIMIT_NS = SleepEstimator.LIMIT_MS * 1_000_000L
        @Volatile var status = Status()
            private set

        fun summarySource(context: Context): File? = context.getSharedPreferences("recorder", MODE_PRIVATE)
            .getString("pulseFile", null)?.let { File(context.filesDir, "sessions/$it") }

        fun lastResult(context: Context): String = context.getSharedPreferences("recorder", MODE_PRIVATE)
            .getString("last", "").orEmpty()
    }

    private val thread = HandlerThread("watch-sensors")
    private lateinit var worker: Handler
    private lateinit var sensors: SensorManager
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    private var plan: WakePlan? = null
    @Volatile private var checking: WakeCheck? = null
    private var accelerometer: Sensor? = null
    private var checkLock: PowerManager.WakeLock? = null
    private fun releaseCheck() {
        checkLock?.let { if (it.isHeld) runCatching { it.release() } }
        checkLock = null
        checking = null
    }
    private fun observe(entry: Entry) {
        accelerometer?.let { sensors.unregisterListener(this,it) }
        accelerometer = null
        releaseCheck()
        if (entry.session.step != Step.CHECKING || stopReason != null || log == null) return
        val remaining = entry.due - System.currentTimeMillis()
        if (remaining <= 0) return
        checkLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AdaptiveWake:check")
            .apply { acquire(minOf(CHECK_MS, remaining) + 2000) }
        checking = WakeCheck(entry.session.since)
        // Only register the accelerometer during a post-dismiss check. Never log raw movement.
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        if (runCatching { sensors.registerListener(this,sensor,100_000,1_000_000,worker) }.getOrDefault(false))
            accelerometer = sensor
    }
    private var earlyQueued = false
    private var sessionFile: String? = null

    // Only the worker thread accesses the active file, registrations and flush state.
    private var log: SessionLog? = null
    private var startNs = 0L
    private var lastUpdate = 0L
    private var stopReason: String? = null
    private val registered = mutableSetOf<Sensor>()
    private val pendingFlush = mutableSetOf<Sensor>()

    override fun onCreate() {
        super.onCreate()
        sensors = getSystemService(SensorManager::class.java)
        thread.start()
        worker = Handler(thread.looper)
        instance = this
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            if (started) worker.post { requestStop("Stopped") } else stopSelf(startId)
        } else if (intent?.action == MARK) {
            val now = SystemClock.elapsedRealtimeNanos()
            if (started) worker.post {
                if (status.phase != Phase.RECORDING) return@post
                try {
                    log?.markAwake(now)
                    status = status.copy(marked = status.marked + 1)
                } catch (_: IOException) {
                    finish("Storage error")
                }
            } else stopSelf(startId)
        } else if (!started) {
            try {
                val id = intent?.getStringExtra(PLAN_ID)
                plan = Alarms.current(this)?.takeIf { it.id == id }
                if (id != null && plan == null) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                startForeground(1, notification())
                started = true
                status = Status(Phase.STARTING)
                worker.post { begin() }
            } catch (_: RuntimeException) {
                status = Status(message = "Cannot start. Check permissions.")
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Sensor recordings", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, RecorderService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("AdaptiveWake")
            .setContentText(plan?.let { "${it.mode.label} · by ${clockTime(it.latestMs).take(5)}" }
                ?: "Sleep test · No alarm")
            .setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null, if (plan == null) "Stop test" else "Keep fixed alarm only", stop).build())
            .build()
    }

    private fun battery(): Int? = getSystemService(BatteryManager::class.java)
        .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 }

    private fun begin() {
        try {
            val allowed = checkSelfPermission(pulsePermission) == PackageManager.PERMISSION_GRANTED
            if (!allowed) {
                finish("Sleep tracking needs heart rate access")
                return
            }
            val model = assets.open("pulse-v1.txt").bufferedReader().use { PulseModel(it) }
            val window = plan?.takeIf { it.mode == WakeMode.PULSE }?.let { StageWindow(it.id, it.latestMs, it.windowMinutes) }
            val dir = File(filesDir, "sessions")
            dir.mkdirs()
            val epoch = System.currentTimeMillis()
            startNs = SystemClock.elapsedRealtimeNanos()
            val file = File.createTempFile("night-$epoch-", ".csv", dir)
            sessionFile = file.name
            val writer = file.bufferedWriter()
            try {
                log = SessionLog(writer, startNs, epoch, battery(), model, window).apply {
                    onStage = { end, prediction ->
                        checking?.prediction(end, prediction?.stage == PulseStage.AWAKE, prediction?.score ?: 0.0)
                    }
                }
            } catch (e: Exception) {
                writer.close()
                throw e
            }
            plan?.let { log?.sensor("Alarm ${it.mode.name} latest_ms=${it.latestMs} window_min=${it.windowMinutes}") }
            remember("Previous session interrupted")
            val pulse = listen(Sensor.TYPE_HEART_RATE, "Heart", 1_000_000)
            if (!pulse) {
                finish("Heart sensor unavailable")
                return
            }
            val peaks = try {
                listen(Sensor.TYPE_HEART_BEAT, "Beat", 0)
            } catch (_: RuntimeException) {
                log?.sensor("Beat registration failed")
                false
            }
            if (peaks) log?.enableBeats()
            status = Status(phase = Phase.RECORDING, startNs = startNs, heartEnabled = pulse,
                beatStatus = log?.beatStatus.orEmpty())
            main.post { Alarms.book(this).next?.let { verify(it) } }
            worker.postDelayed({ requestStop("12 hour limit") }, LIMIT_NS / 1_000_000)
        } catch (_: IOException) {
            finish("Storage error")
        } catch (_: RuntimeException) {
            finish("Sensor setup failed")
        }
    }

    private fun listen(type: Int, label: String, periodUs: Int): Boolean {
        // Prefer a wake-up FIFO, then try the default implementation.
        val options = listOfNotNull(sensors.getDefaultSensor(type, true), sensors.getDefaultSensor(type))
            .distinct().sortedByDescending { it.isWakeUpSensor && it.fifoMaxEventCount > 0 }
        for (sensor in options) {
            val ok = try {
                sensors.registerListener(this, sensor, periodUs, 15_000_000, worker)
            } catch (_: SecurityException) { false }
            if (ok) {
                registered.add(sensor)
                log?.sensor("$label ${sensor.name} wake=${sensor.isWakeUpSensor} fifo=${sensor.fifoMaxEventCount}")
                return true
            }
        }
        log?.sensor("$label unavailable")
        return false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val active = log ?: return
        val now = SystemClock.elapsedRealtimeNanos()
        try {
            val v = event.values
            if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                val at = System.currentTimeMillis() - (now - event.timestamp) / 1_000_000
                checking?.motion(at,v[0],v[1],v[2])
                return
            }
            when (event.sensor.type) {
                Sensor.TYPE_HEART_RATE -> {
                    active.pulse(event.timestamp, v[0], event.accuracy, now)
                    if (active.lastPulse == null) checking?.lostContact()
                }
                Sensor.TYPE_HEART_BEAT -> active.beat(event.timestamp, v[0], now)
            }
            active.checkpoint(now, ::battery)
            if (now - lastUpdate >= 500_000_000L || event.sensor.type == Sensor.TYPE_HEART_RATE) {
                status = status.copy(heart = active.validPulseCount,
                    pulse = active.lastPulse, pulseNs = active.pulseTimeNs, estimate = active.live(now),
                    beatStatus = active.beatStatus)
                val armed = plan
                val request = active.lightRequest
                if (armed != null && request != null && !earlyQueued && stopReason == null) {
                    earlyQueued = true
                    main.post {
                        val window = StageWindow(armed.id, armed.latestMs, armed.windowMinutes)
                        if (instance === this && status.phase == Phase.RECORDING &&
                            window.accepts(request, System.currentTimeMillis())) {
                            Alarms.lightSleep(this, armed)
                        }
                    }
                }
                lastUpdate = now
            }
            if (now - startNs >= LIMIT_NS) requestStop("12 hour limit")
        } catch (_: IOException) {
            finish("Storage error")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun requestStop(reason: String) {
        if (log == null || stopReason != null) return
        status = status.copy(phase = Phase.STOPPING)
        stopReason = reason
        pendingFlush.addAll(registered)
        val flushing = try { sensors.flush(this) } catch (_: RuntimeException) { false }
        if (!flushing) finish("$reason (no flush)")
        else worker.postDelayed({ if (log != null) finish("$reason (flush timeout)") }, 3000)
    }

    override fun onFlushCompleted(sensor: Sensor) {
        val reason = stopReason ?: return
        if (pendingFlush.remove(sensor) && pendingFlush.isEmpty()) finish(reason)
    }

    private fun remember(message: String, pulseFile: String? = null) {
        getSharedPreferences("recorder", MODE_PRIVATE).edit().putString("last", message)
            .putString("pulseFile", pulseFile).apply()
    }

    private fun finish(reason: String) {
        releaseCheck()
        sensors.unregisterListener(this)
        val active = log
        log = null
        var message = reason
        var summaryFile: String? = null
        if (active != null) {
            try {
                val now = SystemClock.elapsedRealtimeNanos()
                message = active.use { it.finish(now, battery(), reason) }
                if (now - startNs >= WINDOW_MS * 1_000_000L) summaryFile = sessionFile
            } catch (_: IOException) {
                message = "Storage error. Log incomplete."
            }
        }
        remember(message, summaryFile)
        main.post {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            status = Status(message = message)
        }
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        worker.post {
            if (log != null) finish("Interrupted")
            thread.quitSafely()
        }
        super.onDestroy()
    }
}
