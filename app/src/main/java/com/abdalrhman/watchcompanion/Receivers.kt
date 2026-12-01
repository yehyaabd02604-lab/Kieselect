package com.abdalrhman.watchcompanion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/** بيستقبل من Activity Recognition: ركبت ولا نزلت */
class ActivityTransitionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        Tracker.init(context)

        val nowMs = System.currentTimeMillis()
        val nowElapsedNanos = SystemClock.elapsedRealtimeNanos()

        for (event in result.transitionEvents) {
            // نحوّل وقت الحدث لوقت حقيقي، عشان نعرف الخطوات اللي قبله نشيلها
            val atMs = nowMs - (nowElapsedNanos - event.elapsedRealTimeNanos) / 1_000_000
            val entered = event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER

            when (event.activityType) {
                DetectedActivity.IN_VEHICLE -> Tracker.onVehicle(entered, atMs)
                DetectedActivity.WALKING, DetectedActivity.RUNNING ->
                    if (entered) Tracker.onVehicle(false, atMs)
            }
            Log.d("Transitions", "type=${event.activityType} enter=$entered at=$atMs")
        }
    }
}

/** زرار "إنهاء المكالمة" في الإشعار: عشان تجرّب الميزة قبل ما الساعة تتوصل */
class EndCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        CallController.endCall(context)
    }
}

/** بعد ريستارت الموبايل: يرجّع التتبع لو كان شغال */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Tracker.init(context)
        if (Tracker.store().trackingEnabled && StepTrackingService.hasActivityPermission(context)) {
            try {
                StepTrackingService.start(context)
            } catch (e: Exception) {
                Log.w("BootReceiver", "Could not restart tracking", e)
            }
        }
    }
}
