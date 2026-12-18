package com.blindassist.adapter.pico

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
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
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Android/PICO spatial audio, controller haptic bridge, and TTS output adapter implementing [FeedbackOutputPort].
 * - 3D Spatial Radar Beeps: Uses PICO [ObjectAudioComponent] (`DistanceAttenuationMode.INVERSE_SQUARED`)
 *   on [audioBeaconEntity] with 4 distance-quantized warm harmonic tones (440 / 587 / 784 / 1046 Hz, plus
 *   speech-ducked variants), falling back to synthesized [AudioTrack] / [ToneGenerator] on headless emulators.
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
        private val PITCH_TIERS = intArrayOf(440, 587, 784, 1046)

        private fun nearestPitchTier(pitchHz: Int): Int =
            PITCH_TIERS.minByOrNull { abs(it - pitchHz) } ?: 587
    }

    private data class ToneKey(val tierHz: Int, val ducked: Boolean)

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val fallbackToneExecutor = Executors.newSingleThreadExecutor()

    /** Mount into `SpatialView` so 3D positional radar cues emanate from exact hazard coordinates. */
    val audioBeaconEntity: Entity = Entity()

    @Volatile
    var hapticHandler: ((FeedbackEvent.HapticPulse) -> Unit)? = null

    @Volatile
    private var ttsReady = false

    /** Set when no usable Chinese voice exists, so callers can fall back to earcons and say so. */
    @Volatile
    private var speechFailed = false

    override val speechAvailable: Boolean
        get() = !speechFailed

    @Volatile
    private var spatialAudioReady = false

    private var tts: TextToSpeech? = null
    private var toneGenerator: ToneGenerator? = null
    private val spatialToneResources = mutableMapOf<ToneKey, AudioResource>()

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
                        speechFailed = true
                        Log.w(TAG, "No Chinese TextToSpeech voice; spoken prompts fall back to earcons.")
                    }
                    ttsReady = true
                    Log.i(TAG, "Android TextToSpeech initialized.")
                } else {
                    speechFailed = true
                    Log.w(TAG, "TextToSpeech init failed with status=$status (emulator may lack TTS engine).")
                }
            }
        }.onFailure {
            speechFailed = true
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
                        reverbVolume = 0.18f,
                    ),
                )
                for (tierHz in PITCH_TIERS) {
                    val doublePip = tierHz >= 1000
                    val durMs = if (doublePip) 150 else 105
                    for (ducked in listOf(false, true)) {
                        val ampScale = if (ducked) 0.35 else 1.0
                        val suffix = if (ducked) "${tierHz}_duck" else "${tierHz}_full"
                        val wavFile = File(appContext.cacheDir, "blind_assist_radar_$suffix.wav")
                        writeWarmHarmonicWav(wavFile, tierHz.toDouble(), durMs, doublePip, ampScale)
                        spatialToneResources[ToneKey(tierHz, ducked)] = AudioResource.load(
                            "blind_assist_$suffix",
                            Uri.fromFile(wavFile),
                            appContext,
                        )
                    }
                }
                spatialAudioReady = true
                Log.i(TAG, "PICO 3D ObjectAudioComponent 4-tier harmonic beacon initialized.")
            }.onFailure { err ->
                Log.w(TAG, "PICO 3D ObjectAudioComponent unavailable, using PCM AudioTrack fallback: ${err.message}")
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
        val tierHz = nearestPitchTier(event.pitchHz)
        val ducked = event.gain < 0.65f
        Log.i(
            TAG,
            "[BEEP] risk=${event.risk} dist=${"%.1f".format(event.distanceM)}m pitch=${event.pitchHz}Hz double=${event.doublePulse} gain=${"%.2f".format(event.gain)}",
        )
        var playedSpatial = false
        if (spatialAudioReady) {
            runOnMain {
                runCatching {
                    audioBeaconEntity.components[TransformComponent::class.java]?.setPosition(
                        Vector3(event.worldPosition.x, event.worldPosition.y, event.worldPosition.z),
                    )
                    val res = spatialToneResources[ToneKey(tierHz, ducked)]
                        ?: spatialToneResources[ToneKey(tierHz, false)]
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

        if (!playedSpatial) {
            fallbackToneExecutor.execute {
                val playedPcm = runCatching {
                    playFallbackHarmonicTrack(
                        freqHz = event.pitchHz.toDouble(),
                        durationMs = event.durationMs,
                        doublePulse = event.doublePulse,
                        gain = event.gain.toDouble(),
                    )
                }.isSuccess
                if (!playedPcm) {
                    runCatching {
                        val tone = when (event.risk) {
                            RiskLevel.CRITICAL -> ToneGenerator.TONE_PROP_BEEP2
                            RiskLevel.WARN -> ToneGenerator.TONE_PROP_BEEP
                            else -> ToneGenerator.TONE_PROP_ACK
                        }
                        toneGenerator?.startTone(tone, event.durationMs)
                    }
                }
            }
        }
    }

    /** A short nonverbal cue, separate from spatial hazard pitches and TTS. */
    fun signalMicrophoneReady() {
        runCatching { toneGenerator?.startTone(ToneGenerator.TONE_PROP_PROMPT, 75) }
    }

    override fun speak(event: FeedbackEvent.VoiceAnnouncement, interruptCurrent: Boolean) {
        Log.i(TAG, "[TTS priority=${event.priority} interrupt=$interruptCurrent chars=${event.text.length}]")
        if (!ttsReady) return
        runCatching {
            val mode = if (interruptCurrent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val words = if (event.requestId != null) spokenIdentifier(event.text) else event.text
            tts?.setSpeechRate(event.speechRatePercent / 100f)
            tts?.speak(words, mode, null, event.id)
        }
    }

    override fun stopSpeech() {
        runCatching { tts?.stop() }
    }

    fun release() {
        hapticHandler = null
        runOnMain {
            for (res in spatialToneResources.values) {
                runCatching { res.close() }
            }
            spatialToneResources.clear()
            spatialAudioReady = false
            runCatching { audioBeaconEntity.destroy() }
        }
        runCatching { fallbackToneExecutor.shutdownNow() }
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

    private fun synthesizeWarmHarmonicPcm(
        baseFreqHz: Double,
        durationMs: Int,
        doublePulse: Boolean,
        amplitudeScale: Double,
    ): ShortArray {
        val sampleCount = ((SAMPLE_RATE * durationMs) / 1000).coerceAtLeast(64)
        val samples = ShortArray(sampleCount)
        val attackSamples = (SAMPLE_RATE * 0.008).toInt().coerceAtLeast(1)
        val releaseSamples = (SAMPLE_RATE * 0.010).toInt().coerceAtLeast(1)
        var phase = 0.0

        for (i in 0 until sampleCount) {
            val norm = i.toDouble() / sampleCount
            val (localProgress, localCount, localIdx, freqMul) = if (!doublePulse) {
                Quad(norm, sampleCount, i, 1.0)
            } else if (norm < 0.44) {
                val subCount = (sampleCount * 0.44).toInt().coerceAtLeast(1)
                Quad(i.toDouble() / subCount, subCount, i, 1.0)
            } else if (norm < 0.56) {
                samples[i] = 0
                continue
            } else {
                val startIdx = (sampleCount * 0.56).toInt()
                val subCount = (sampleCount - startIdx).coerceAtLeast(1)
                val subIdx = (i - startIdx).coerceAtLeast(0)
                Quad(subIdx.toDouble() / subCount, subCount, subIdx, 1.035)
            }

            val freq = baseFreqHz * freqMul
            phase += (2.0 * PI * freq) / SAMPLE_RATE
            val attack = if (localIdx < attackSamples) localIdx.toDouble() / attackSamples else 1.0
            val release = if (localIdx > localCount - releaseSamples) {
                (localCount - localIdx).toDouble() / releaseSamples
            } else 1.0
            val decay = exp(-2.4 * localProgress)
            val env = (attack * release * decay).coerceIn(0.0, 1.0)
            // Warm marimba-like harmonic blend (improves 3D HRTF front/back localization without shrillness)
            val wave = (sin(phase) + 0.26 * sin(2.0 * phase) + 0.09 * sin(3.0 * phase)) / 1.35
            val pcm = (wave * env * amplitudeScale.coerceIn(0.05, 1.0) * 23_000.0)
                .toInt().coerceIn(-32767, 32767).toShort()
            samples[i] = pcm
        }
        return samples
    }

    private data class Quad(
        val progress: Double,
        val count: Int,
        val index: Int,
        val freqMul: Double,
    )

    private fun writeWarmHarmonicWav(
        targetFile: File,
        baseFreqHz: Double,
        durationMs: Int,
        doublePulse: Boolean,
        amplitudeScale: Double,
    ) {
        val pcmSamples = synthesizeWarmHarmonicPcm(baseFreqHz, durationMs, doublePulse, amplitudeScale)
        val pcmBytes = pcmSamples.size * 2
        val buffer = ByteBuffer.allocate(44 + pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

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
        for (sample in pcmSamples) {
            buffer.putShort(sample)
        }
        targetFile.outputStream().use { it.write(buffer.array()) }
    }

    private fun playFallbackHarmonicTrack(
        freqHz: Double,
        durationMs: Int,
        doublePulse: Boolean,
        gain: Double,
    ) {
        val pcm = synthesizeWarmHarmonicPcm(freqHz, durationMs, doublePulse, gain)
        val byteSize = pcm.size * 2
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(byteSize.coerceAtLeast(1024))
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((durationMs + 35).toLong())
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
