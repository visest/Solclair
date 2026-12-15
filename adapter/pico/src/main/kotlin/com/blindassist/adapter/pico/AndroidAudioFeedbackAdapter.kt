package com.blindassist.adapter.pico

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import com.blindassist.contracts.FeedbackEvent
import com.blindassist.contracts.FeedbackOutputPort
import com.blindassist.contracts.RiskLevel
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ObjectAudioComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.audio.Directivity
import com.pico.spatial.core.ecs.audio.DistanceAttenuationMode
import com.pico.spatial.core.ecs.resource.AudioResource
import com.pico.spatial.core.math.Vector3
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

/**
 * Android/PICO spatial audio, controller haptic bridge, and TTS output adapter implementing [FeedbackOutputPort].
 * - 3D Spatial Radar Beeps: Uses PICO [ObjectAudioComponent] (`DistanceAttenuationMode.INVERSE_SQUARED`)
 *   on [audioBeaconEntity] with procedurally synthesized 16-bit PCM WAV cues, falling back gracefully
 *   to [ToneGenerator] if spatial audio playback is unavailable on a headless emulator.
 * - Directional Controller Haptics: Marshals [FeedbackEvent.HapticPulse] onto the main thread for
 *   Compose `LocalHandControllerHaptic` execution.
 * - Chinese Voice Announcements: Uses Android [TextToSpeech] with CRITICAL preemption (`QUEUE_FLUSH`).
 */
class AndroidAudioFeedbackAdapter(
    context: Context,
) : FeedbackOutputPort {

    companion object {
        private const val TAG = "BlindAssistAudio"
        private const val SAMPLE_RATE = 24_000
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Mount into `SpatialView` so 3D positional radar cues emanate from exact hazard coordinates. */
    val audioBeaconEntity: Entity = Entity()

    @Volatile
    var hapticHandler: ((FeedbackEvent.HapticPulse) -> Unit)? = null

    @Volatile
    private var ttsReady = false

    @Volatile
    private var spatialAudioReady = false

    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null
    private var warnAudioResource: AudioResource? = null
    private var criticalAudioResource: AudioResource? = null

    private val warnWavFile: File by lazy {
        File(appContext.cacheDir, "blind_assist_radar_warn.wav").also { file ->
            writeToneWav(file, freqStartHz = 620.0, freqEndHz = 660.0, durationMs = 110)
        }
    }

    private val criticalWavFile: File by lazy {
        File(appContext.cacheDir, "blind_assist_radar_critical.wav").also { file ->
            writeToneWav(file, freqStartHz = 960.0, freqEndHz = 1280.0, durationMs = 170)
        }
    }

    init {
        runCatching {
            toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        }.onFailure {
            Log.w(TAG, "ToneGenerator unavailable in current environment: ${it.message}")
        }

        runCatching {
            tts = TextToSpeech(appContext) { status ->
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

    /**
     * Initializes PICO 3D [ObjectAudioComponent] once [audioBeaconEntity] is mounted in `SpatialView`.
     */
    fun attachSpatialAudioBeacon() {
        runOnMain {
            if (spatialAudioReady) return@runOnMain
            runCatching {
                audioBeaconEntity.components.set(
                    ObjectAudioComponent(
                        volume = 1.0f,
                        directivity = Directivity(pattern = 0.0f, sharpness = 1.0f),
                        distanceAttenuationMode = DistanceAttenuationMode.INVERSE_SQUARED,
                        reverbVolume = 0.2f,
                    ),
                )
                warnAudioResource = AudioResource.load(
                    "blind_assist_warn",
                    Uri.fromFile(warnWavFile),
                    appContext,
                )
                criticalAudioResource = AudioResource.load(
                    "blind_assist_critical",
                    Uri.fromFile(criticalWavFile),
                    appContext,
                )
                spatialAudioReady = true
                Log.i(TAG, "PICO 3D ObjectAudioComponent beacon initialized.")
            }.onFailure { err ->
                Log.w(TAG, "PICO 3D ObjectAudioComponent unavailable, using ToneGenerator fallback: ${err.message}")
            }
        }
    }

    override fun triggerHaptic(event: FeedbackEvent.HapticPulse) {
        Log.i(
            TAG,
            "[HAPTIC] target=${event.target} level=${event.level} freq=${event.frequencyHz}Hz dur=${event.durationMs}ms (${event.patternLabel})",
        )
        runOnMain {
            runCatching { hapticHandler?.invoke(event) }
                .onFailure { Log.w(TAG, "Controller haptic dispatch skipped: ${it.message}") }
        }
    }

    override fun playSpatialBeep(event: FeedbackEvent.SpatialBeep) {
        Log.i(
            TAG,
            "[BEEP] risk=${event.risk} dist=${"%.1f".format(event.distanceM)}m",
        )
        var playedSpatial = false
        if (spatialAudioReady) {
            runOnMain {
                runCatching {
                    audioBeaconEntity.components[TransformComponent::class.java]?.setPosition(
                        Vector3(event.worldPosition.x, event.worldPosition.y, event.worldPosition.z),
                    )
                    val res = if (event.risk == RiskLevel.CRITICAL) criticalAudioResource else warnAudioResource
                    if (res != null) {
                        val player = audioBeaconEntity.playAudio(res)
                        player.play()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Spatial ObjectAudio playback error: ${err.message}")
                }
            }
            playedSpatial = true
        }

        // Keep fallback ToneGenerator active when spatial audio is not ready or running on headless emulator
        if (!playedSpatial) {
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
    }

    override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
        Log.i(TAG, "[TTS priority=${event.priority} interrupt=$interruptCurrent chars=${event.text.length}]")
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
        hapticHandler = null
        runOnMain {
            runCatching { warnAudioResource?.close() }
            runCatching { criticalAudioResource?.close() }
            warnAudioResource = null
            criticalAudioResource = null
            spatialAudioReady = false
            runCatching { audioBeaconEntity.destroy() }
        }
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun writeToneWav(
        targetFile: File,
        freqStartHz: Double,
        freqEndHz: Double,
        durationMs: Int,
    ) {
        val sampleCount = (SAMPLE_RATE * durationMs) / 1000
        val pcmBytes = sampleCount * 2
        val buffer = ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

        // RIFF WAVE header (16-bit mono PCM)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + pcmBytes)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16)
        buffer.putShort(1) // PCM
        buffer.putShort(1) // Mono
        buffer.putInt(SAMPLE_RATE)
        buffer.putInt(SAMPLE_RATE * 2)
        buffer.putShort(2)
        buffer.putShort(16)
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(pcmBytes)

        var phase = 0.0
        val fadeSamples = (SAMPLE_RATE * 0.012).toInt().coerceAtLeast(1)
        for (i in 0 until sampleCount) {
            val progress = i.toDouble() / sampleCount.coerceAtLeast(1)
            val freq = freqStartHz + (freqEndHz - freqStartHz) * progress
            phase += (2.0 * PI * freq) / SAMPLE_RATE
            val envelope = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > sampleCount - fadeSamples -> (sampleCount - i).toDouble() / fadeSamples
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val sample = (sin(phase) * envelope * 22_000.0).toInt().coerceIn(-32767, 32767).toShort()
            buffer.putShort(sample)
        }

        targetFile.outputStream().use { it.write(buffer.array()) }
    }
}
