package com.blindassist.adapter.pico

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import com.blindassist.contracts.VoiceControlPort
import com.blindassist.contracts.VoiceListeningState
import com.blindassist.contracts.VoiceTriggerSource
import com.blindassist.contracts.VoiceUtteranceEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hands-free PICO / Android voice control adapter implementing [VoiceControlPort].
 *
 * Dual-trigger design:
 * 1. **Always-On Wake Word (`"澄明"` / `"你好澄明"` / `"Solclair"`)**:
 *    Arms automatically upon entering the app (`startAlwaysOnWakeListening`) and recycles Android's
 *    `SpeechRecognizer` (`zh-CN`) with gentle backoff on silence/no-match and self-echo filtering.
 * 2. **Instant Push-To-Talk (`triggerPushToTalk`)**:
 *    Triggered by PICO Controller `X / Y / A / B` buttons, Bluetooth headset hook, or the UI Liquid Glass
 *    voice droplet — cancels the passive wake cycle and opens an immediate zero-wake-word command capture.
 *
 * Degrades safely without crashing on headless emulators that lack a microphone or system `RecognitionService`.
 */
class AndroidSpeechVoiceControlAdapter(
    context: Context,
) : VoiceControlPort {

    companion object {
        private const val TAG = "BlindAssistVoice"
        private val SELF_ECHO_PHRASES = setOf(
            "在请说",
            "在，请说",
            "请说指令",
            "语音待命",
        )
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _listeningState = MutableStateFlow(VoiceListeningState.UNAVAILABLE)
    override val listeningState: StateFlow<VoiceListeningState> = _listeningState.asStateFlow()

    private val _utterances = MutableSharedFlow<VoiceUtteranceEvent>(extraBufferCapacity = 16)
    override val utterances: Flow<VoiceUtteranceEvent> = _utterances.asSharedFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var alwaysOnArmed: Boolean = false
    private var activeSource: VoiceTriggerSource = VoiceTriggerSource.WAKE_WORD
    private var isCurrentlyListening: Boolean = false
    private var released: Boolean = false

    private val restartRunnable = Runnable {
        if (!released && alwaysOnArmed && !isCurrentlyListening) {
            startRecognizerCycle(source = VoiceTriggerSource.WAKE_WORD)
        }
    }

    override fun startAlwaysOnWakeListening() {
        runOnMain {
            if (released) return@runOnMain
            alwaysOnArmed = true
            mainHandler.removeCallbacks(restartRunnable)
            if (!hasRecordAudioPermission()) {
                // Standby armed state; activates immediately once runtime permission dialog grants RECORD_AUDIO
                _listeningState.value = VoiceListeningState.WAKE_ARMED
                Log.i(TAG, "Voice wake-word standby armed (awaiting RECORD_AUDIO permission).")
                return@runOnMain
            }
            if (!isSpeechServiceAvailable()) {
                // Keep WAKE_ARMED standby so controller/UI/simulated transcripts remain operational on headless AVDs
                _listeningState.value = VoiceListeningState.WAKE_ARMED
                Log.i(TAG, "System RecognitionService unavailable on this device/AVD; keeping voice parser armed.")
                return@runOnMain
            }
            _listeningState.value = VoiceListeningState.WAKE_ARMED
            if (!isCurrentlyListening) {
                startRecognizerCycle(source = VoiceTriggerSource.WAKE_WORD)
            }
        }
    }

    override fun triggerPushToTalk(source: VoiceTriggerSource) {
        runOnMain {
            if (released) return@runOnMain
            mainHandler.removeCallbacks(restartRunnable)
            activeSource = source
            _listeningState.value = VoiceListeningState.PTT_ACTIVE
            if (!hasRecordAudioPermission() || !isSpeechServiceAvailable()) {
                Log.i(TAG, "PTT triggered ($source) on environment without live SpeechRecognizer; awaiting direct input.")
                mainHandler.postDelayed({
                    if (!released && _listeningState.value == VoiceListeningState.PTT_ACTIVE) {
                        _listeningState.value = if (alwaysOnArmed) {
                            VoiceListeningState.WAKE_ARMED
                        } else {
                            VoiceListeningState.UNAVAILABLE
                        }
                    }
                }, 6_500L)
                return@runOnMain
            }
            runCatching { speechRecognizer?.cancel() }
            isCurrentlyListening = false
            startRecognizerCycle(source = source)
        }
    }

    /** Re-checks permission after runtime grant dialog returns and starts continuous wake recognition. */
    fun notifyPermissionChanged() {
        runOnMain {
            if (!released && alwaysOnArmed && !isCurrentlyListening) {
                startAlwaysOnWakeListening()
            }
        }
    }

    override fun stopListening() {
        runOnMain {
            alwaysOnArmed = false
            isCurrentlyListening = false
            mainHandler.removeCallbacks(restartRunnable)
            runCatching { speechRecognizer?.cancel() }
            _listeningState.value = VoiceListeningState.UNAVAILABLE
        }
    }

    fun release() {
        runOnMain {
            released = true
            alwaysOnArmed = false
            isCurrentlyListening = false
            mainHandler.removeCallbacks(restartRunnable)
            destroyRecognizerOnMain()
            _listeningState.value = VoiceListeningState.UNAVAILABLE
        }
    }

    private fun startRecognizerCycle(source: VoiceTriggerSource) {
        if (released || !hasRecordAudioPermission() || !isSpeechServiceAvailable()) return
        val recognizer = ensureRecognizerOnMain() ?: return
        activeSource = source
        _listeningState.value = if (source == VoiceTriggerSource.WAKE_WORD) {
            VoiceListeningState.WAKE_ARMED
        } else {
            VoiceListeningState.PTT_ACTIVE
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            if (source != VoiceTriggerSource.WAKE_WORD) {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
            }
        }
        runCatching {
            isCurrentlyListening = true
            recognizer.startListening(intent)
        }.onFailure { err ->
            isCurrentlyListening = false
            Log.w(TAG, "SpeechRecognizer.startListening failed: ${err.message}")
            scheduleNextWakeCycle(delayMs = 1800L)
        }
    }

    private fun ensureRecognizerOnMain(): SpeechRecognizer? {
        speechRecognizer?.let { return it }
        return runCatching {
            SpeechRecognizer.createSpeechRecognizer(appContext).also { sr ->
                sr.setRecognitionListener(listener)
                speechRecognizer = sr
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to create SpeechRecognizer: ${err.message}")
        }.getOrNull()
    }

    private fun destroyRecognizerOnMain() {
        runCatching {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            isCurrentlyListening = false
        }

        override fun onError(error: Int) {
            isCurrentlyListening = false
            val finishedSource = activeSource
            activeSource = VoiceTriggerSource.WAKE_WORD
            if (released || !alwaysOnArmed) {
                _listeningState.value = VoiceListeningState.UNAVAILABLE
                return
            }
            _listeningState.value = VoiceListeningState.WAKE_ARMED
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    scheduleNextWakeCycle(delayMs = if (finishedSource != VoiceTriggerSource.WAKE_WORD) 380L else 720L)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    runCatching { speechRecognizer?.cancel() }
                    scheduleNextWakeCycle(delayMs = 1800L)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    Log.w(TAG, "SpeechRecognizer reported insufficient RECORD_AUDIO permission; pausing loop.")
                }
                else -> {
                    destroyRecognizerOnMain()
                    scheduleNextWakeCycle(delayMs = 1700L)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            isCurrentlyListening = false
            val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
            val best = matches.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            val conf = scores?.firstOrNull()?.takeIf { it >= 0f } ?: 0.9f
            val finishedSource = activeSource
            activeSource = VoiceTriggerSource.WAKE_WORD

            if (best.isNotEmpty() && !isSelfEcho(best)) {
                Log.i(TAG, "[VOICE $finishedSource] transcript=\"$best\" conf=$conf")
                _utterances.tryEmit(
                    VoiceUtteranceEvent(
                        transcript = best,
                        source = finishedSource,
                        isFinal = true,
                        timestampMs = System.currentTimeMillis(),
                    ),
                )
            }
            if (!released && alwaysOnArmed) {
                _listeningState.value = VoiceListeningState.WAKE_ARMED
                scheduleNextWakeCycle(delayMs = 360L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun scheduleNextWakeCycle(delayMs: Long) {
        if (released || !alwaysOnArmed) return
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun isSelfEcho(raw: String): Boolean {
        val compact = raw.replace(Regex("[\\s，。！？,.!?]"), "")
        return compact in SELF_ECHO_PHRASES
    }

    private fun hasRecordAudioPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun isSpeechServiceAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
