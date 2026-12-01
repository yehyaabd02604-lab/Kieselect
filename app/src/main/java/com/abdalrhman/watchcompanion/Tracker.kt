package com.abdalrhman.watchcompanion

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** المخ بتاع التطبيق: بيوصل السنسور والفلتر والتخزين وHealth Connect والساعة */
object Tracker {

    data class UiState(
        val stepsToday: Int = 0,
        val rejectedToday: Int = 0,
        val pendingSteps: Int = 0,
        val inVehicle: Boolean = false,
        val running: Boolean = false,
        val lastSyncMs: Long = 0L,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val lock = Any()
    private var initialized = false
    private lateinit var appContext: Context
    private lateinit var store: StepStore
    lateinit var healthConnect: HealthConnectWriter
        private set

    var watchLink: WatchLink = NoopWatchLink
        set(value) {
            field = value
            value.onEvent = ::onWatchEvent
        }

    private val filter = StepFilter()

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            appContext = context.applicationContext
            store = StepStore(appContext)
            healthConnect = HealthConnectWriter(appContext)
            filter.onCommitted = { steps, start, end ->
                store.addCommitted(steps)
                healthConnect.enqueue(steps, start, end)
            }
            filter.onRejected = { steps -> store.addRejected(steps) }
            watchLink.onEvent = ::onWatchEvent
            MessageHub.onNewMessage = { chat ->
                watchLink.send(
                    WatchCommand.NewMessage(chat.id, chat.title, chat.lastText, MessageHub.quickReplies)
                )
            }
            initialized = true
        }
        publish()
    }

    fun store(): StepStore = store

    fun onTrackingStarted() {
        store.resetSensorBaseline()
        setRunning(true)
    }

    fun setRunning(running: Boolean) {
        _state.value = _state.value.copy(running = running)
    }

    fun onSensorTotal(total: Long, nowMs: Long) {
        synchronized(lock) {
            val delta = store.consumeSensorTotal(total)
            if (delta > 0) filter.onRawSteps(delta.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), nowMs)
        }
        publish()
    }

    /** [atMs] = وقت الحدث حسب Activity Recognition */
    fun onVehicle(entered: Boolean, atMs: Long) {
        val changed = synchronized(lock) {
            if (filter.inVehicle == entered) return@synchronized false
            if (entered) filter.onVehicleEnter(atMs) else filter.onVehicleExit()
            true
        }
        if (changed) {
            watchLink.send(if (entered) WatchCommand.PauseSteps else WatchCommand.ResumeSteps)
        }
        publish()
    }

    fun tick(nowMs: Long) {
        synchronized(lock) { filter.tick(nowMs) }
        publish()
    }

    suspend fun syncHealthConnect(): Boolean {
        val ok = healthConnect.flush()
        if (ok) {
            store.lastSyncMs = System.currentTimeMillis()
            publish()
        }
        return ok
    }

    private fun onWatchEvent(event: WatchEvent) {
        when (event) {
            WatchEvent.RejectCall -> CallController.endCall(appContext)
            is WatchEvent.ReplyMessage -> MessageHub.reply(appContext, event.chatId, event.text)
        }
    }

    private fun publish() {
        if (!initialized) return
        val pendingSteps: Int
        val inVehicle: Boolean
        synchronized(lock) {
            pendingSteps = filter.pendingSteps()
            inVehicle = filter.inVehicle
        }
        _state.value = _state.value.copy(
            stepsToday = store.committedToday(),
            rejectedToday = store.rejectedToday(),
            pendingSteps = pendingSteps,
            inVehicle = inVehicle,
            lastSyncMs = store.lastSyncMs,
        )
    }
}
