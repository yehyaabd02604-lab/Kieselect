package com.abdalrhman.watchcompanion

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** بيسمع لإشعارات واتساب عشان نقدر نرد عليها */
class WhatsAppListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        Tracker.init(this)
        // الإشعارات اللي كانت موجودة قبل ما الخدمة تشتغل
        activeNotifications?.forEach { onNotificationPosted(it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        MessageHub.onPosted(sbn.key, sbn.packageName, sbn.notification)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        MessageHub.onRemoved(sbn.key)
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners"
            ) ?: return false
            val me = ComponentName(context, WhatsAppListenerService::class.java)
            return flat.split(":").any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
