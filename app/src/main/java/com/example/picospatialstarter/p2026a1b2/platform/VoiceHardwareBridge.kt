package com.example.picospatialstarter.p2026a1b2.platform

import android.os.SystemClock
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

/** A cold-start voice intent may precede the SpatialUI collector. Deliver it once and expire promptly. */
object VoiceHardwareBridge {
    const val MICROPHONE_REQUEST = 2027

    data class Request(val query: String?, val elapsedMs: Long, val microphoneDenied: Boolean = false) {
        override fun toString() = "VoiceRequest(hasQuery=${query != null})"
    }

    private val pending = Channel<Request>(1, BufferOverflow.DROP_OLDEST)
    val requests = pending.receiveAsFlow()

    fun emitHardwarePtt() = send(null)
    fun microphoneDenied() = send(null, microphoneDenied = true)
    fun submitQuery(query: String) = send(query.trim().take(160))

    private fun send(query: String?, microphoneDenied: Boolean = false) {
        pending.trySend(Request(query, SystemClock.elapsedRealtime(), microphoneDenied))
    }
}
