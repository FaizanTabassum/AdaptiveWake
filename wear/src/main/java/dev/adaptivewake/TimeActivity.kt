package dev.adaptivewake

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import java.util.Locale

/** A compact 24-hour picker. The two wheels scroll independently on a round watch. */
class TimeActivity : Activity() {
    private lateinit var hours: NumberPicker
    private lateinit var minutes: NumberPicker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (n * density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val accent = Color.rgb(255, 181, 137)
        column.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.rgb(49, 33, 53), Color.rgb(7, 9, 20), Color.BLACK))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun wheel(limit: Int, name: String) = NumberPicker(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(dp(20).toFloat())
            setSelectionDividerHeight(dp(1))
            contentDescription = name
            minValue = 0
            maxValue = limit
            displayedValues = Array(limit + 1) { String.format(Locale.US, "%02d", it) }
            wrapSelectorWheel = true
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            value = savedInstanceState?.getInt(name) ?: intent.getIntExtra(name, 0)
            row.addView(this, LinearLayout.LayoutParams(dp(62), -1))
        }
        column.addView(TextView(this).apply {
            text = "LATEST  /  24H"
            setTextColor(accent)
            textSize = 11f
            letterSpacing = .1f
        })
        hours = wheel(23, "Hour")
        row.addView(TextView(this).apply { text = ":"; textSize = 24f })
        minutes = wheel(59, "Minute")
        column.addView(row, -2, dp((resources.configuration.screenHeightDp - 105).coerceIn(86, 130)))
        column.addView(Button(this).apply {
            text = "Done"
            isAllCaps = false
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(accent) }
            setOnClickListener {
                setResult(RESULT_OK, Intent().putExtra("Hour", hours.value).putExtra("Minute", minutes.value))
                finish()
            }
        }, dp(110), dp(48))
        setContentView(column)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("Hour", hours.value)
        outState.putInt("Minute", minutes.value)
        super.onSaveInstanceState(outState)
    }
}
