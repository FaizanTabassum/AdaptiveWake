package dev.adaptivewake

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.WearableListenerService

/** The Wear OS Data Layer delivers requests from the matching signed phone package. */
class StageListener : WearableListenerService() {
    override fun onRequest(nodeId: String, path: String, data: ByteArray): Task<ByteArray>? {
        if (path != StageWindow.PATH) return null
        val reply = TaskCompletionSource<ByteArray>()
        // Serialize with cancellation, dismissal and fixed alarm delivery.
        Handler(Looper.getMainLooper()).post {
            val response = if (data.size <= 128) respond(data.decodeToString()) else ""
            reply.setResult(response.encodeToByteArray())
        }
        return reply.task
    }

    private fun respond(request: String): String {
        val plan = Alarms.current(this) ?: return ""
        val now = System.currentTimeMillis()
        if (plan.mode != WakeMode.LIGHT || plan.latestMs <= now || RingService.ringing != null ||
            Alarms.stageUsed(this) || !Alarms.allowed(this)) return ""
        val window = StageWindow(plan.id, plan.latestMs, plan.windowMinutes)
        if (request.isEmpty()) return window.encode()
        if (request == plan.id) {
            Alarms.phoneActive()
            return window.encode()
        }
        return if (window.accepts(request, now) && Alarms.lightSleep(this, plan)) StageWindow.RING else ""
    }
}
