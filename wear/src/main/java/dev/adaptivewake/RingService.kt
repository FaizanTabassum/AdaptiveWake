package dev.adaptivewake

import android.app.*
import android.content.Intent
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.*

/** Runs independently of recording. Both sound and vibration use the watch's alarm settings. */
@Suppress("DEPRECATION")
class RingService : Service() {
    companion object {
        const val CHANNEL = "wake-alarms"
        var ringing: WakePlan? = null
            private set
        var reason: Trigger? = null
            private set

        fun prepare(manager: NotificationManager): Boolean {
            val channel = NotificationChannel(CHANNEL, "Wake alarms", NotificationManager.IMPORTANCE_HIGH)
            // The service plays the looping alarm itself.
            channel.setSound(null, null)
            manager.createNotificationChannel(channel)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var tone: Ringtone? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val plan = Alarms.current(this)
        val trigger = Trigger.entries.firstOrNull { it.name == intent?.action }
        if (plan == null || trigger == null ||
            !plan.accepts(intent?.data?.lastPathSegment, System.currentTimeMillis(), trigger)) {
            if (ringing == null) stopSelf(startId)
            return START_NOT_STICKY
        }

        val manager = getSystemService(NotificationManager::class.java)
        prepare(manager)
        val dismiss = PendingIntent.getBroadcast(this, 0, Intent(this, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.DISMISS).setData(Uri.parse("adaptivewake://dismiss/${plan.id}")),
            PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm).setCategory(Notification.CATEGORY_ALARM)
            .setContentTitle("Time to wake up").setContentText(trigger.label)
            .setOngoing(true).setLocalOnly(true).setContentIntent(Alarms.open(this))
            .addAction(Notification.Action.Builder(null, "Dismiss", dismiss).build())
        if (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()) {
            notification.setFullScreenIntent(Alarms.open(this), true)
        }
        if (Build.VERSION.SDK_INT >= 31) {
            notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        startForeground(2, notification.build())
        // If the fixed time arrives during an early ring, renew the timeout without two tones.
        if (ringing == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AdaptiveWake:ring")
                .apply { setReferenceCounted(false) }
            runCatching {
                getSystemService(Vibrator::class.java).vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0, 650, 260, 650, 900), 0), audio)
            }
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                tone = RingtoneManager.getRingtone(this, uri)
                tone?.audioAttributes = audio
                tone?.isLooping = true
                tone?.play()
            }
        }
        ringing = plan
        reason = trigger
        wakeLock?.acquire(WakePlan.RING_MS + 5000)
        RecorderService.end("Alarm • ${trigger.label}")
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (plan.keepAfterTimeout(System.currentTimeMillis())) stopSelf()
            else Alarms.clear(this, plan.id)
        }, WakePlan.RING_MS)
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { tone?.stop() }
        runCatching { getSystemService(Vibrator::class.java).cancel() }
        wakeLock?.let { if (it.isHeld) it.release() }
        ringing = null
        reason = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
