package com.abdalrhman.watchcompanion

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** خدمة شغالة في الخلفية: بتعدّ الخطوات وتعرف إمتى انت راكب */
class StepTrackingService : Service(), SensorEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var sensorManager: SensorManager
    private var transitionIntent: PendingIntent? = null

    override fun onCreate() {
        super.onCreate()
        Tracker.init(this)
        createChannel()

        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(Tracker.state.value),
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0,
            )
        } catch (e: Exception) {
            // غالبًا صلاحية ACTIVITY_RECOGNITION مش متاخدة
            Log.e(TAG, "Could not start foreground", e)
            stopSelf()
            return
        }

        Tracker.onTrackingStarted()
        startStepSensor()
        startActivityTransitions()

        // كل 15 ثانية: الخطوات المستنية تتحسب. كل 5 دقايق: مزامنة Health Connect
        scope.launch {
            var lastSync = 0L
            while (isActive) {
                delay(15_000)
                val now = System.currentTimeMillis()
                Tracker.tick(now)
                if (now - lastSync >= SYNC_INTERVAL_MS) {
                    Tracker.syncHealthConnect()
                    lastSync = now
                }
            }
        }

        // تحديث الإشعار، بحد أقصى مرة كل ثانية
        scope.launch {
            Tracker.state.collectLatest { state ->
                delay(1_000)
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (::sensorManager.isInitialized) sensorManager.unregisterListener(this)
        stopActivityTransitions()
        Tracker.setRunning(false)
        // آخر مزامنة قبل ما الخدمة تقف
        CoroutineScope(Dispatchers.IO).launch { Tracker.syncHealthConnect() }
        scope.cancel()
        super.onDestroy()
    }

    // ---- سنسور الخطوات ----

    private fun startStepSensor() {
        sensorManager = getSystemService(SensorManager::class.java)
        val counter = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (counter == null) {
            Log.e(TAG, "This phone has no step counter sensor")
            return
        }
        sensorManager.registerListener(this, counter, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_STEP_COUNTER) {
            Tracker.onSensorTotal(event.values[0].toLong(), System.currentTimeMillis())
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // ---- معرفة إنك راكب ----

    @SuppressLint("MissingPermission")
    private fun startActivityTransitions() {
        if (!hasActivityPermission(this)) return

        fun transition(type: Int, kind: Int) = ActivityTransition.Builder()
            .setActivityType(type)
            .setActivityTransition(kind)
            .build()

        val request = ActivityTransitionRequest(
            listOf(
                transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                transition(DetectedActivity.IN_VEHICLE, ActivityTransition.ACTIVITY_TRANSITION_EXIT),
                // لو بدأت تمشي، يبقى أكيد نزلت حتى لو الـ EXIT اتأخر
                transition(DetectedActivity.WALKING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
                transition(DetectedActivity.RUNNING, ActivityTransition.ACTIVITY_TRANSITION_ENTER),
            )
        )

        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        // Activity Recognition محتاج يضيف بيانات للـ Intent، فلازم يبقى MUTABLE
        if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
        val pending = PendingIntent.getBroadcast(
            this, 0, Intent(this, ActivityTransitionReceiver::class.java), flags
        )
        transitionIntent = pending

        ActivityRecognition.getClient(this)
            .requestActivityTransitionUpdates(request, pending)
            .addOnFailureListener { Log.e(TAG, "Activity transitions failed", it) }
    }

    @SuppressLint("MissingPermission")
    private fun stopActivityTransitions() {
        val pending = transitionIntent ?: return
        if (hasActivityPermission(this)) {
            ActivityRecognition.getClient(this).removeActivityTransitionUpdates(pending)
        }
        transitionIntent = null
    }

    // ---- الإشعار ----

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "تتبع الخطوات", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(state: Tracker.UiState): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val endCall = PendingIntent.getBroadcast(
            this, 1, Intent(this, EndCallReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val status = if (state.inVehicle) "راكب: العدّ واقف" else "العدّ شغال"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_directions)
            .setContentTitle("${state.stepsToday} خطوة النهارده")
            .setContentText(status)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "إنهاء المكالمة", endCall)
            .build()
    }

    companion object {
        private const val TAG = "StepTrackingService"
        private const val CHANNEL_ID = "tracking"
        private const val NOTIFICATION_ID = 1
        private const val SYNC_INTERVAL_MS = 5 * 60_000L

        fun hasActivityPermission(context: Context): Boolean =
            Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACTIVITY_RECOGNITION
            ) == PackageManager.PERMISSION_GRANTED

        fun start(context: Context) {
            Tracker.init(context)
            Tracker.store().trackingEnabled = true
            ContextCompat.startForegroundService(
                context, Intent(context, StepTrackingService::class.java)
            )
        }

        fun stop(context: Context) {
            Tracker.init(context)
            Tracker.store().trackingEnabled = false
            context.stopService(Intent(context, StepTrackingService::class.java))
        }
    }
}
