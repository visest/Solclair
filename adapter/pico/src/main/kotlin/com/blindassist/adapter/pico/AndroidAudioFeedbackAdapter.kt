package com.blindassist.adapter.pico

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.util.Log
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.RiskLevel
import java.util.Locale

/**
 * Android/PICO audio & TTS output adapter implementing [FeedbackOutputPort].
 * - Provides urgent earcon beeps via [ToneGenerator] (gracefully degrades if emulator lacks audio device).
 * - Provides Chinese voice announcements via Android [TextToSpeech] with preemption support.
 * - Future upgrade path: attach PICO `ObjectAudioComponent` to 3D hazard entities for HRTF directional cues.
 */
class AndroidAudioFeedbackAdapter(
    context: Context,
) : FeedbackOutputPort {

    companion object {
        private const val TAG = "BlindAssistAudio"
    }

    @Volatile
    private var ttsReady = false

    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null

    init {
        runCatching {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        }.onFailure {
            Log.w(TAG, "ToneGenerator unavailable in current environment: ${it.message}")
        }

        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.language = Locale.US
                    }
                    tts?.setSpeechRate(1.15f)
                    ttsReady = true
                    Log.i(TAG, "Android TextToSpeech initialized.")
                } else {
                    Log.w(TAG, "TextToSpeech init failed with status=$status (emulator may lack TTS engine).")
                }
            }
        }.onFailure {
            Log.w(TAG, "TextToSpeech setup error: ${it.message}")
        }
    }

    override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) {
        Log.i(
            TAG,
            "[BEEP] risk=${event.risk} dist=${"%.2f".format(event.distanceM)}m pos=(${event.worldPosition.x}, ${event.worldPosition.z})",
        )
        runCatching {
            val tone = when (event.risk) {
                RiskLevel.CRITICAL -> ToneGenerator.TONE_PROP_BEEP2
                RiskLevel.WARN -> ToneGenerator.TONE_PROP_BEEP
                else -> ToneGenerator.TONE_PROP_ACK
            }
            val durationMs = if (event.risk == RiskLevel.CRITICAL) 180 else 110
            toneGenerator?.startTone(tone, durationMs)
        }
    }

    override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
        Log.i(TAG, "[TTS priority=${event.priority} interrupt=$interruptCurrent] ${event.text}")
        if (!ttsReady) return
        runCatching {
            val mode = if (interruptCurrent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            tts?.speak(event.text, mode, null, event.id)
        }
    }

    override fun stopSpeech() {
        runCatching { tts?.stop() }
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }
}
