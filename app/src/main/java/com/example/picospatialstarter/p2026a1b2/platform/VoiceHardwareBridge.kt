package com.example.picospatialstarter.p2026a1b2.platform

import android.os.SystemClock
import android.view.KeyEvent
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Deduplicated hardware bridge for PICO controller A/X voice Push-To-Talk and B/Y accessible
 * control menu navigation across `KeyEvent` and `ControllerTrackingProvider`.
 */
object VoiceHardwareBridge {
    const val MICROPHONE_REQUEST = 2027

    data class Request(val query: String?, val elapsedMs: Long, val microphoneDenied: Boolean = false) {
        override fun toString() = "VoiceRequest(hasQuery=${query != null})"
    }

    sealed interface MenuEvent {
        data object Toggle : MenuEvent
        data class Move(val delta: Int) : MenuEvent
        data class AdjustValue(val delta: Int) : MenuEvent
        data object Confirm : MenuEvent
    }

    @Volatile
    var menuCaptureActive: Boolean = false

    private var lastPttMs: Long = -1_000L
    private var lastMenuToggleMs: Long = -1_000L
    private var lastMenuMoveMs: Long = -1_000L
    private var lastMenuAdjustMs: Long = -1_000L
    private var lastMenuConfirmMs: Long = -1_000L

    private val pending = Channel<Request>(1, BufferOverflow.DROP_OLDEST)
    val requests = pending.receiveAsFlow()

    private val menuChannel = Channel<MenuEvent>(4, BufferOverflow.DROP_OLDEST)
    val menuEvents = menuChannel.receiveAsFlow()

    @Synchronized
    fun emitHardwarePtt() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPttMs < 220L) return
        lastPttMs = now
        send(null, now)
    }

    fun microphoneDenied() = send(null, SystemClock.elapsedRealtime(), microphoneDenied = true)

    fun submitQuery(query: String) = send(query.trim().take(160), SystemClock.elapsedRealtime())

    @Synchronized
    fun emitMenuToggle() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMenuToggleMs < 220L) return
        lastMenuToggleMs = now
        menuChannel.trySend(MenuEvent.Toggle)
    }

    @Synchronized
    fun emitMenuMove(delta: Int) {
        if (delta == 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastMenuMoveMs < 140L) return
        lastMenuMoveMs = now
        menuChannel.trySend(MenuEvent.Move(if (delta > 0) 1 else -1))
    }

    @Synchronized
    fun emitMenuAdjust(delta: Int) {
        if (delta == 0) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastMenuAdjustMs < 140L) return
        lastMenuAdjustMs = now
        menuChannel.trySend(MenuEvent.AdjustValue(if (delta > 0) 1 else -1))
    }

    @Synchronized
    fun emitMenuConfirm() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastMenuConfirmMs < 220L) return
        lastMenuConfirmMs = now
        menuChannel.trySend(MenuEvent.Confirm)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return false
        return when (event.keyCode) {
            KeyEvent.KEYCODE_VOICE_ASSIST,
            KeyEvent.KEYCODE_HEADSETHOOK,
            KeyEvent.KEYCODE_MEDIA_RECORD,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_A,
            -> {
                emitHardwarePtt()
                true
            }
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_MENU,
            -> {
                emitMenuToggle()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> if (menuCaptureActive) {
                emitMenuMove(-1)
                true
            } else false
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (menuCaptureActive) {
                emitMenuMove(1)
                true
            } else false
            KeyEvent.KEYCODE_DPAD_UP -> if (menuCaptureActive) {
                emitMenuAdjust(1)
                true
            } else false
            KeyEvent.KEYCODE_DPAD_DOWN -> if (menuCaptureActive) {
                emitMenuAdjust(-1)
                true
            } else false
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L1,
            -> if (menuCaptureActive) {
                emitMenuConfirm()
                true
            } else false
            else -> false
        }
    }

    private fun send(query: String?, now: Long, microphoneDenied: Boolean = false) {
        pending.trySend(Request(query, now, microphoneDenied))
    }
}
