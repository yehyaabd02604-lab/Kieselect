package com.abdalrhman.watchcompanion

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * إنهاء المكالمات على الموبايل.
 *
 * TelecomManager.endCall() بيرفض المكالمة اللي بترن، أو بيقفل المكالمة
 * الشغالة. جوجل ضافته مخصوص للتطبيقات المرافقة للساعات، ومحتاج صلاحية
 * ANSWER_PHONE_CALLS. ما بيقفلش مكالمات الطوارئ.
 */
object CallController {
    private const val TAG = "CallController"

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun endCall(context: Context): Boolean {
        if (!hasPermission(context)) {
            Log.w(TAG, "ANSWER_PHONE_CALLS not granted")
            return false
        }
        val telecom = context.getSystemService(TelecomManager::class.java) ?: return false
        return try {
            telecom.endCall().also { Log.i(TAG, "endCall -> $it") }
        } catch (e: SecurityException) {
            Log.w(TAG, "endCall refused", e)
            false
        }
    }
}
