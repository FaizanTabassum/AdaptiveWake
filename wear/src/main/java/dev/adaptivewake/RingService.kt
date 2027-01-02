package dev.adaptivewake

import android.app.*
import android.content.Context
import android.content.Intent
import android.media.*
import android.net.Uri
import android.os.*

@Suppress("DEPRECATION")
class RingService : Service() {
    companion object {
        const val CHANNEL = "wake-alarms"
        var ringing: WakePlan? = null
            private set
        private fun volumePrefs(c: Context) = c.createDeviceProtectedStorageContext()
            .getSharedPreferences("ring-sound",Context.MODE_PRIVATE)

        fun restoreVolume(c: Context) {
            val p = volumePrefs(c)
            val stream = AudioManager.STREAM_ALARM
            val saved = p.getInt("volume",-1)
            if (saved < 0) return
            runCatching {
                val a = c.getSystemService(AudioManager::class.java)
                // Respect a volume adjustment made by the wearer while the alarm was sounding.
                if (a.getStreamVolume(stream) == a.getStreamMaxVolume(stream))
                    a.setStreamVolume(stream,saved,0)
                p.edit().remove("volume").commit()
            }
        }

        fun prepare(manager: NotificationManager): Boolean {
            val channel = NotificationChannel(CHANNEL, "Wake alarms", NotificationManager.IMPORTANCE_HIGH)
            channel.setSound(null, null)
            channel.enableVibration(false)
            manager.createNotificationChannel(channel)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var tone: Ringtone? = null
    private var beeper: ToneGenerator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?) = null

    private fun action(e: Entry, name: String, label: String): Notification.Action {
        val intent = Intent(this,AlarmReceiver::class.java).setAction(name)
            .setData(Uri.parse("adaptivewake://${e.session.rings}/${e.token}"))
            .putExtra("ring",e.session.rings)
        return Notification.Action.Builder(null,label,PendingIntent.getBroadcast(this,0,intent,
            PendingIntent.FLAG_IMMUTABLE)).build()
    }

    private fun sound(boost: Boolean) {
        val stream = AudioManager.STREAM_ALARM
        restoreVolume(this)
        if (boost) runCatching {
            val a = getSystemService(AudioManager::class.java)
            if (!a.isVolumeFixed && volumePrefs(this).edit().putInt("volume",a.getStreamVolume(stream)).commit())
                a.setStreamVolume(stream,a.getStreamMaxVolume(stream),0)
        }
        runCatching {
            val pattern = longArrayOf(0,650,260,650,900)
            val wave = if (boost) VibrationEffect.createWaveform(pattern,intArrayOf(0,255,0,255,0),0)
                else VibrationEffect.createWaveform(pattern,0)
            getSystemService(Vibrator::class.java).vibrate(wave,audio)
        }
        runCatching {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(this,RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            tone = RingtoneManager.getRingtone(this,uri)?.apply {
                audioAttributes = audio
                volume = 1f
                isLooping = true
                play()
            }
        }
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (!runCatching { tone?.isPlaying == true }.getOrDefault(false)) {
                    runCatching {
                        if (beeper == null) beeper = ToneGenerator(stream,100)
                        beeper?.startTone(ToneGenerator.TONE_PROP_BEEP2,600)
                    }
                }
                handler.postDelayed(this,1200)
            }
        },700)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val e = Alarms.begin(this,intent?.data?.lastPathSegment,intent?.action)
        if (e == null) {
            if (ringing == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        ringing = e.plan()
        val manager = getSystemService(NotificationManager::class.java)
        prepare(manager)
        val retry = e.session.rings > 1
        val message = if (retry) "Wake check · Ring ${e.session.rings}" else if (e.session.early)
            "Likely light sleep" else "Time to wake up"
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_alarm).setCategory(Notification.CATEGORY_ALARM)
            .setContentTitle(e.rule.label.ifBlank { "AdaptiveWake" }).setContentText(message)
            .setOngoing(true).setLocalOnly(true).setContentIntent(Alarms.open(this))
            .addAction(action(e,"snooze","Snooze ${e.rule.snooze} min"))
            .addAction(action(e,"dismiss","Dismiss"))
        if (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
            n.setFullScreenIntent(Alarms.open(this), true)
        if (Build.VERSION.SDK_INT >= 31)
            n.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        startForeground(2,n.build())
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AdaptiveWake:ring")
            .apply { acquire(WakePlan.RING_MS + 5000) }
        sound(retry)
        handler.postDelayed({ Alarms.pause(this,e,Step.UNANSWERED) },WakePlan.RING_MS)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { tone?.stop() }
        runCatching { beeper?.release() }
        runCatching { getSystemService(Vibrator::class.java).cancel() }
        wakeLock?.let { if (it.isHeld) it.release() }
        restoreVolume(this)
        ringing = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
