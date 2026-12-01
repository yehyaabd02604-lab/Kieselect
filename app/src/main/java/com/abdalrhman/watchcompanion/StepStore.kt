package com.abdalrhman.watchcompanion

import android.content.Context
import java.time.LocalDate

/** بيحفظ عدد خطوات النهارده وآخر قراية من سنسور الموبايل */
class StepStore(context: Context) {
    private val prefs = context.getSharedPreferences("steps", Context.MODE_PRIVATE)

    private fun today() = LocalDate.now().toString()

    fun committedToday(): Int = prefs.getInt("committed_${today()}", 0)
    fun rejectedToday(): Int = prefs.getInt("rejected_${today()}", 0)

    fun addCommitted(steps: Int) {
        val key = "committed_${today()}"
        prefs.edit().putInt(key, prefs.getInt(key, 0) + steps).apply()
    }

    fun addRejected(steps: Int) {
        val key = "rejected_${today()}"
        prefs.edit().putInt(key, prefs.getInt(key, 0) + steps).apply()
    }

    /**
     * سنسور TYPE_STEP_COUNTER بيدّي مجموع الخطوات من آخر ريستارت.
     * الدالة دي بترجع الفرق من آخر قراية.
     */
    fun consumeSensorTotal(total: Long): Long {
        val last = prefs.getLong("last_sensor_total", -1L)
        prefs.edit().putLong("last_sensor_total", total).apply()
        // أول قراية، أو الموبايل اتعمله ريستارت والعداد رجع من الصفر
        if (last < 0 || total < last) return 0
        return total - last
    }

    /** لما التتبع يبدأ: ما نحسبش الخطوات اللي حصلت والتطبيق مقفول */
    fun resetSensorBaseline() {
        prefs.edit().putLong("last_sensor_total", -1L).apply()
    }

    var trackingEnabled: Boolean
        get() = prefs.getBoolean("tracking_enabled", false)
        set(value) = prefs.edit().putBoolean("tracking_enabled", value).apply()

    var lastSyncMs: Long
        get() = prefs.getLong("last_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_sync_ms", value).apply()
}
