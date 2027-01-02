package dev.adaptivewake

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import dev.adaptivewake.TimeDraft.Field
import kotlin.math.roundToInt

/** One active field. Touch and bezel edits go through the same draft. */
class TimeActivity : Activity() {
    private val feedback = TickCadence()
    private val accent = Color.rgb(184, 196, 255)
    private val ink = Color.rgb(15, 18, 38)
    private val muted = Color.rgb(184, 188, 213)
    private val size by lazy { resources.displayMetrics.run { minOf(widthPixels, heightPixels) } }
    private fun px(fraction: Float) = (fraction * size).roundToInt()
    private lateinit var draft: TimeDraft
    private lateinit var root: FrameLayout
    private lateinit var hint: TextView
    private lateinit var action: Button
    private val tiles = mutableMapOf<Field, LinearLayout>()

    private fun place(view: View, x: Float, y: Float, width: Float, height: Float) {
        root.addView(view, FrameLayout.LayoutParams(px(width), px(height)).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            leftMargin = px(x - width / 2)
            topMargin = px(y - height / 2)
        })
    }

    private fun label(copy: String, scale: Float, color: Int) = TextView(this).apply {
        text = copy
        setTextColor(color)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
        includeFontPadding = false
        gravity = Gravity.CENTER
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(px(.046f), px(scale), 1, TypedValue.COMPLEX_UNIT_PX)
    }

    private fun pill(color: Int, radius: Float) = GradientDrawable().apply {
        cornerRadius = px(radius).toFloat()
        setColor(color)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val onlyWindow = intent.hasExtra("Window")
        val initial = if (onlyWindow) Field.WINDOW else Field.HOUR
        val state = savedInstanceState ?: intent.extras ?: Bundle()
        draft = TimeDraft(state.getInt("Hour", 7), state.getInt("Minute", 0),
            state.getInt("Window", 30), Field.valueOf(state.getString("Field") ?: initial.name))
        root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.rgb(31, 33, 58), Color.rgb(8, 9, 18), Color.BLACK))
        }
        val title = if (onlyWindow) "Wake window" else "Wake by · 24h"
        place(label(title, .068f, Color.WHITE), .5f, .15f, .58f, .095f)
        if (onlyWindow) {
            tile(Field.WINDOW, "MINUTES", .5f, .50f)
        } else {
            tile(Field.HOUR, "HOUR", .298f, .33f)
            place(label(":", .15f, muted), .5f, .436f, .07f, .19f)
            tile(Field.MINUTE, "MIN", .702f, .33f)
        }
        hint = label("Turn bezel or swipe", .060f, muted)
        place(hint, .5f, .639f, .77f, .089f)
        action = Button(this).apply {
            isAllCaps = false
            setPadding(0, 0, 0, 0)
            setTextColor(ink)
            typeface = Typeface.DEFAULT_BOLD
            setAutoSizeTextTypeUniformWithConfiguration(px(.055f), px(.078f), 1, TypedValue.COMPLEX_UNIT_PX)
            background = RippleDrawable(ColorStateList.valueOf(0x33000000), pill(accent, .14f), null)
            setOnClickListener {
                if (draft.next()) {
                    feedback.tick(this, accent = true)
                    render()
                } else {
                    performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    val data = if (onlyWindow) Intent().putExtra("Window", draft.window)
                        else Intent().putExtra("Hour", draft.hour).putExtra("Minute", draft.minute)
                    setResult(RESULT_OK, data)
                    finish()
                }
            }
        }
        place(action, .5f, .799f, .54f, .211f)
        render()
        setContentView(root)
    }

    private fun tile(field: Field, caption: String, x: Float, width: Float) {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            addView(label(caption, .052f, muted), -1, px(.073f))
            addView(label("", .192f, Color.WHITE), -1, px(.215f))
            setOnClickListener { choose(field) }
        }
        // A tap only selects. Dragging vertically steps values without fling or overshoot.
        var anchor = 0f
        var dragged = false
        val stride = px(.065f)
        tile.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    anchor = event.rawY
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val steps = ((anchor - event.rawY) / stride).toInt()
                    if (steps != 0) {
                        dragged = true
                        anchor -= steps * stride
                        draft.field = field
                        adjust(steps)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragged) view.performClick()
            }
            true
        }
        tile.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = NumberPicker::class.java.name
                info.isScrollable = true
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            }
            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val steps = when (action) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                draft.field = field
                adjust(steps)
                return true
            }
        }
        tiles[field] = tile
        place(tile, x, .402f, width, .368f)
    }

    private fun choose(field: Field) {
        if (field == draft.field) return
        draft.field = field
        feedback.tick(tiles.getValue(field), accent = true)
        render()
    }

    private fun render() {
        for ((field, tile) in tiles) {
            val selected = field == draft.field
            val caption = tile.getChildAt(0) as TextView
            val digits = tile.getChildAt(1) as TextView
            if (tile.background == null || tile.isSelected != selected) {
                tile.isSelected = selected
                tile.background = pill(if (selected) accent else Color.rgb(37, 39, 58), .094f)
                caption.setTextColor(if (selected) ink else muted)
                digits.setTextColor(if (selected) ink else Color.WHITE)
            }
            val value = when (field) {
                Field.HOUR -> draft.hour
                Field.MINUTE -> draft.minute
                Field.WINDOW -> draft.window
            }.toString().padStart(2, '0')
            if (digits.text.toString() != value) {
                digits.text = value
                tile.contentDescription = when (field) {
                    Field.HOUR -> "Hour, $value"
                    Field.MINUTE -> "Minute, $value"
                    Field.WINDOW -> "$value minutes"
                }
            }
        }
        if (draft.field == Field.WINDOW) {
            hint.text = wakeRange(intent.getLongExtra("Latest", 0L), draft.window)
        }
        action.text = if (draft.field == Field.HOUR) "Next" else "Done"
    }

    private fun adjust(steps: Int) {
        draft.turn(steps)
        render()
        val digits = tiles.getValue(draft.field).getChildAt(1)
        digits.translationY = if (steps > 0) px(.018f).toFloat() else -px(.018f).toFloat()
        digits.animate().translationY(0f).setDuration(85).start()
        val major = when (draft.field) {
            Field.HOUR -> draft.hour % 6 == 0
            Field.MINUTE -> draft.minute % 5 == 0
            Field.WINDOW -> true
        }
        feedback.tick(tiles.getValue(draft.field), major)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val steps = event.bezelSteps()
        if (steps == 0 || !::draft.isInitialized) return super.dispatchGenericMotionEvent(event)
        adjust(steps)
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("Hour", draft.hour)
        outState.putInt("Minute", draft.minute)
        outState.putInt("Window", draft.window)
        outState.putString("Field", draft.field.name)
        super.onSaveInstanceState(outState)
    }
}
