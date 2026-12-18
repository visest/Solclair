package com.example.picospatialstarter.p2026a1b2.platform

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {

    private val stageBackMenuCallback: OnBackInvokedCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            OnBackInvokedCallback { VoiceHardwareBridge.emitMenuToggle() }
        } else null

    override fun onCreate(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) normalizeSystemVoiceIntent(intent)
        super.onCreate(savedInstanceState)
        val cb = stageBackMenuCallback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cb != null) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                cb,
            )
        }
    }

    override fun onDestroy() {
        val cb = stageBackMenuCallback
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cb != null) {
            runCatching { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(cb) }
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        normalizeSystemVoiceIntent(intent)
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != VoiceHardwareBridge.MICROPHONE_REQUEST) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            VoiceHardwareBridge.emitHardwarePtt()
        } else VoiceHardwareBridge.microphoneDenied()
    }

    private fun normalizeSystemVoiceIntent(intent: Intent?) {
        if (intent == null) return
        val menuAction = intent.getStringExtra("blind_assist_menu")?.trim()?.lowercase()
        if (!menuAction.isNullOrEmpty()) {
            when (menuAction) {
                "toggle" -> VoiceHardwareBridge.emitMenuToggle()
                "left", "prev" -> VoiceHardwareBridge.emitMenuMove(-1)
                "right", "next" -> VoiceHardwareBridge.emitMenuMove(1)
                "up", "inc", "plus" -> VoiceHardwareBridge.emitMenuAdjust(1)
                "down", "dec", "minus" -> VoiceHardwareBridge.emitMenuAdjust(-1)
                "confirm", "select" -> VoiceHardwareBridge.emitMenuConfirm()
            }
            intent.removeExtra("blind_assist_menu")
        }
        val action = intent.action.orEmpty()
        val assistant = action == Intent.ACTION_VOICE_COMMAND || action == Intent.ACTION_ASSIST
        val query = if (assistant) {
            intent.getStringExtra(SearchManager.QUERY) ?: intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra("blind_assist_voice")
        } else intent.getStringExtra("blind_assist_voice")
        when {
            !query.isNullOrBlank() -> VoiceHardwareBridge.submitQuery(query)
            assistant -> VoiceHardwareBridge.emitHardwarePtt()
        }
        intent.removeExtra("blind_assist_voice")
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (VoiceHardwareBridge.handleKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }
}
