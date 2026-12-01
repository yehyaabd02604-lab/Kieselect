package com.abdalrhman.watchcompanion

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.StepsRecord
import java.time.Instant
import java.time.ZoneId

/** بيكتب الخطوات المتأكدة في Health Connect، ومنه بتوصل لـ Google Health */
class HealthConnectWriter(private val context: Context) {

    private data class Entry(val steps: Int, val startMs: Long, val endMs: Long)

    private val pending = mutableListOf<Entry>()

    val permissions = setOf(
        HealthPermission.getWritePermission(StepsRecord::class),
        HealthPermission.getReadPermission(StepsRecord::class),
    )

    fun isAvailable(): Boolean =
        HealthConnectClient.getSdkStatus(context) == HealthConnectClient.SDK_AVAILABLE

    suspend fun hasPermissions(): Boolean {
        if (!isAvailable()) return false
        val client = HealthConnectClient.getOrCreate(context)
        return client.permissionController.getGrantedPermissions().containsAll(permissions)
    }

    fun enqueue(steps: Int, startMs: Long, endMs: Long) {
        synchronized(pending) {
            pending.add(Entry(steps, startMs, endMs))
            // لو Health Connect مش متوصل لفترة طويلة، ما نخليش القايمة تكبر للأبد
            if (pending.size > 5_000) pending.subList(0, pending.size - 5_000).clear()
        }
    }

    /** بيبعت كل الخطوات المستنية في record واحد. بيرجع true لو اتبعتت. */
    suspend fun flush(): Boolean {
        val batch = synchronized(pending) {
            if (pending.isEmpty()) return false
            pending.toList().also { pending.clear() }
        }
        try {
            if (!hasPermissions()) {
                requeue(batch)
                return false
            }
            val startMs = batch.minOf { it.startMs }
            var endMs = batch.maxOf { it.endMs }
            if (endMs <= startMs) endMs = startMs + 1_000
            val count = batch.sumOf { it.steps }.toLong()

            val start = Instant.ofEpochMilli(startMs)
            val end = Instant.ofEpochMilli(endMs)
            val zone = ZoneId.systemDefault().rules

            val record = StepsRecord(
                count = count,
                startTime = start,
                startZoneOffset = zone.getOffset(start),
                endTime = end,
                endZoneOffset = zone.getOffset(end),
            )
            HealthConnectClient.getOrCreate(context).insertRecords(listOf(record))
            Log.i(TAG, "Wrote $count steps to Health Connect")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Health Connect write failed", e)
            requeue(batch)
            return false
        }
    }

    private fun requeue(batch: List<Entry>) {
        synchronized(pending) { pending.addAll(0, batch) }
    }

    companion object {
        private const val TAG = "HealthConnectWriter"
    }
}
