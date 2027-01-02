package dev.adaptivewake

import android.Manifest
import android.animation.ValueAnimator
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
class MainActivity : Activity() {
    private val dawn = Color.rgb(255, 181, 137)
    private val lavender = Color.rgb(177, 189, 255)
    private val mint = Color.rgb(114, 236, 196)
    private val coral = Color.rgb(255, 159, 145)
    private val dim = Color.rgb(173, 178, 196)
    private val surface = Color.rgb(24, 25, 39)
    private var draft: Rule? = null
    private var expected = ""
    private var repeatEditor = false
    private var requesting = false
    private var lastView = ""
    private var headline: TextView? = null
    private var details: TextView? = null
    private lateinit var export: Button
    private var scheduled = true
    private var startedFor = ""
    private val feedback = TickCadence()
    private var scrollMotion: ValueAnimator? = null
    private var scrollTarget = 0
    private lateinit var scroll: ScrollView
    private lateinit var column: LinearLayout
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

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val steps = event.bezelSteps()
        if (steps == 0 || !::scroll.isInitialized) return super.dispatchGenericMotionEvent(event)
        val bottom = (column.height - scroll.height).coerceAtLeast(0)
        // Accumulate against the target so fast turns never lose a notch mid-animation.
        val from = if (scrollMotion?.isRunning == true) scrollTarget else scroll.scrollY
        scrollTarget = (from + steps * dp(40)).coerceIn(0, bottom)
        if (scrollTarget == from) return true
        scrollMotion?.cancel()
        feedback.tick(scroll, accent = scrollTarget == 0 || scrollTarget == bottom)
        scrollMotion = ValueAnimator.ofInt(scroll.scrollY, scrollTarget).apply {
            duration = 110
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { scroll.scrollTo(0, it.animatedValue as Int) }
            start()
        }
        return true
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) scrollMotion?.cancel()
        return super.dispatchTouchEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            isFocusableInTouchMode = true
        }
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0,dp(14),0,dp(62))
        }
        scroll.addView(column)
        setContentView(scroll)
        scroll.requestFocus()
        savedInstanceState?.let {
            draft = it.getString("draft")?.let { json -> org.json.JSONObject(json).rule() }
            expected = it.getString("expected","")
            repeatEditor = it.getBoolean("repeat")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("draft",draft?.json()?.toString())
        outState.putString("expected",expected)
        outState.putBoolean("repeat",repeatEditor)
    }

    private fun hint(text: String,color: Int = dim) = label(13f,color,6).apply {
        setPadding(dp(22),0,dp(22),dp(6))
        this.text = text
    }
    private fun heading(text: String) = label(16f,lavender,3).apply {
        typeface = Typeface.DEFAULT_BOLD
        this.text = text
        setPadding(dp(26),0,dp(26),dp(3))
    }
    private fun clock(time: String) = label(39f,Color.WHITE,2).apply {
        text = time
        typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
        fontFeatureSettings = "tnum"
        letterSpacing = -.045f
        maxLines = 1
    }
    private fun toast(message: String) = Toast.makeText(this,message,Toast.LENGTH_SHORT).show()

    private fun setup(then: () -> Unit) {
        if (!Alarms.allowed(this)) {
            toast("Allow alarms, then try again")
            runCatching { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:$packageName"))) }
            return
        }
        if (requesting) return
        val needed = mutableListOf(pulsePermission)
        if (Build.VERSION.SDK_INT >= 33) needed += Manifest.permission.POST_NOTIFICATIONS
        needed.removeAll { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (needed.isEmpty()) then() else {
            afterPermission = then
            requesting = true
            requestPermissions(needed.toTypedArray(),1)
        }
    }
    private var afterPermission: (() -> Unit)? = null
    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code,permissions,results)
        requesting = false
        if (code == 1 && results.isNotEmpty()) afterPermission?.invoke()
        afterPermission = null
        Alarms.restore(this)
        Alarms.publish(this)
        draw()
    }

    private fun track(entry: Entry?) {
        if (RecorderService.status.phase != Phase.IDLE ||
            checkSelfPermission(pulsePermission) != PackageManager.PERMISSION_GRANTED) return
        if (entry != null && (entry.rule.mode != "PULSE" || entry != Alarms.book(this).next)) return
        runCatching { startForegroundService(Intent(this,RecorderService::class.java)
            .putExtra(RecorderService.PLAN_ID,entry?.token)) }.onFailure { toast("Tracking unavailable") }
    }
    private fun save(rule: Rule, token: String, delete: Boolean = false) {
        val applyChange = {
            val message = Alarms.edit(this,rule,delete,token)
            if (message.isEmpty()) {
                scroll.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                draft = null
                repeatEditor = false
                val next = Alarms.book(this).next
                if (next != null && next.rule.id == rule.id && next.at - System.currentTimeMillis() < 11 * WakePlan.HOUR_MS)
                    track(next)
                draw()
            } else toast(message)
        }
        if (delete || !rule.enabled) applyChange() else setup(applyChange)
    }

    private fun pickTime(r: Rule) {
        feedback.tick(scroll)
        startActivityForResult(Intent(this,TimeActivity::class.java)
            .putExtra("Hour",r.hour).putExtra("Minute",r.minute),2)
    }
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code,result,data)
        val d = draft ?: return
        if (result == RESULT_OK && data != null) {
            draft = if (code == 3) d.copy(window=data.getIntExtra("Window",d.window)) else
                d.copy(hour=data.getIntExtra("Hour",d.hour),minute=data.getIntExtra("Minute",d.minute))
        } else if (expected.isEmpty() && code == 2 && lastView == "adding") draft = null
        draw()
    }
    private fun edit(r: Rule, entry: Entry? = null) {
        draft = r
        expected = entry?.token.orEmpty()
        repeatEditor = false
        if (entry == null) {
            lastView = "adding"
            pickTime(r)
        } else draw()
    }
    private fun editor(r: Rule) {
        if (repeatEditor) {
            heading("Repeat")
            button("Done") { repeatEditor = false; draw() }.tint(mint)
            for (mask in listOf(127,31,96,0)) {
                val option = r.copy(days=mask)
                button(option.repeat) { draft = option; repeatEditor = false; draw() }
                    .tint(if (mask == r.days) lavender else surface)
            }
            heading("Custom days")
            weekdays.forEachIndexed { i,day ->
                val bit = 1 shl i
                val on = r.days and bit != 0
                button(if (on) "✓  $day" else day) {
                    feedback.tick(scroll)
                    draft = r.copy(days=r.days xor bit)
                    draw(false)
                }.tint(if (on) lavender else surface)
            }
            button("Done") { repeatEditor = false; draw() }.tint(mint)
            return
        }
        heading("Wake by")
        clock(r.time).apply {
            contentDescription = "Change time ${r.time}"
            setOnClickListener { pickTime(r) }
        }
        button(r.repeat + "  ›") { repeatEditor = true; draw() }
        button("Save alarm") { save(r.copy(enabled=true),expected) }.tint(lavender)
        button("Window · ${r.window} min") {
            startActivityForResult(Intent(this,TimeActivity::class.java).putExtra("Window",r.window)
                .putExtra("Latest",r.next(System.currentTimeMillis())),3)
        }
        button("Snooze · ${r.snooze} min") {
            draft = r.copy(snooze = r.snooze % 15 + 5)
            feedback.tick(scroll)
            draw(false)
        }
        if (resources.getBoolean(R.bool.stage_alarm)) button("Mode · ${r.mode}") {
            draft = r.copy(mode=if (r.mode == "PULSE") "LIGHT" else "PULSE")
            draw(false)
        }
        hint("Dismiss starts a 3 min check. If pulse and movement don’t confirm you’re up, the watch rings louder.")
        button("Save alarm") { save(r.copy(enabled=true),expected) }.tint(lavender)
        button("Cancel") { draft = null; draw() }
        if (expected.isNotEmpty()) button("Delete alarm") {
            android.app.AlertDialog.Builder(this).setTitle("Delete ${r.time}?").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete") { _,_ -> save(r,expected,true) }.show()
        }.tint(coral)
    }

    private fun card(e: Entry) {
        val r = e.rule
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13),dp(9),dp(6),dp(9))
            background = GradientDrawable().apply { setColor(surface); cornerRadius = dp(28).toFloat() }
            setOnClickListener { edit(r,e) }
            contentDescription = "Edit ${r.label} ${r.time} ${r.repeat}"
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(col,LinearLayout.LayoutParams(0,-2,1f))
        fun line(text: String,size: Float,color: Int) {
            col.addView(TextView(this).apply {
                this.text = text
                textSize = size
                includeFontPadding = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(color)
                fontFeatureSettings = "tnum"
                if (size > 20) {
                    letterSpacing = -.04f
                    setAutoSizeTextTypeUniformWithConfiguration(18,32,1,android.util.TypedValue.COMPLEX_UNIT_SP)
                }
            },-1,if (size > 20) dp(38) else -2)
        }
        if (r.label.isNotEmpty()) line(r.label,12f,lavender)
        line(r.time,32f,if (r.enabled) Color.WHITE else dim)
        line(r.repeat,12f,if (r.enabled) lavender else dim)
        row.addView(Switch(this).apply {
            isChecked = r.enabled
            contentDescription = "Alarm ${r.time}"
            setOnClickListener {
                isChecked = r.enabled
                save(r.copy(enabled = !r.enabled),e.token)
            }
        },dp(49),dp(50))
        column.addView(row,LinearLayout.LayoutParams(-1,-2).apply { setMargins(dp(12),dp(5),dp(12),dp(4)) })
    }

    private fun home(b: Book) {
        val e = b.next
        val state = RecorderService.status
        val testing = e == null && state.phase != Phase.IDLE
        heading(if (testing) "Sleep test" else "Alarms")
        if (!scheduled) hint("Alarm unavailable · check access",coral)
        if (!RingService.prepare(getSystemService(NotificationManager::class.java)) || !Alarms.allowed(this)) {
            button("Allow alarms") { setup {
                if (!RingService.prepare(getSystemService(NotificationManager::class.java)))
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
            } }.tint(coral)
        }
        if (e != null) {
            val day = Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("EEE · HH:mm",Locale.US))
            hint("Next  $day",mint)
        }
        if (testing) {
            hint("Recording only")
            button("Stop & save") { RecorderService.end("Stopped") }.tint(coral)
        } else {
            val ordered = b.alarms.sortedBy { if (it.rule.enabled) it.at else Long.MAX_VALUE }
            if (ordered.isEmpty()) {
                clock("07:00").setOnClickListener { edit(Rule()) }
                hint("Choose your wake time")
            }
            ordered.firstOrNull()?.let { card(it) }
            button("+  Add alarm") { edit(Rule()) }.tint(lavender)
            ordered.drop(1).forEach { card(it) }
        }
        if (e != null) {
            heading("Light sleep")
            hint(wakeRange(e.at,e.rule.window),mint)
            if (e.rule.mode == "LIGHT") hint("Start analysis on your phone.")
            else if (e.rule.mode == "PULSE") {
                if (state.phase == Phase.IDLE && e.at-System.currentTimeMillis() < 11 * WakePlan.HOUR_MS)
                    button("Track now") { setup { track(e) } }
                if (!Alarms.background(this)) {
                    hint("The fixed alarm repeats. Allow background heart rate for automatic sleep tracking, or start tracking before bed.")
                    button("Auto tracking") {
                        setup {
                            if (Build.VERSION.SDK_INT >= 33 && !Alarms.background(this))
                                requestPermissions(arrayOf(backgroundPulse),4)
                        }
                    }
                } else hint("Auto tracking on · fixed alarm stays set")
            }
        }
        b.mornings.firstOrNull()?.let { m ->
            heading("Last wake")
            hint("${displayTime(m.ended,ZoneId.of(m.zone))} · ${m.result}\n${m.session.rings} rings · ${m.session.snoozes} snoozes")
        }
        heading("Session details")
        details = hint("",Color.WHITE)
        if (state.phase == Phase.RECORDING) {
            button("Mark awake") { startService(Intent(this,RecorderService::class.java).setAction(RecorderService.MARK)) }
        } else if (e == null) button("Test without alarm") { setup { track(null) } }
        if (RecorderService.summarySource(this) != null)
            export = button("Export last night") { confirmExport() }
        hint("Heart rate estimates sleep. Movement is checked only after Dismiss. Keep a backup while testing.\n\nWalch, PhysioNet (2019)\nODC-By 1.0\n10.13026/hmhs-py35")
    }

    private fun morning(e: Entry) {
        val s = e.session
        val ringing = s.step == Step.RINGING
        val size = minOf(resources.displayMetrics.widthPixels,resources.displayMetrics.heightPixels)
        fun fit(view: View, fraction: Float, width: Float, maxSize: Int) {
            view.layoutParams = LinearLayout.LayoutParams((size * width).roundToInt(),(size * fraction).roundToInt())
                .apply { topMargin = (size * .016f).roundToInt() }
            (view as TextView).apply {
                maxLines = 1
                setPadding(0,0,0,0)
                setAutoSizeTextTypeUniformWithConfiguration(10,maxSize,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }
        fit(heading(when(s.step) {
            Step.SNOOZED -> "Snoozed"
            Step.CHECKING -> "Wake check"
            Step.RINGING -> if (s.rings == 1) "Wake up" else "Ring ${s.rings}"
            else -> "Next ring"
        }),.114f,.57f,17)
        headline = clock("").also { fit(it,.204f,.79f,40) }
        if (ringing) {
            fit(button("Dismiss") {
                if (Alarms.pause(this,e,Step.CHECKING)) draw()
            }.apply { tint(lavender) },.224f,.78f,17)
            fit(button("Snooze · ${e.rule.snooze} min") {
                if (Alarms.pause(this,e,Step.SNOOZED)) draw()
            },.205f,.64f,15)
            hint(e.rule.label.ifBlank { if (s.early) "Light sleep" else "Wake by ${e.rule.time}" },dawn)
            hint("Dismiss starts a wake check.")
        } else {
            hint(if (s.step == Step.CHECKING) "Checking pulse + motion" else "Until ${displayTime(e.due)}")
            // Keep the finish control below the previous Dismiss target to avoid a double tap.
            column.addView(Space(this),1,(size*.08f).roundToInt())
        }
        button("I’m awake") {
            if (Alarms.finish(this,e)) {
                scroll.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                draw()
            }
        }.tint(mint)
        hint("I’m awake ends this alarm for today. Without clear signs you’re up, it rings again at maximum sound and vibration.")
    }
    @Deprecated("Activity back handling")
    override fun onBackPressed() {
        if (repeatEditor) { repeatEditor = false; draw() }
        else if (draft != null) { draft = null; draw() }
        else super.onBackPressed()
    }
    private fun viewKey() = "${Alarms.book(this).revision}:${RecorderService.status.phase}:${Alarms.background(this)}"
    private fun draw(top: Boolean = true) {
        val b = Alarms.book(this)
        val e = b.next
        lastView = viewKey()
        scrollMotion?.cancel()
        if (top) scroll.scrollTo(0,0)
        column.removeAllViews()
        details = null
        headline = null
        val active = e?.active == true
        column.setPadding(0,if (active) (resources.displayMetrics.heightPixels*.083f).roundToInt()
            else dp(14),0,dp(62))
        setShowWhenLocked(active)
        setTurnScreenOn(e?.session?.step == Step.RINGING)
        if (e != null && active) {
            draft = null
            repeatEditor = false
            morning(e)
            if (startedFor != e.token && RecorderService.status.phase == Phase.IDLE &&
                hasPulse()) {
                startedFor = e.token
                track(e)
            }
        } else draft?.let { editor(it) } ?: home(b)
        updateText()
    }
    private fun hasPulse() = checkSelfPermission(pulsePermission) == PackageManager.PERMISSION_GRANTED
    private fun updateText() {
        val e = Alarms.book(this).next
        val now = System.currentTimeMillis()
        if (e != null && e.active) {
            val seconds = ((e.due-now+999)/1000).coerceAtLeast(0)
            headline?.text = if (e.session.step == Step.RINGING) displayTime(now)
                else String.format(Locale.US,"%d:%02d",seconds/60,seconds%60)
        }
        val state = RecorderService.status
        details?.text = if (state.phase == Phase.RECORDING) {
            if (state.pulse == null || SystemClock.elapsedRealtimeNanos()-state.pulseNs > 45_000_000_000L)
                "Waiting for pulse" else "${state.estimate}\n${state.pulse} bpm · ${state.beatStatus}"
        } else state.message.ifBlank { RecorderService.lastResult(this) }.ifBlank { "No recordings yet" }
    }
    private val refresh = object : Runnable {
        override fun run() {
            if (lastView != viewKey()) draw(Alarms.book(this@MainActivity).next?.active == true)
            else updateText()
            scroll.postDelayed(this,500)
        }
    }
    override fun onResume() {
        super.onResume()
        scheduled = Alarms.restore(this)
        Alarms.publish(this)
        draw(Alarms.book(this).next?.active == true)
        refresh.run()
    }
    override fun onPause() {
        scrollMotion?.cancel()
        scroll.removeCallbacks(refresh)
        super.onPause()
    }
}
