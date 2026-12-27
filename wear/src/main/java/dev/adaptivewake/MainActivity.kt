package dev.adaptivewake

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private val dawn = Color.rgb(255, 181, 137)
    private val lavender = Color.rgb(177, 189, 255)
    private val mint = Color.rgb(114, 236, 196)
    private val coral = Color.rgb(255, 159, 145)
    private val dim = Color.rgb(173, 178, 196)
    private val surface = Color.rgb(24, 25, 39)
    private val settings by lazy { getSharedPreferences("choices", MODE_PRIVATE) }
    private val zone get() = ZoneId.systemDefault()
    private var mode = WakeMode.DEADLINE
    private var windowMinutes = 30
    private var selected = LocalTime.of(7, 0)
    private var pending: WakePlan? = null
    private var requesting = false
    private var notice = ""
    private var scheduled = true
    private var displayed: WakePlan? = null
    private var displayedRing = false
    private var preview = 0L
    private var busyUntil = 0L
    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
    private lateinit var face: FrameLayout
    private var lastScene = 0
    private lateinit var title: TextView
    private lateinit var headline: TextView
    private lateinit var subtitle: TextView
    private lateinit var action: Button
    private lateinit var edit: Button
    private lateinit var changeMode: Button
    private lateinit var changeWindow: Button
    private lateinit var explanation: TextView
    private lateinit var test: Button
    private lateinit var mark: Button
    private lateinit var export: Button
    private lateinit var details: TextView
    private lateinit var info: TextView
    private fun dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()

    private fun label(size: Float, color: Int, margin: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        gravity = Gravity.CENTER
        column.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(margin) })
    }

    private fun Button.tint(fill: Int) {
        if (tag == fill) return
        tag = fill
        setTextColor(if (fill == surface) Color.WHITE else Color.BLACK)
        val shape = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(fill) }
        background = RippleDrawable(ColorStateList.valueOf(0x44ffffff), shape, null)
    }

    private fun button(caption: String, click: () -> Unit) = Button(this).apply {
        isAllCaps = false
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(8), 0, dp(8), 0)
        setAutoSizeTextTypeUniformWithConfiguration(11, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        maxLines = 1
        text = caption
        tint(surface)
        setOnClickListener { click() }
        column.addView(this, LinearLayout.LayoutParams(-1, dp(48)).apply {
            setMargins(dp(18), dp(4), dp(18), dp(4))
        })
    }

    // The same square artwork is cropped by the watch's round display and the web demo.
    // Place real controls over the art to retain TalkBack, touch feedback and autosizing.
    private fun buildFace() {
        val size = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        fun px(fraction: Float) = (size * fraction).roundToInt()
        face = FrameLayout(this).apply {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, size, size)
            }
        }
        column.addView(face, size, size)
        fun place(view: View, width: Float, height: Float, center: Float) {
            val h = maxOf(px(height), dp(44))
            face.addView(view, FrameLayout.LayoutParams(px(width), h, Gravity.CENTER_HORIZONTAL).apply {
                topMargin = px(center) - h / 2
            })
        }
        fun line(scale: Float, color: Int) = TextView(this).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(color)
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(dp(8), px(scale).coerceAtLeast(dp(10)), 1,
                android.util.TypedValue.COMPLEX_UNIT_PX)
        }
        title = line(.058f, dawn).apply {
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = .14f
            isAllCaps = true
            setOnClickListener { switchMode() }
        }
        place(title, .66f, .20f, .297f)
        title.setPadding(0, px(.068f), 0, 0)
        subtitle = line(.060f, dim)
        place(subtitle, .79f, .2f, .601f)
        headline = line(.216f, Color.WHITE).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            letterSpacing = -.055f
            fontFeatureSettings = "tnum"
            setOnClickListener { pickTime() }
        }
        place(headline, .81f, .203f, .46f)
        action = Button(this).apply {
            isAllCaps = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(6), 0, dp(6), 0)
            setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            maxLines = 1
            setOnClickListener { primaryAction() }
        }
        place(action, .555f, .208f, .772f)
    }

    private fun nextMode() = when (mode) {
        WakeMode.DEADLINE -> WakeMode.RECOVERY
        WakeMode.RECOVERY -> WakeMode.PULSE
        WakeMode.PULSE -> if (resources.getBoolean(R.bool.stage_alarm)) WakeMode.LIGHT else WakeMode.DEADLINE
        WakeMode.LIGHT -> WakeMode.DEADLINE
    }

    private fun switchMode() {
        if (displayed != null || requesting || RecorderService.status.phase != Phase.IDLE) return
        mode = nextMode()
        settings.edit().putString("mode", mode.name).apply()
        loadTime()
        notice = ""
        render()
        scroll.scrollTo(0, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (RingService.ringing != null) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val initialMode = if (resources.getBoolean(R.bool.stage_alarm)) WakeMode.LIGHT else WakeMode.DEADLINE
        mode = WakeMode.valueOf(settings.getString("mode", initialMode.name)!!)
        windowMinutes = settings.getInt("window", 30)
        loadTime()
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusableInTouchMode = true
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(56))
        }
        scroll.addView(column)
        buildFace()
        explanation = label(14f, mint, 12).apply { setPadding(dp(21), 0, dp(21), dp(10)) }
        edit = button("Edit latest time") { pickTime() }
        changeMode = button("") { switchMode() }
        changeWindow = button("") {
            windowMinutes = windowMinutes % 60 + 15
            settings.edit().putInt("window", windowMinutes).apply()
            render()
        }
        test = button("Test without alarm") { requestStart(null) }
        mark = button("I’m awake") {
            if (RecorderService.status.phase == Phase.RECORDING)
                startService(Intent(this, RecorderService::class.java).setAction(RecorderService.MARK))
        }
        label(15f, lavender, 18).text = "Session details"
        details = label(14f, Color.WHITE, 8).apply { setLineSpacing(dp(3).toFloat(), 1f) }
        details.background = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.rgb(15, 17, 28))
        }
        details.setPadding(dp(9), dp(14), dp(9), dp(14))
        (details.layoutParams as LinearLayout.LayoutParams).setMargins(dp(14), dp(8), dp(14), 0)
        export = button("Export last night") { confirmExport() }
        info = label(12f, dim, 14).apply { setPadding(dp(22), 0, dp(22), 0) }
        setContentView(scroll)
        scroll.requestFocus()
    }

    private fun confirmExport() {
        val file = RecorderService.summarySource(this) ?: return
        android.app.AlertDialog.Builder(this)
            .setTitle("Save summary?")
            .setMessage("Copies times, stages, awake taps, RMSSD and battery to shared Downloads on this watch. Delete the CSV after transfer.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                export.isEnabled = false
                Thread {
                    val saved = runCatching { applicationContext.exportPulse(file) }.isSuccess
                    runOnUiThread {
                        export.isEnabled = true
                        val message = if (saved) "Saved in Download/AdaptiveWake" else "Export failed. Check storage."
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
                }.start()
            }.show()
    }

    private fun loadTime() {
        val default = if (mode == WakeMode.RECOVERY) LocalTime.now().plusHours(10) else LocalTime.of(7, 0)
        selected = LocalTime.ofSecondOfDay(settings.getInt(mode.name, default.toSecondOfDay()).toLong())
            .withSecond(0)
    }

    private fun pickTime() {
        if (Alarms.current(this) != null || RecorderService.status.phase != Phase.IDLE) return
        startActivityForResult(Intent(this, TimeActivity::class.java)
            .putExtra("Hour", selected.hour).putExtra("Minute", selected.minute), 2)
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == 2 && result == RESULT_OK && data != null) {
            selected = LocalTime.of(data.getIntExtra("Hour", 7), data.getIntExtra("Minute", 0))
            settings.edit().putInt(mode.name, selected.toSecondOfDay()).apply()
            notice = ""
            scroll.scrollTo(0, 0)
        }
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val factor = ViewConfiguration.get(this).scaledVerticalScrollFactor
            scroll.smoothScrollBy(0, (-event.getAxisValue(MotionEvent.AXIS_SCROLL) * factor).roundToInt())
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun primaryAction() {
        val plan = displayed
        if (plan != null) {
            // A tap intended for Cancel just before the alarm fires must not dismiss the ring.
            if (displayedRing == (RingService.ringing != null)) Alarms.clear(this, plan.id)
        } else if (RecorderService.status.phase == Phase.RECORDING) {
            RecorderService.end("Stopped")
        } else if (RecorderService.status.phase == Phase.IDLE && Alarms.current(this) == null) {
            if (!Alarms.allowed(this)) {
                notice = "Allow exact alarms"
                runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName"))) }
                return
            }
            requestStart(WakePlan(UUID.randomUUID().toString(), mode, preview, windowMinutes))
        }
        render()
    }

    private fun requestStart(plan: WakePlan?) {
        if (requesting || RecorderService.status.phase != Phase.IDLE || Alarms.current(this) != null) return
        notice = ""
        pending = plan
        requesting = true
        val needed = mutableListOf<String>()
        if (plan?.mode != WakeMode.LIGHT) needed.add(pulsePermission)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        needed.removeAll { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) startSession() else requestPermissions(needed.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 1 || !requesting) return
        if (results.isEmpty()) requesting = false else startSession()
    }

    private fun startSession() {
        val plan = pending
        pending = null
        requesting = false
        if (plan != null) {
            if (!RingService.prepare(getSystemService(NotificationManager::class.java))) {
                notice = "Enable alarm notifications"
                runCatching { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
                return
            }
            scheduled = Alarms.arm(this, plan)
            if (!scheduled) {
                notice = "Not set · Check time and access"
                return
            }
            if (plan.mode == WakeMode.LIGHT) {
                scroll.scrollTo(0, 0)
                render()
                return
            }
        }
        busyUntil = SystemClock.elapsedRealtime() + 1500
        try {
            startForegroundService(Intent(this, RecorderService::class.java)
                .putExtra(RecorderService.PLAN_ID, plan?.id)
                .putExtra(RecorderService.PULSE_TEST, plan == null && mode == WakeMode.PULSE))
        } catch (_: RuntimeException) {
            notice = "Tracking unavailable"
        }
        scroll.scrollTo(0, 0)
        render()
    }

    private val refresh = object : Runnable {
        override fun run() {
            render()
            scroll.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        scheduled = Alarms.restore(this)
        if (notice == "Allow exact alarms" && Alarms.allowed(this)) notice = ""
        if (notice == "Enable alarm notifications" &&
            RingService.prepare(getSystemService(NotificationManager::class.java))) notice = ""
        refresh.run()
    }

    override fun onPause() {
        scroll.removeCallbacks(refresh)
        super.onPause()
    }

    private fun render() {
        val state = RecorderService.status
        val plan = Alarms.current(this)
        val ringing = RingService.ringing != null
        if (ringing != displayedRing || plan?.id != displayed?.id) {
            scroll.scrollTo(0, 0)
            setShowWhenLocked(ringing)
            setTurnScreenOn(ringing)
        }
        displayed = plan
        displayedRing = ringing
        val idle = state.phase == Phase.IDLE
        val live = state.phase == Phase.RECORDING
        val setup = idle && plan == null && !ringing
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val selectedMode = plan?.mode ?: mode
        val length = plan?.windowMinutes ?: windowMinutes
        preview = plan?.latestMs ?: WakePlan.next(selected, now)
        val target = Instant.ofEpochMilli(preview).atZone(zone)
        val day = if (target.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
            "Today" else "Tomorrow"
        val latest = target.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
        val lab = selectedMode == WakeMode.PULSE
        val stages = selectedMode == WakeMode.LIGHT && (setup || plan != null)
        val connected = stages && plan != null && Alarms.phoneSeenAt > 0 &&
            elapsed - Alarms.phoneSeenAt in 0L..90_000L
        val range = when (selectedMode) {
            WakeMode.PULSE -> "Fixed only"
            WakeMode.RECOVERY -> "8–9h of sleep"
            else -> "$length min"
        }
        val ready = !requesting && elapsed >= busyUntil
        val night = !ringing && (lab || selectedMode == WakeMode.RECOVERY)
        val accent = if (night) lavender else dawn
        val scene = if (night) R.drawable.night else R.drawable.dawn
        if (scene != lastScene) {
            face.setBackgroundResource(scene)
            lastScene = scene
        }
        title.isClickable = setup
        title.setTextColor(if (plan != null && scheduled && !ringing) mint else accent)
        title.contentDescription = if (setup) "${mode.label}, tap to change mode" else null
        explanation.setTextColor(accent)
        headline.isClickable = setup
        headline.contentDescription = if (setup) "Edit latest time, $latest" else null
        edit.visibility = if (setup) View.VISIBLE else View.GONE
        changeMode.visibility = edit.visibility
        export.visibility = if (setup && lab && RecorderService.summarySource(this) != null)
            View.VISIBLE else View.GONE
        test.visibility = if (stages) View.GONE else edit.visibility
        test.isEnabled = ready
        changeWindow.visibility = if (setup && mode != WakeMode.RECOVERY) View.VISIBLE else View.GONE
        changeMode.text = "Use ${nextMode().label}"
        changeWindow.text = if (lab) "Test window · $windowMinutes min" else "Window · $windowMinutes min"
        mark.visibility = if (live && !ringing) View.VISIBLE else View.GONE
        mark.text = if (state.marked == 0) "I’m awake" else "I’m awake · ${state.marked}"
        action.isEnabled = plan != null || (ready && (idle || live))
        action.tint(if (ringing) mint else if (setup) accent else coral)
        subtitle.setTextColor(if (ringing || live) mint else dim)
        title.text = selectedMode.label
        headline.text = latest
        explanation.text = when (selectedMode) {
            WakeMode.DEADLINE -> "Wake on movement in the last $length min.\nLatest $latest."
            WakeMode.RECOVERY -> "Wake after 8–9h of estimated sleep.\nLatest $latest always wins."
            WakeMode.PULSE -> "Fixed alarm at $latest.\nTests a silent wake time in the last $length min using pulse."
            WakeMode.LIGHT -> "Wake in estimated light sleep in the last $length min.\nFixed alarm at $latest."
        }
        if (stages && preview - now > SleepEstimator.LIMIT_MS)
            explanation.append("\nStart the phone within 12h of the alarm.")
        else if (preview - now > SleepEstimator.LIMIT_MS)
            explanation.append("\nTracking ends after 12h. The fixed alarm stays set.")
        else if (selectedMode == WakeMode.RECOVERY && preview - now < 9 * WakePlan.HOUR_MS)
            explanation.append("\nThere are fewer than 9h until the alarm.")
        when {
            ringing -> {
                title.text = "Time to wake"
                headline.text = clockTime(now).take(5)
                subtitle.text = RingService.reason?.label
                action.text = "Dismiss"
                explanation.text = "Dismiss cancels this alarm and its backup."
            }
            plan != null -> {
                title.text = if (scheduled) "${plan.mode.label} · Set" else "Alarm unavailable"
                subtitle.text = when {
                    !scheduled -> "Cancel and set again"
                    stages && Alarms.stageUsed(this) -> "Fixed alarm only"
                    connected -> "Phone linked · $range"
                    stages -> "Start on phone"
                    idle && ready -> "Fixed alarm only"
                    else -> "$day · $range"
                }
                action.text = "Cancel alarm"
            }
            setup -> {
                subtitle.text = notice.ifEmpty {
                    if (mode == WakeMode.RECOVERY && preview - now < 8 * WakePlan.HOUR_MS)
                        "$day · Under 8h left" else "$day · $range"
                }
                action.text = "Set alarm"
            }
            else -> {
                title.text = "Sleep test"
                val t = ((SystemClock.elapsedRealtimeNanos() - state.startNs) / 1_000_000_000L)
                headline.text = if (state.startNs == 0L) "Starting" else
                    String.format(Locale.US, "%02d:%02d:%02d", t / 3600, t / 60 % 60, t % 60)
                subtitle.text = "No alarm"
                action.text = if (live) "Stop & save" else "Please wait"
                explanation.text = if (lab) "Pulse lab · recording only" else "Recording only"
            }
        }
        details.text = if (stages) {
            when {
                plan != null && Alarms.stageUsed(this) -> "Early alarm finished\nFixed alarm still set"
                connected -> "Phone analysis active\nNo wrist tracking"
                else -> "Set this alarm, then start analysis on your phone. Without the phone only the fixed alarm rings."
            }
        } else if (live) {
            val pulse = when {
                !state.heartEnabled -> "Motion only"
                state.pulse == null || SystemClock.elapsedRealtimeNanos() - state.pulseNs > 90_000_000_000L ->
                    "No recent pulse"
                else -> "${state.pulse} bpm"
            }
            if (lab) {
                val fresh = state.pulse != null && SystemClock.elapsedRealtimeNanos() - state.pulseNs in 0..45_000_000_000L
                val reading = if (fresh) "${state.estimate}\n$pulse" else "Waiting for pulse"
                "$reading\n${state.beatStatus}"
            } else "${state.estimate}\n$pulse\nMotion  ${state.motion}\nValid pulse  ${state.heart}"
        } else state.message.ifEmpty { RecorderService.lastResult(this) }.ifEmpty { "No recordings yet" }
        info.text = (if (stages) "Experimental sleep stages. Requires an authorized phone setup."
            else if (lab) "Stages use heart rate. Beat timing is logged separately when available. No early ring.\nModel data · Walch, PhysioNet (2019) · ODC-By 1.0 · doi.org/10.13026/hmhs-py35"
            else "Experimental motion estimates. Stillness can look like sleep.") +
            "\n\nUse a separate backup alarm while testing."
    }
}
