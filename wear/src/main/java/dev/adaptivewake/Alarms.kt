package dev.adaptivewake

import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import com.google.android.gms.wearable.*
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

val backgroundPulse get() = if (Build.VERSION.SDK_INT >= 36)
    "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND" else "android.permission.BODY_SENSORS_BACKGROUND"

fun Entry.plan() = WakePlan(token, WakeMode.valueOf(rule.mode), at, rule.window)

/** One main-thread writer. Each occurrence has its own token and independent fixed deadline. */
object Alarms {
    var phoneSeenAt = 0L
        private set
    fun phoneActive() { phoneSeenAt = SystemClock.elapsedRealtime() }
    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext()
        .getSharedPreferences("wake-plan", Context.MODE_PRIVATE)
    private var cache: Book? = null
    fun book(c: Context): Book {
        cache?.let { return it }
        val p = prefs(c)
        val raw = p.getString("book", null)
        val legacy = p.getString("id", null)
        val loaded = when {
            raw != null -> JSONObject(raw).book()
            legacy != null -> {
                val at = p.getLong("latest", 0)
                val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
                val r = Rule(hour = t.hour, minute = t.minute, days = 0, window = p.getInt("window",30),
                    mode = p.getString("mode","DEADLINE")!!)
                Book(listOf(Entry(r, at, legacy)))
            }
            else -> Book()
        }
        cache = loaded
        return loaded
    }
    fun current(c: Context) = book(c).next?.plan()
    fun stageUsed(c: Context) = book(c).next?.active == true
    fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    fun background(c: Context) = c.checkSelfPermission(pulsePermission) == PackageManager.PERMISSION_GRANTED &&
        (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(backgroundPulse) == PackageManager.PERMISSION_GRANTED)
    fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    private fun operation(c: Context, e: Entry, action: String): PendingIntent {
        val intent = Intent(c, RingService::class.java).setAction(action)
            .setData(Uri.parse("adaptivewake://ring/${e.token}"))
        return PendingIntent.getForegroundService(c, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }
    private fun start(c: Context, e: Entry) = PendingIntent.getBroadcast(c,0,
        Intent(c,AlarmReceiver::class.java).setAction("track")
            .setData(Uri.parse("adaptivewake://track/${e.token}")),PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(c: Context, e: Entry, action: String = "FIXED", at: Long = e.due): Boolean {
        if (!e.rule.enabled) return true
        return runCatching {
            c.getSystemService(AlarmManager::class.java).setAlarmClock(
                AlarmManager.AlarmClockInfo(at, open(c)), operation(c,e,action))
        }.isSuccess
    }

    private fun cancel(c: Context, e: Entry) {
        val manager = c.getSystemService(AlarmManager::class.java)
        for (action in listOf("FIXED","LIGHT")) manager.cancel(operation(c,e,action))
        manager.cancel(start(c,e))
    }

    // Start ahead of the window when the user has separately allowed background pulse access.
    private fun prepare(c: Context, e: Entry?) {
        if (e == null || e.active || e.rule.mode != "PULSE" || !background(c)) return
        val now = System.currentTimeMillis()
        if (e.at <= now + 10_000) return
        val time = e.at - (e.rule.window + 60) * MINUTE
        runCatching {
            c.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, maxOf(time,now + 6_000),start(c,e))
        }
    }
    fun track(c: Context, id: String) {
        val e = book(c).next ?: return
        if (e.token != id || e.rule.mode != "PULSE" || RecorderService.status.phase != Phase.IDLE ||
            !background(c) || !c.getSystemService(UserManager::class.java).isUserUnlocked) return
        runCatching { c.startForegroundService(Intent(c,RecorderService::class.java)
            .putExtra(RecorderService.PLAN_ID,id)) }
    }

    private fun save(c: Context, changed: Book): Boolean {
        val old = book(c)
        val updated = changed.copy(revision = old.revision + 1)
        if (!prefs(c).edit().remove("id").putString("book",updated.json().toString()).commit()) return false
        cache = updated
        if (old.next?.token != updated.next?.token) {
            old.next?.let { c.getSystemService(AlarmManager::class.java).cancel(start(c,it)) }
            phoneSeenAt = 0L
            RecorderService.end("Alarm changed")
            prepare(c,updated.next)
        }
        publish(c)
        return true
    }

    private fun replace(c: Context, old: Entry?, fresh: Entry?, report: Morning? = null): Boolean {
        val b = book(c).replace(old,fresh)
        // Reserve the next exact alarm before retiring the previous occurrence.
        if (fresh != null && !schedule(c,fresh)) return false
        val changed = if (report == null) b else b.copy(mornings = (listOf(report) + b.mornings).take(HISTORY))
        if (!save(c,changed)) {
            if (fresh != null) cancel(c,fresh)
            if (old != null) schedule(c,old)
            return false
        }
        if (old != null && old.token != fresh?.token) cancel(c,old)
        return true
    }

    fun edit(c: Context, rule: Rule, delete: Boolean = false, expected: String? = null): String {
        val b = book(c)
        val old = b.alarms.find { it.rule.id == rule.id }
        if (expected != null && (old?.token ?: "") != expected) return "Alarm changed. Refresh and try again."
        if (old?.active == true) return "Finish this alarm on the watch first."
        if (old == null && b.alarms.size >= MAX_ALARMS) return "You can save up to $MAX_ALARMS alarms."
        if (delete && old == null) return "Alarm already removed."
        val fresh = if (delete) null else {
            if (rule.enabled && !allowed(c)) return "Allow exact alarms on the watch."
            if (rule.enabled && !RingService.prepare(c.getSystemService(NotificationManager::class.java)))
                return "Enable alarm notifications on the watch."
            Entry(rule,if (rule.enabled) rule.next(System.currentTimeMillis()) else 0)
        }
        return if (replace(c,old,fresh)) "" else "Could not update the watch alarm."
    }

    fun lightSleep(c: Context, plan: WakePlan): Boolean {
        val e = book(c).next ?: return false
        val now = System.currentTimeMillis()
        return !e.active && e.plan() == plan && plan.accepts(e.token,now,Trigger.LIGHT) &&
            schedule(c,e,"LIGHT",now)
    }

    /** Includes the persisted five-minute watchdog for process death during playback. */
    fun begin(c: Context, token: String?, action: String?): Entry? {
        val b = book(c)
        val e = b.alarms.find { it.token == token && it.rule.enabled } ?: return null
        val now = System.currentTimeMillis()
        val light = action == "LIGHT"
        if (light) {
            if (e.active || b.next != e || !e.plan().accepts(token,now,Trigger.LIGHT)) return null
        } else if (action != "FIXED" || now < e.due) return null
        if (RingService.ringing?.id == token) {
            pause(c,e,Step.UNANSWERED)
            return null
        }
        if (RingService.ringing != null) {
            schedule(c,e,at = now + 15_000)
            return null
        }
        if (e.session.step == Step.CHECKING && RecorderService.awake(e,now)) {
            if (finish(c,e,"Estimated")) return null
        }
        val ringing = e.copy(session = e.session.ring(now,light))
        if (!replace(c,e,ringing)) return null
        RecorderService.verify(ringing)
        if (e.rule.mode == "PULSE") track(c,e.token)
        return ringing
    }

    fun pause(c: Context, e: Entry, step: Step): Boolean {
        if (e !in book(c).alarms || e.session.step != Step.RINGING) return false
        val next = e.copy(session = e.session.pause(System.currentTimeMillis(),e.at,step,e.rule.snooze))
        if (!replace(c,e,next)) return false
        RecorderService.verify(next)
        c.stopService(Intent(c,RingService::class.java))
        return true
    }

    fun finish(c: Context, e: Entry, result: String = "Confirmed"): Boolean {
        if (!e.active || e !in book(c).alarms) return false
        val now = System.currentTimeMillis()
        val report = Morning(e.rule.label,e.at,now,result,e.session)
        val next = e.advance(now)
        if (!replace(c,e,next,report)) {
            if (!replace(c,e,next.copy(rule=next.rule.copy(enabled=false),at=0),report)) return false
            android.widget.Toast.makeText(c,"Repeat disabled. Check alarm access.",android.widget.Toast.LENGTH_LONG).show()
        }
        if (RingService.ringing?.id == e.token) c.stopService(Intent(c,RingService::class.java))
        return true
    }

    fun restore(c: Context, clockChanged: Boolean = false): Boolean {
        if (RingService.ringing == null) RingService.restoreVolume(c)
        val now = System.currentTimeMillis()
        var ok = true
        for (e in book(c).alarms.filter { it.rule.enabled }) {
            if (RingService.ringing?.id == e.token) continue
            if (!allowed(c)) { ok = false; continue }
            val success = when {
                !e.active && now > e.at + WakePlan.RING_MS -> replace(c,e,e.advance(now))
                !e.active && clockChanged && e.at > now -> replace(c,e,Entry(e.rule,e.rule.next(now)))
                e.session.step == Step.RINGING -> {
                    val resumed = e.copy(session = e.session.copy(step = Step.UNANSWERED,due = now))
                    replace(c,e,resumed)
                }
                else -> schedule(c,e)
            }
            if (!success) ok = false
        }
        prepare(c,book(c).next)
        return ok
    }

    fun snapshot(c: Context): JSONObject = book(c).json().put("auto",background(c))
        .put("ready",allowed(c) && RingService.prepare(c.getSystemService(NotificationManager::class.java)))
    fun publish(c: Context) {
        if (!c.getSystemService(UserManager::class.java).isUserUnlocked) return
        runCatching {
            val bytes = snapshot(c).toString().encodeToByteArray()
            Wearable.getDataClient(c).putDataItem(PutDataRequest.create(STATE_PATH).setData(bytes).setUrgent())
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.lastPathSegment
        when (intent.action) {
            "track" -> if (id != null) Alarms.track(context,id)
            "dismiss", "snooze" -> {
                val e = Alarms.book(context).next ?: return
                if (e.acceptsAction(id,intent.getIntExtra("ring",0)))
                    Alarms.pause(context,e,if (intent.action == "dismiss") Step.CHECKING else Step.SNOOZED)
            }
            else -> {
                Alarms.restore(context,intent.action in listOf(Intent.ACTION_TIME_CHANGED,Intent.ACTION_TIMEZONE_CHANGED))
                Alarms.publish(context)
            }
        }
    }
}

class AlarmLink : WearableListenerService() {
    override fun onRequest(nodeId: String, path: String, data: ByteArray): Task<ByteArray>? {
        if (path != SYNC_PATH || data.size > 2048) return null
        val reply = TaskCompletionSource<ByteArray>()
        Handler(Looper.getMainLooper()).post {
            val error = runCatching {
                if (data.isEmpty()) "" else {
                    val request = JSONObject(data.decodeToString())
                    val rule = request.getJSONObject("rule").rule()
                    require(rule.mode == "PULSE")
                    Alarms.edit(this,rule,request.getBoolean("delete"),request.getString("expected"))
                }
            }.getOrElse { "Could not read alarm. Update both apps." }
            reply.setResult(Alarms.snapshot(this).put("error",error).toString().encodeToByteArray())
        }
        return reply.task
    }
}
