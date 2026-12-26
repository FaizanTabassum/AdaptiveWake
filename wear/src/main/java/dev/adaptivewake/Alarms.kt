package dev.adaptivewake

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/** Scheduling and cancellation run on the main thread. Only the one-shot plan needs Direct Boot. */
object Alarms {
    // Transient status for the watch face. A process restart always starts disconnected.
    var phoneSeenAt = 0L
        private set

    private fun prefs(c: Context) = c.createDeviceProtectedStorageContext()
        .getSharedPreferences("wake-plan", Context.MODE_PRIVATE)

    fun current(c: Context): WakePlan? {
        val p = prefs(c)
        val id = p.getString("id", null) ?: return null
        return WakePlan(id, WakeMode.valueOf(p.getString("mode", "DEADLINE")!!),
            p.getLong("latest", 0L), p.getInt("window", 30))
    }

    fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    // Include both fields in PendingIntent identity. A stale alarm must never fire a new plan.
    private fun operation(c: Context, id: String, reason: Trigger): PendingIntent =
        PendingIntent.getForegroundService(c, 0, Intent(c, RingService::class.java)
            .setAction(reason.name).setData(Uri.parse("adaptivewake://ring/$id")),
            PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(c: Context, plan: WakePlan, reason: Trigger): Boolean {
        val time = if (reason == Trigger.FIXED) plan.latestMs else System.currentTimeMillis()
        return try {
            c.getSystemService(AlarmManager::class.java).setAlarmClock(
                AlarmManager.AlarmClockInfo(time, open(c)), operation(c, plan.id, reason))
            true
        } catch (_: RuntimeException) {
            false
        }
    }

    fun arm(c: Context, plan: WakePlan): Boolean {
        if (current(c) != null || !allowed(c) || plan.latestMs <= System.currentTimeMillis()) return false
        phoneSeenAt = 0
        val saved = prefs(c).edit().clear().putString("id", plan.id).putString("mode", plan.mode.name)
            .putLong("latest", plan.latestMs).putInt("window", plan.windowMinutes).commit()
        if (saved && schedule(c, plan, Trigger.FIXED)) return true
        prefs(c).edit().clear().commit()
        return false
    }

    fun early(c: Context, plan: WakePlan, reason: Trigger): Boolean {
        if (current(c)?.id != plan.id || reason == Trigger.FIXED ||
            System.currentTimeMillis() >= plan.latestMs) return false
        if (plan.mode == WakeMode.PULSE || (plan.mode == WakeMode.LIGHT) != (reason == Trigger.LIGHT)) return false
        // An independent exact event lets Android wake the ringing service from the background.
        return schedule(c, plan, reason)
    }

    fun stageUsed(c: Context) = prefs(c).getBoolean("stageUsed", false)

    fun phoneActive() { phoneSeenAt = android.os.SystemClock.elapsedRealtime() }

    fun lightSleep(c: Context, plan: WakePlan): Boolean {
        if (current(c) != plan || plan.mode != WakeMode.LIGHT || stageUsed(c)) return false
        // A lost reply or a timed-out ring must never trigger another early alarm.
        if (!prefs(c).edit().putBoolean("stageUsed", true).commit()) return false
        if (early(c, plan, Trigger.LIGHT)) return true
        prefs(c).edit().remove("stageUsed").commit()
        return false
    }

    fun clear(c: Context, id: String) {
        if (current(c)?.id != id) return
        prefs(c).edit().clear().commit()
        val manager = c.getSystemService(AlarmManager::class.java)
        for (trigger in Trigger.entries) manager.cancel(operation(c, id, trigger))
        c.stopService(Intent(c, RingService::class.java))
        RecorderService.end("Stopped")
    }

    /** Restore just the fixed alarm after boot or an update. Never restart sensors silently. */
    fun restore(c: Context): Boolean {
        val plan = current(c) ?: return true
        if (RingService.ringing != null) return true
        if (System.currentTimeMillis() > plan.latestMs + WakePlan.RING_MS) {
            clear(c, plan.id)
            return false
        }
        return allowed(c) && schedule(c, plan, Trigger.FIXED)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == DISMISS) {
            val id = intent.data?.lastPathSegment ?: return
            if (RingService.ringing?.id == id) Alarms.clear(context, id)
        } else Alarms.restore(context)
    }

    companion object {
        const val DISMISS = "dev.adaptivewake.DISMISS"
    }
}
