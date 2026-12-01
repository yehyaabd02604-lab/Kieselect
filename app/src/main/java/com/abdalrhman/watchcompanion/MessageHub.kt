package com.abdalrhman.watchcompanion

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * رسايل واتساب اللي ينفع نرد عليها.
 *
 * إشعار واتساب فيه زرار "رد" جواه RemoteInput. لو بعتنا نص في الزرار ده،
 * واتساب بيبعته كأنك كتبته. ده نفس اللي ساعات Garmin وFitbit بتعمله.
 * الحدود: ينفع رد بس على شات جالك منه إشعار ولسه الإشعار موجود.
 */
object MessageHub {
    private const val TAG = "MessageHub"

    data class Chat(
        val id: String,       // مفتاح الإشعار
        val title: String,    // اسم الشخص أو الجروب
        val lastText: String,
        val timeMs: Long,
        val app: String,      // واتساب أو واتساب بيزنس
    )

    private class Entry(val chat: Chat, val action: Notification.Action)

    private val entries = ConcurrentHashMap<String, Entry>()
    private val _chats = MutableStateFlow<List<Chat>>(emptyList())
    val chats: StateFlow<List<Chat>> = _chats.asStateFlow()

    /** بيتنادى لما رسالة جديدة توصل: عشان نبعتها للساعة */
    var onNewMessage: (Chat) -> Unit = { }

    val quickReplies = listOf("تمام", "في الطريق", "هكلمك بعدين", "مش فاضي دلوقتي", "حاضر")

    val supportedPackages = mapOf(
        "com.whatsapp" to "واتساب",
        "com.whatsapp.w4b" to "واتساب بيزنس",
    )

    fun onPosted(key: String, packageName: String, notification: Notification) {
        val appName = supportedPackages[packageName] ?: return
        // إشعار الملخص بتاع الجروب ("5 رسايل من 3 شاتات") مالوش رد
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val reply = findReplyAction(notification) ?: return
        val extras = notification.extras
        val title = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString() ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

        val chat = Chat(key, title, text, System.currentTimeMillis(), appName)
        val isNew = entries[key]?.chat?.lastText != text
        entries[key] = Entry(chat, reply)
        publish()
        if (isNew) onNewMessage(chat)
    }

    fun onRemoved(key: String) {
        if (entries.remove(key) != null) publish()
    }

    /** يبعت [text] كرد في الشات [chatId]. بيرجع true لو اتبعت. */
    fun reply(context: Context, chatId: String, text: String): Boolean {
        val entry = entries[chatId] ?: run {
            Log.w(TAG, "No reply action for $chatId (notification gone?)")
            return false
        }
        val inputs = entry.action.remoteInputs ?: return false
        val results = Bundle().apply {
            for (input in inputs) putCharSequence(input.resultKey, text)
        }
        val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        RemoteInput.addResultsToIntent(inputs, intent, results)
        return try {
            entry.action.actionIntent.send(context, 0, intent)
            Log.i(TAG, "Replied to ${entry.chat.title}")
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "Reply intent canceled", e)
            onRemoved(chatId)
            false
        }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? =
        notification.actions?.firstOrNull { action ->
            val inputs = action.remoteInputs
            !inputs.isNullOrEmpty() && inputs.any { it.allowFreeFormInput } &&
                (action.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY ||
                    action.semanticAction == Notification.Action.SEMANTIC_ACTION_NONE)
        }

    private fun publish() {
        _chats.value = entries.values.map { it.chat }.sortedByDescending { it.timeMs }
    }
}
