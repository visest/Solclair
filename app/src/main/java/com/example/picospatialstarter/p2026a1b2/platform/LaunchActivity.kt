package com.example.picospatialstarter.p2026a1b2.platform

import android.annotation.SuppressLint
import android.view.KeyEvent
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOICE_ASSIST,
                KeyEvent.KEYCODE_HEADSETHOOK,
                KeyEvent.KEYCODE_MEDIA_RECORD,
                KeyEvent.KEYCODE_SEARCH,
                KeyEvent.KEYCODE_BUTTON_X,
                KeyEvent.KEYCODE_BUTTON_Y,
                KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_B,
                -> {
                    VoiceHardwareBridge.emitHardwarePtt()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
