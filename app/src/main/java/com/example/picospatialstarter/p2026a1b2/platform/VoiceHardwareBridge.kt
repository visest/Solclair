package com.example.picospatialstarter.p2026a1b2.platform

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * In-process bridge forwarding hardware controller / headset Push-To-Talk key events from
 * [LaunchActivity] directly into the active SpatialUI session.
 */
object VoiceHardwareBridge {
    private val _pttEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val pttEvents: SharedFlow<Unit> = _pttEvents.asSharedFlow()

    fun emitHardwarePtt() {
        _pttEvents.tryEmit(Unit)
    }
}
