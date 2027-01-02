package dev.adaptivewake

import android.app.*
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.os.*
import android.text.*
import android.view.*
import android.widget.*
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.*
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/** The watch owns the schedule. A disconnected edit never masquerades as a saved alarm. */
@Suppress("DEPRECATION")
class CompanionActivity : Activity(), DataClient.OnDataChangedListener {
    private val base = Color.rgb(7,8,12)
    private val panel = Color.rgb(26,27,34)
    private val soft = Color.rgb(44,46,58)
    private val blue = Color.rgb(175,193,255)
    private val mint = Color.rgb(125,232,193)
    private val muted = Color.rgb(178,181,197)
    private val peach = Color.rgb(255,177,148)
    private val white = Color.WHITE
    private val store by lazy { getSharedPreferences("watch",Context.MODE_PRIVATE) }
    private val api by lazy { Wearable.getDataClient(this) }
    private var node = ""
    private var name = ""
    private var connected = false
    private var busy = false
    private var ready = false
    private var automatic = false
    private var error = ""
    private var book = Book()
    private var history = false
    private var draft: Rule? = null
    private var expected = ""
    private var lastSync = 0L
    private lateinit var root: LinearLayout
    private lateinit var feed: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var bottom: LinearLayout
    private lateinit var status: TextView
    private var title: TextView? = null
    private var mainTime: TextView? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        node = store.getString("node","").orEmpty()
        name = store.getString("name","").orEmpty()
        lastSync = store.getLong("when",0)
        store.getString("snapshot",null)?.let { book = JSONObject(it).book() }
        history = state?.getBoolean("history") ?: false
        expected = state?.getString("token").orEmpty()
        draft = state?.getString("draft")?.let { JSONObject(it).rule() }
        root = column()
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setBackgroundColor(base)
        root.setOnApplyWindowInsetsListener { v, inset ->
            val edges = inset.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(edges.left,edges.top,edges.right,edges.bottom)
            inset
        }
        feed = column()
        feed.setPadding(dp(18),dp(12),dp(18),dp(36))
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(feed) }
        bottom = row().apply { setPadding(dp(18),dp(8),dp(18),dp(14)) }
        val width = minOf(resources.displayMetrics.widthPixels,dp(620))
        root.addView(scroll,LinearLayout.LayoutParams(width,0,1f))
        root.addView(bottom,width,-2)
        setContentView(root)
        render()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("history",history)
        out.putString("token",expected)
        out.putString("draft",draft?.json()?.toString())
    }
    override fun onResume() {
        super.onResume()
        api.addListener(this)
        if (!busy) sync()
        scroll.post(refresh)
    }
    override fun onPause() {
        api.removeListener(this)
        scroll.removeCallbacks(refresh)
        super.onPause()
    }
    private val refresh = object : Runnable {
        override fun run() {
            if (draft == null && !history) title?.text = countdown()
            scroll.postDelayed(this,15_000)
        }
    }
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            val item = event.dataItem
            if (item.uri.host != node || item.uri.path != STATE_PATH || event.type != DataEvent.TYPE_CHANGED) continue
            val bytes = item.data ?: continue
            val json = runCatching { JSONObject(bytes.decodeToString()) }.getOrNull() ?: continue
            if (json.optLong("revision") > book.revision) {
                accept(json)
                if (draft == null) render(false)
            }
        }
    }
    private fun accept(json: JSONObject) {
        book = json.book()
        ready = json.optBoolean("ready")
        automatic = json.optBoolean("auto")
        lastSync = System.currentTimeMillis()
        store.edit().putString("node",node).putString("name",name)
            .putString("snapshot",book.json().toString()).putLong("when",lastSync).apply()
    }
    private fun sync(change: Rule? = null, token: String = "", delete: Boolean = false) {
        if (busy) return
        busy = true
        error = ""
        status.text = if (change == null) "Checking watch…" else "Saving on watch…"
        val payload = change?.let { JSONObject().put("rule",it.json()).put("expected",token)
            .put("delete",delete).toString().encodeToByteArray() } ?: byteArrayOf()
        val known = node
        Thread {
            val result = runCatching {
                val nodes = Tasks.await(Wearable.getNodeClient(this).connectedNodes,6,TimeUnit.SECONDS)
                val target = nodes.find { it.id == known } ?: nodes.singleOrNull()
                if (target == null) throw IllegalStateException(if (nodes.isEmpty()) "offline" else "multiple")
                if (target.id != known && change != null && known.isNotBlank()) throw IllegalStateException("changed")
                val response = Tasks.await(Wearable.getMessageClient(this).sendRequest(target.id,SYNC_PATH,payload),
                    12,TimeUnit.SECONDS)
                target to JSONObject(response.decodeToString())
            }
            runOnUiThread {
                if (isDestroyed || isFinishing) return@runOnUiThread
                busy = false
                result.onSuccess { (watch,response) ->
                    node = watch.id
                    name = watch.displayName
                    connected = true
                    accept(response)
                    error = response.optString("error","")
                    if (change != null && error.isBlank()) {
                        draft = null
                        val message = if (delete) "Alarm deleted" else if (!change.enabled) "Alarm off" else
                            "${change.time} saved on watch"
                        Toast.makeText(this,message,Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    connected = false
                    error = when (it.message) {
                        "multiple" -> "Connect only your alarm watch, then retry."
                        "changed" -> "Watch changed. Refresh before saving."
                        else -> if (change == null) "Open AdaptiveWake on your paired watch and tap Refresh."
                            else "Save unconfirmed. Refresh before retrying."
                    }
                }
                if (draft == null) render(change != null) else showStatus()
                if (change != null && error.isNotBlank()) Toast.makeText(this,error,Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun dp(n: Int) = (n*resources.displayMetrics.density).roundToInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun shape(fill: Int,radius: Int = 26) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat()
    }
    private fun LinearLayout.add(v: View, top: Int = 0, weight: Float = 0f, height: Int = -2) {
        val horizontal = orientation == LinearLayout.HORIZONTAL
        val width = if (weight > 0f) 0 else if (horizontal) -2 else -1
        addView(v,LinearLayout.LayoutParams(width,if (height < 0) height else dp(height),weight).apply {
            topMargin = dp(top)
            if (horizontal && childCount > 0) marginStart = dp(6)
        })
    }
    private fun block(parent: LinearLayout = feed, top: Int = 12, fill: Int = panel) = column().apply {
        background = shape(fill)
        setPadding(dp(19),dp(18),dp(19),dp(18))
        parent.add(this,top)
    }
    private fun label(copy: String, size: Int = 15, color: Int = white, medium: Boolean = false) =
        TextView(this).apply {
            text = copy
            textSize = size.toFloat()
            setTextColor(color)
            typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif",Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            includeFontPadding = false
            if (size > 24) letterSpacing = -.035f
        }
    private fun LinearLayout.line(copy: String, size: Int = 15, color: Int = white, top: Int = 0,
                                  medium: Boolean = false) = label(copy,size,color,medium).also { add(it,top) }
    private fun pill(copy: String, fill: Int = soft, color: Int = white, click: () -> Unit) =
        Button(this).apply {
            text = copy
            isAllCaps = false
            textSize = 15f
            minWidth = 0
            minimumWidth = 0
            setTextColor(color)
            setPadding(dp(8),dp(7),dp(8),dp(7))
            typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
            background = RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape(fill),null)
            setOnClickListener { if (!busy || draft == null) click() }
        }

    private fun countdown(): String {
        val e = book.next ?: return "No alarms on"
        if (!connected) return "Saved on watch"
        if (e.active) return when(e.session.step) {
            Step.RINGING -> "Ringing now"
            Step.CHECKING -> "Checking you’re up"
            Step.SNOOZED -> "Snoozed"
            else -> "Wake check"
        }
        val n = ((e.at-System.currentTimeMillis()+59_999)/MINUTE).coerceAtLeast(0)
        return when {
            n >= 1440 -> "Wake by ${e.rule.time}"
            n >= 60 -> "Wake in ${n/60} h ${n%60} min"
            else -> "Wake in $n min"
        }
    }
    private fun showStatus() {
        status.text = when {
            busy -> "Checking watch…"
            error.isNotEmpty() -> error
            connected -> "●  $name"
            else -> "Watch offline"
        }
        status.setTextColor(if (connected && error.isBlank()) mint else peach)
    }
    private fun render(top: Boolean = true) {
        feed.removeAllViews()
        bottom.removeAllViews()
        title = null
        mainTime = null
        if (top) scroll.scrollTo(0,0)
        val bar = row()
        feed.add(bar)
        status = label("",13,mint,true)
        bar.add(status,weight=1f)
        bar.add(pill("Refresh",base,blue) { sync() })
        showStatus()
        if (draft != null) {
            editor(draft!!)
            return
        }
        if (!connected && lastSync > 0)
            feed.line("Last synced " + stamp(lastSync),13,muted,4)
        if (history) reports() else alarms()
        for (past in listOf(false,true)) {
            val selected = past == history
            bottom.add(pill(if (past) "Mornings" else "Alarms",if (selected) soft else base,
                if (selected) blue else muted) { history = past; render() },weight=1f,height=54)
        }
    }

    private fun alarms() {
        val e = book.next
        val hero = block(fill=Color.rgb(26,31,54))
        hero.line("NEXT ALARM",12,blue,0,true).letterSpacing = .12f
        title = hero.line(countdown(),29,white,10,true)
        hero.line(if (e == null) "Set an alarm to get started." else
            "${stamp(e.due)}  ·  ${e.rule.repeat}",15,muted,7)
        if (connected && (!ready || !automatic)) {
            hero.line(if (!ready) "Open the watch app and allow alarms and notifications."
                else "For sleep tracking, tap Auto tracking or Track now on the watch. The fixed alarm works independently.",14,peach,14)
        }
        val tools = row()
        feed.add(tools,24)
        tools.add(label("Alarms",23,white,true),weight=1f)
        tools.add(pill("＋  Add",blue,base) { openEditor(null) })
        if (book.alarms.isEmpty()) {
            val empty = block()
            empty.line("Your morning, on repeat",19,white,0,true)
            empty.line("Choose a wake time and days. Your watch can ring early in light sleep and checks again after Dismiss.",15,muted,10)
            empty.line("The watch must be connected to save changes.",14,blue,16)
        }
        book.alarms.sortedBy { if (it.rule.enabled) it.at else Long.MAX_VALUE }.forEach { item ->
            val r = item.rule
            val card = block()
            val line = row()
            card.add(line)
            val left = column()
            line.add(left,weight=1f)
            if (r.label.isNotBlank()) left.line(r.label,15,blue,0,true)
            left.line(r.time,44,if (r.enabled) white else muted,2,true)
            left.line(r.repeat,15,if (r.enabled) mint else muted,4)
            val toggle = Switch(this).apply {
                isChecked = r.enabled
                contentDescription = "Alarm ${r.time}"
                isEnabled = !item.active
                setOnClickListener {
                    isChecked = r.enabled
                    sync(r.copy(enabled = !r.enabled),item.token)
                }
            }
            line.add(toggle,height=52)
            card.line(if (item.active) "Finish on watch · Ring ${item.session.rings}" else
                "${r.window} min window    ·    Snooze ${r.snooze} min",14,muted,16)
            if (!item.active) card.setOnClickListener { openEditor(item) }
        }
    }

    private fun openEditor(entry: Entry?) {
        if (busy) return
        draft = entry?.rule ?: Rule()
        expected = entry?.token.orEmpty()
        render()
    }
    private fun editor(r: Rule) {
        feed.line(if (expected.isEmpty()) "New alarm" else "Edit alarm",25,white,10,true)
        val time = block(fill=Color.rgb(26,31,54))
        time.line("Wake by",15,blue).gravity = Gravity.CENTER
        mainTime = time.line(r.time,57,white,4,true).apply { gravity = Gravity.CENTER }
        time.line("Tap to change",13,muted,4).gravity = Gravity.CENTER
        time.setOnClickListener {
            val current = draft ?: return@setOnClickListener
            TimePickerDialog(this,{ _,h,m ->
                draft = draft?.copy(hour=h,minute=m)
                mainTime?.text = draft?.time
            },current.hour,current.minute,true).show()
        }
        val repeat = block()
        val selected = repeat.line(r.repeat,18,white,0,true)
        val days = row()
        repeat.add(days,14)
        fun setDays(mask: Int) {
            draft = draft?.copy(days=mask)
            selected.text = draft?.repeat
            days.removeAllViews()
            weekdays.forEachIndexed { i,day ->
                val on = mask and (1 shl i) != 0
                val item = pill(day.take(1),if (on) blue else soft,if (on) base else muted) {
                    setDays(mask xor (1 shl i))
                }
                item.setPadding(0,0,0,0)
                item.contentDescription = "$day, " + if (on) "on" else "off"
                item.isSelected = on
                days.add(item,weight=1f,height=46)
            }
        }
        setDays(r.days)
        val presets = row()
        repeat.add(presets,10)
        for (mask in listOf(0,31,127)) presets.add(pill(r.copy(days=mask).repeat,panel,blue) {
            setDays(mask)
        }.apply { textSize = 13f; setPadding(0,0,0,0) },weight=1f)
        val options = block()
        val name = EditText(this).apply {
            hint = "Alarm name"
            setText(r.label)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(32))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?,a: Int,b: Int,c: Int) {}
                override fun afterTextChanged(s: Editable?) { draft = draft?.copy(label=s.toString().filterNot { it.isISOControl() }) }
                override fun onTextChanged(s: CharSequence?,a: Int,b: Int,c: Int) {}
            })
        }
        options.add(name)
        fun choices(title: String, values: List<Int>, initial: Int, change: (Int) -> Unit) {
            options.line(title,15,white,18,true)
            val line = row()
            options.add(line,10)
            fun select(value: Int) {
                line.removeAllViews()
                for (n in values) {
                    val on = n == value
                    val choice = pill("$n",if (on) blue else soft,if (on) base else white) {
                        change(n); select(n)
                    }
                    choice.isSelected = on
                    choice.contentDescription = "$title $n"
                    line.add(choice,weight=1f)
                }
            }
            select(initial)
        }
        choices("Light sleep window · min",listOf(15,30,45,60),r.window) { draft = draft?.copy(window=it) }
        choices("Snooze · min",listOf(5,10,15),r.snooze) { draft = draft?.copy(snooze=it) }
        options.line("After Dismiss, the watch checks pulse and movement for 3 min. Retries use maximum alarm volume and vibration. Tap I’m awake on your watch to finish.",14,muted,20)
        if (expected.isNotBlank()) feed.add(pill("Delete alarm",base,peach) {
            AlertDialog.Builder(this).setTitle("Delete ${r.time}?").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete") { _,_ -> sync(r,expected,true) }.show()
        },14)
        bottom.add(pill("Cancel") { draft = null; render() },weight=1f,height=54)
        bottom.add(pill("Save & turn on",blue,base) {
            draft?.let { sync(it.copy(enabled=true),expected) }
        },weight=1.5f,height=54)
    }

    private fun stamp(ms: Long,zone: ZoneId = ZoneId.systemDefault()) =
        Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm"))
    private fun duration(ms: Long): String {
        val sec = ms.coerceAtLeast(0)/1000
        return if (sec < 60) "$sec sec" else "${sec/60}m ${sec%60}s"
    }
    private fun reports() {
        feed.line("Mornings",30,white,18,true)
        val latest = book.mornings.take(7)
        if (latest.isEmpty()) {
            val empty = block()
            empty.line("Your first report",20,white,0,true)
            empty.line("Finish an alarm on the watch. Next time you sync, you’ll see the first ring, how long you took and how often it rang.",16,muted,12)
            return
        }
        val summary = block(fill=Color.rgb(26,31,54))
        summary.line("AVERAGE TIME TO WAKE",12,blue,0,true).letterSpacing = .1f
        summary.line(duration(latest.map { it.latency }.average().toLong()),34,white,6,true)
        val bars = row().apply { gravity = Gravity.BOTTOM }
        summary.add(bars,18)
        val max = latest.maxOf { it.latency }.coerceAtLeast(1)
        for (m in latest.reversed()) {
            val bar = column()
            bars.add(bar,weight=1f)
            val h = (m.latency*64/max).toInt()+5
            bar.add(View(this).apply {
                background = shape(if (m.session.rings == 1) mint else peach,6)
                contentDescription = stamp(m.ended) + ", " + duration(m.latency)
            },height=h)
            bar.line(Instant.ofEpochMilli(m.ended).atZone(ZoneId.of(m.zone))
                .format(DateTimeFormatter.ofPattern("EEE")),11,muted,6).gravity = Gravity.CENTER
        }
        summary.line("${latest.count { it.session.rings == 1 }} of ${latest.size} finished after one ring",15,mint,18)
        summary.line("Last ${latest.size} alarms · Peach marks repeat rings",13,muted,5)
        feed.line("Time to wake runs from the first ring to your confirmation or the end of a successful wake check. Estimates can be wrong.",14,muted,16)
        book.mornings.forEach { m ->
            val s = m.session
            val zone = ZoneId.of(m.zone)
            val card = block()
            card.line((if (m.label.isBlank()) "" else m.label + " · ") + stamp(m.ended,zone).substringBefore(" ·"),14,muted)
            val head = row()
            card.add(head,6)
            head.add(label(displayTime(m.ended,zone),36,white,true),weight=1f)
            head.add(label(m.result,14,if (m.result == "Confirmed") mint else blue,true))
            card.line("${duration(m.latency)} to wake",18,white,6,true)
            card.line("Rings  ${s.rings}     Snoozes  ${s.snoozes}     Dismissals  ${s.dismissals}",14,blue,16)
            val why = if (s.early) "Light sleep" else "Fixed alarm"
            card.line("$why · Target ${displayTime(m.scheduled,zone)}",14,muted,14)
            card.line("First ring  ${displayTime(s.first,zone)}",14,muted,5)
            if (s.firstDismiss > 0) card.line("First dismiss  ${displayTime(s.firstDismiss,zone)}",14,muted,5)
            if (zone != ZoneId.systemDefault()) card.line(zone.id,12,muted,4)
        }
    }
    @Deprecated("Activity back handling")
    override fun onBackPressed() {
        if (draft != null && !busy) { draft = null; render() }
        else super.onBackPressed()
    }
}
