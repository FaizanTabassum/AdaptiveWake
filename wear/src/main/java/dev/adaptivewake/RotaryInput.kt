package dev.adaptivewake

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants as Haptic
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

internal fun MotionEvent.bezelSteps(): Int {
    if (actionMasked != MotionEvent.ACTION_SCROLL || !isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) return 0
    var steps = bezelStep(getAxisValue(MotionEvent.AXIS_SCROLL), getAxisValue(MotionEvent.AXIS_VSCROLL))
    for (i in 0 until historySize) {
        steps += bezelStep(getHistoricalAxisValue(MotionEvent.AXIS_SCROLL, i),
            getHistoricalAxisValue(MotionEvent.AXIS_VSCROLL, i))
    }
    return steps
}

internal fun TickCadence.tick(view: View, accent: Boolean = false) {
    val effect = when (next(SystemClock.uptimeMillis(), accent)) {
        Tick.ACCENT -> Haptic.CONTEXT_CLICK
        Tick.NORMAL -> Haptic.CLOCK_TICK
        Tick.SOFT -> if (Build.VERSION.SDK_INT >= 34) Haptic.SEGMENT_FREQUENT_TICK else Haptic.CLOCK_TICK
        null -> return
    }
    view.performHapticFeedback(effect)
}
