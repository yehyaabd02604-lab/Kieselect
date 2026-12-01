package com.abdalrhman.watchcompanion

import android.util.Log

/** أوامر من الموبايل للساعة */
sealed interface WatchCommand {
    /** انت راكب: الساعة توقّف عدّ الخطوات */
    data object PauseSteps : WatchCommand

    /** نزلت: الساعة ترجع تعدّ */
    data object ResumeSteps : WatchCommand

    /** رسالة واتساب جديدة: الساعة تعرضها مع الردود الجاهزة */
    data class NewMessage(
        val chatId: String,
        val title: String,
        val text: String,
        val quickReplies: List<String>,
    ) : WatchCommand
}

/** أحداث من الساعة للموبايل */
sealed interface WatchEvent {
    /** رفضت المكالمة من الساعة: نقفلها على الموبايل */
    data object RejectCall : WatchEvent

    /** اخترت رد من الساعة (رد جاهز أو كلام اتحوّل لنص) */
    data class ReplyMessage(val chatId: String, val text: String) : WatchEvent
}

/**
 * الوصلة بين التطبيق والساعة.
 *
 * دلوقتي الساعة بتكلم تطبيق Kieslect بس، فالوصلة دي فاضية (NoopWatchLink).
 * لما نعرف الشريحة ونبني السيستم بتاعنا (أو نفك بروتوكول البلوتوث)، هنعمل
 * BleWatchLink يتكلم مع الساعة بـ Bluetooth LE وينفّذ نفس الـ interface،
 * ومن غير ما نغيّر أي حاجة تانية في التطبيق.
 */
interface WatchLink {
    var onEvent: (WatchEvent) -> Unit
    fun send(command: WatchCommand)
}

object NoopWatchLink : WatchLink {
    override var onEvent: (WatchEvent) -> Unit = { }

    override fun send(command: WatchCommand) {
        Log.d("WatchLink", "No watch connected yet, dropping $command")
    }
}
