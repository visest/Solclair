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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** The system owns the wake word. Each explicit request opens one bounded recognition session. */
class AndroidSpeechVoiceControlAdapter(
    context: Context,
    private val showAssistant: () -> Boolean = { false },
    private val requestMicrophone: () -> Unit = {},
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

    override val isSpeechRecognitionAvailable: Boolean
        get() = isSpeechServiceAvailable()

    /** The endpointer is ready. A request to start listening can still fail before this callback. */
    var onSpeechReady: (() -> Unit)? = null

    private var speechRecognizer: SpeechRecognizer? = null
    private var generation = 0L
    private var released = false
    private val timeout = Runnable { finish(unavailable = false, notifyEmpty = true) }
    private var activeSource = VoiceTriggerSource.CONTROLLER_PTT

    override fun startAlwaysOnWakeListening() = runOnMain {
        if (!released) _listeningState.value = VoiceListeningState.WAKE_ARMED
    }

    override suspend fun requestSystemAssistant(): Boolean = withContext(Dispatchers.Main.immediate) {
        if (released || speechRecognizer != null) return@withContext false
        try {
            showAssistant()
        } catch (_: RuntimeException) {
            false
        }
    }

    override fun prepareMicrophone(): Boolean {
        if (released) return false
        if (hasRecordAudioPermission()) return true
        runOnMain { if (!released) requestMicrophone() }
        return false
    }

    override fun triggerPushToTalk(source: VoiceTriggerSource) = runOnMain {
        if (released) return@runOnMain
        finish(unavailable = false)
        activeSource = source
        if (!hasRecordAudioPermission() || !isSpeechServiceAvailable()) {
            _listeningState.value = VoiceListeningState.UNAVAILABLE
            return@runOnMain
        }
        val session = generation
        _listeningState.value = VoiceListeningState.PTT_ACTIVE
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
            speechRecognizer = recognizer
            recognizer.setRecognitionListener(listener(session))
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            }
            mainHandler.postDelayed(timeout, 8_500L)
            recognizer.startListening(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Speech session unavailable: ${e.javaClass.simpleName}")
            finish(unavailable = true)
        }
    }

    fun notifyPermissionChanged() = runOnMain {
        if (released) return@runOnMain
        if (!hasRecordAudioPermission()) finish(unavailable = true)
        else if (speechRecognizer == null) _listeningState.value = VoiceListeningState.WAKE_ARMED
    }

    override fun stopListening() = runOnMain { finish(unavailable = true) }

    fun release() = runOnMain {
        released = true
        onSpeechReady = null
        finish(unavailable = true)
    }

    private fun finish(unavailable: Boolean, notifyEmpty: Boolean = false) {
        generation++
        mainHandler.removeCallbacks(timeout)
        val recognizer = speechRecognizer
        speechRecognizer = null
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        _listeningState.value = if (unavailable) VoiceListeningState.UNAVAILABLE else VoiceListeningState.WAKE_ARMED
        if (notifyEmpty && !released) _utterances.tryEmit(VoiceUtteranceEvent("", activeSource))
    }

    private fun listener(session: Long) = object : RecognitionListener {
        private var signalled = false

        override fun onReadyForSpeech(params: Bundle?) {
            if (session != generation || released || signalled) return
            signalled = true
            onSpeechReady?.invoke()
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            if (released || session != generation) return
            val unavailable = error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            finish(unavailable, notifyEmpty = !unavailable)
        }

        override fun onResults(results: Bundle?) {
            if (released || session != generation) return
            val best = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() && !isSelfEcho(it) }?.trim().orEmpty()
            val source = activeSource
            finish(unavailable = false)
            _utterances.tryEmit(VoiceUtteranceEvent(best, source, timestampMs = System.currentTimeMillis()))
        }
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
