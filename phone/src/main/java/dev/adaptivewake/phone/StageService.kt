package dev.adaptivewake.phone

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.Wearable
import dev.adaptivewake.StageWindow
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class NightEnded(val reason: String) : Exception()

private suspend fun <T> Task<T>.awaitReply(): T = withTimeoutOrNull(10_000L) {
    suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            if (task.isSuccessful) continuation.resume(task.result)
            else continuation.resumeWithException(NightEnded("Watch link failed. Check the fixed alarm."))
        }
    }
} ?: throw NightEnded("Watch did not reply. Check the fixed alarm.")

class StageService : Service() {
    companion object {
        @Volatile var status = "Ready to connect"
        @Volatile var running = false
            private set
        private const val CHANNEL = "stage-analysis"
        private const val STOP = "dev.adaptivewake.STOP_ANALYSIS"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var analysis: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (analysis != null) return START_NOT_STICKY
        val key = intent?.getStringExtra("key")
        intent?.removeExtra("key")
        if (key.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Sleep analysis", NotificationManager.IMPORTANCE_LOW))
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) {
            status = "Enable the Sleep analysis notification to use the microphone."
            stopSelf()
            return START_NOT_STICKY
        }
        val stop = PendingIntent.getService(this, 0, Intent(this, StageService::class.java).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, PhoneActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("AdaptiveWake · Light sleep")
            .setContentText("Overnight microphone analysis").setOngoing(true).setLocalOnly(true)
            .setContentIntent(open).addAction(Notification.Action.Builder(null, "Stop analysis", stop).build())
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        try {
            startForeground(3, notification.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (_: RuntimeException) {
            status = "Microphone unavailable. Check permissions and retry."
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        analysis = scope.launch {
            try {
                status = "Looking for your watch…"
                val node = Wearable.getNodeClient(this@StageService).connectedNodes.awaitReply()
                    .filter { it.isNearby }.singleOrNull()
                    ?: throw NightEnded("Connect one nearby watch with AdaptiveWake Stages.")
                val messages = Wearable.getMessageClient(this@StageService)
                suspend fun request(payload: String): String =
                    messages.sendRequest(node.id, StageWindow.PATH, payload.encodeToByteArray())
                        .awaitReply().decodeToString()
                val plan = StageWindow.decode(request(""), System.currentTimeMillis())
                    ?: throw NightEnded("Set Light sleep on the watch within 12 hours of your wake time.")
                val remaining = plan.latestMs - System.currentTimeMillis()
                withTimeout(remaining) {
                    status = "Checking live stage access…"
                    analyze(applicationContext, key, plan, ::request)
                }
            } catch (_: TimeoutCancellationException) {
                status = "Wake time reached. Check the watch."
            } catch (e: NightEnded) {
                status = e.reason
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "Analysis unavailable. Check your key, internet and watch connection."
            } finally {
                if (isActive) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        if (analysis?.isCancelled == true) status = "Analysis stopped. Manage the alarm on your watch."
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
