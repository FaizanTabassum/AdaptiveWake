package dev.adaptivewake.phone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*

/** A night always starts with an explicit tap while this activity is visible. */
class PhoneActivity : Activity() {
    private lateinit var key: EditText
    private lateinit var status: TextView
    private lateinit var action: Button
    private val permissions = buildList {
        add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val scale = resources.displayMetrics.density
        fun dp(size: Int) = (size * scale).toInt()
        val peach = Color.rgb(255, 181, 137)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(26), dp(72), dp(26), dp(56))
        }
        fun line(copy: String, size: Float, color: Int = Color.rgb(203, 202, 221)) = TextView(this).apply {
            text = copy
            textSize = size
            setTextColor(color)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, 0, 0, dp(20))
            container.addView(this)
        }
        line("ADAPTIVEWAKE    /    PREVIEW", 13f, peach)
        line("Light sleep", 39f, Color.WHITE)
        line("Set a Light sleep alarm on your watch first. Keep this phone near your bed and plugged in.", 18f)
        line("Start turns on the phone microphone for tonight. The Sleep Cycle SDK estimates sleep stages from sound. The watch gets a wake request if light sleep is likely in your window.", 16f)
        line("Requires a licensed key with live stages. Internet is used for authorization. The fixed alarm stays on the watch if analysis stops.", 15f)
        key = EditText(this).apply {
            hint = "Sleep Cycle SDK key"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            container.addView(this)
        }
        status = line("", 16f, Color.rgb(185, 196, 255))
        status.setPadding(0, dp(20), 0, dp(20))
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        action = Button(this).apply {
            isAllCaps = false
            textSize = 18f
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply { setColor(peach); cornerRadius = dp(30).toFloat() }
            setOnClickListener {
                if (StageService.running) {
                    stopService(Intent(this@PhoneActivity, StageService::class.java))
                } else startNight()
            }
            container.addView(this, -1, dp(58))
        }
        line("\nUse a separate alarm while testing. You can stop microphone analysis here or from the notification.", 14f)
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.rgb(9, 10, 20))
            addView(container)
        })
    }

    private fun startNight() {
        if (key.text.isBlank()) {
            key.error = "Enter your authorized SDK key"
            return
        }
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 1)
            return
        }
        try {
            startForegroundService(Intent(this, StageService::class.java).putExtra("key", key.text.toString().trim()))
            key.text.clear()
            action.isEnabled = false
        } catch (_: RuntimeException) {
            StageService.status = "Could not start. Check microphone access and try again."
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code != 1) return
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) startNight()
        else StageService.status = "Allow microphone and notification access in Settings to start."
    }

    private val refresh = object : Runnable {
        override fun run() {
            val active = StageService.running
            key.visibility = if (active) View.GONE else View.VISIBLE
            if (status.text != StageService.status) status.text = StageService.status
            action.text = if (active) "Stop analysis" else "Start microphone analysis"
            action.isEnabled = true
            action.postDelayed(this, 1_000)
        }
    }

    override fun onResume() { super.onResume(); refresh.run() }
    override fun onPause() { action.removeCallbacks(refresh); super.onPause() }
}
