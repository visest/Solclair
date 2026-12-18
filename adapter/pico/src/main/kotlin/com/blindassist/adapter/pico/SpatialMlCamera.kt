package com.blindassist.adapter.pico

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.Stamp
import com.pico.spatial.ml.readback.readbackContentSuspend
import com.pico.spatial.ml.securemr.GlobalTensor
import com.pico.spatial.ml.securemr.Pipeline
import com.pico.spatial.ml.securemr.SpatialMLInstance
import com.pico.spatial.ml.securemr.SpatialMLSession
import com.pico.spatial.ml.securemr.Tensor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.*

/**
 * One permission-bound PICO rectified-eye provider. The service owns VST and color
 * conversion. The app owns only a short-lived snapshot for local ML Kit / display.
 * No texture export, file, telemetry payload or debug permission path.
 */
internal class SpatialMlCamera(
    context: Context,
    private val scope: CoroutineScope,
    private val poses: PoseHistory,
    private val epoch: () -> Long,
    private val permitted: () -> Boolean,
) {
    private val app = context.applicationContext
    private var worker: Job? = null
    private var generation = 0L
    private var lastFresh = 0L
    private var exposure: Exposure? = null
    private var fallback = false
    private var denied = false
    private var unregisteredAt: Long? = null

    @Synchronized fun stop() {
        generation++
        worker?.cancel()
        worker = null
        unregisteredAt = null
        exposure = null
        fallback = false
        denied = false
    }

    @Synchronized fun useCamera2() = fallback && !denied

    @Synchronized fun awaitingPose(now: Long): Boolean =
        !denied && !fallback && unregisteredAt?.let { now - it in 0L..400_000_000L } == true

    @Synchronized fun poll(now: Long): Exposure? {
        if (denied || fallback) return null
        if (worker == null) {
            lastFresh = now
            val token = ++generation
            worker = scope.launch {
                try {
                    collect(token)
                } catch (e: CancellationException) {
                    if (isActive) unavailable(token, e)
                } catch (e: Exception) {
                    unavailable(token, e)
                } catch (e: LinkageError) {
                    unavailable(token, e)
                }
            }
        } else if (now - lastFresh > 6_000_000_000L) {
            // A stalled service must not leave an old result on screen.
            stop()
            fallback = true
        }
        return exposure?.takeIf {
            it.pixels.stamp.worldEpoch == epoch() && now - it.pixels.stamp.timeNs in 0L..480_000_000L
        }
    }

    @Synchronized private fun unavailable(token: Long, error: Throwable) {
        if (token != generation) return
        exposure = null
        denied = error is SecurityException || !permitted()
        fallback = !denied
        Log.w("SolclairVST", "SpatialML capture unavailable: ${error.javaClass.simpleName}")
    }

    @Synchronized private fun publish(token: Long, time: Long, frame: Exposure?) {
        if (generation != token || !permitted()) return
        lastFresh = time
        unregisteredAt = time.takeIf { frame?.projection == null }
        exposure = frame
    }

    private suspend fun collect(token: Long) {
        val service = SpatialMLInstance.create(app)
        withTimeout(4_000L) { while (!service.ready) delay(80L) }
        val session = checkNotNull(service.createSession(
            SpatialMLSession.InitInfo(EDGE, EDGE, 0, 0, 0),
        ))
        val graph = VstGraph(session)
        val gate = VstExposureGate()
        var sequence = 0L
        while (currentCoroutineContext().isActive && service.ready && permitted()) {
            val world = epoch()
            val time = SystemClock.elapsedRealtimeNanos()
            val packet = graph.acquire(++sequence, gate, permitted)
            val done = SystemClock.elapsedRealtimeNanos()
            currentCoroutineContext().ensureActive()
            if (packet != null && world == epoch()) {
                val strictPose = VstExposureGate.stablePose(poses, time, done)
                val frame = if (strictPose != null) {
                    Exposure(
                        CapturedImageFrame(Stamp(sequence, time, world), EDGE, EDGE, packet.rgba),
                        VstExposureGate.projection(strictPose, EDGE, packet.intrinsics),
                    )
                } else {
                    VstExposureGate.walkingSignPose(poses, time, done)?.let {
                        Exposure(
                            CapturedImageFrame(Stamp(sequence, time, world), EDGE, EDGE, packet.rgba),
                            projection = null,
                        )
                    }
                }
                // A fast turn is a live camera with no usable projection, not a reason
                // to switch sensors.
                publish(token, done, frame)
            }
            delay((200L - (done - time) / 1_000_000L).coerceAtLeast(12L))
        }
        currentCoroutineContext().ensureActive()
        if (!permitted()) throw SecurityException()
        error("SpatialML disconnected")
    }

    private class Packet(val rgba: ByteArray, val intrinsics: FloatArray)

    /**
     * SDK handles are cleaner-managed. Only one submission can own the four global
     * outputs at a time. Alternating final markers prevent reading an earlier result
     * merely because submit() returned. No further submits until all snapshots close.
     */
    private class VstGraph(private val session: SpatialMLSession) {
        private val shape = intArrayOf(EDGE, EDGE)
        private val image = session.newGlobalTensor(Tensor.MultiDimensionalInitInfo(Tensor.DataType.Image.R8G8B8A8_U, shape))
        private val key = session.newGlobalTensor(Tensor.TimeStampInitInfo())
        private val intrinsics = session.newGlobalTensor(Tensor.MultiDimensionalInitInfo(Tensor.DataType.FLOAT32, intArrayOf(3, 3)))
        private val fence = session.newGlobalTensor(Tensor.IntArrayInitInfo(1))
        private val producers = List(2) { index ->
            session.newPipeline().apply {
                val rgb = newLocalTensor(Tensor.MultiDimensionalInitInfo(Tensor.DataType.Image.R8G8B8_U, shape))
                rectifiedVSTAccess(null, rgb, key, intrinsics)
                convertColor(Pipeline.ColorConversion.RGB_TO_RGBA, rgb, image)
                copy(newLocalTensor(intArrayOf(index + 1)), fence)
            }
        }

        suspend fun acquire(sequence: Long, gate: VstExposureGate, authorized: () -> Boolean): Packet? {
            val slot = (sequence and 1L).toInt()
            producers[slot].submit(emptyMap(), null, null)
            withTimeout(1_200L) {
                while (true) {
                    delay(10L)
                    if (!authorized()) throw SecurityException()
                    if (fence.read(4) { it.int } == slot + 1) break
                }
            }
            if (!authorized()) throw SecurityException()
            if (!key.read(16) { gate.accept(it.long, it.long) }) return null
            val k = intrinsics.read(36) { b -> FloatArray(9) { b.float } }
            if (!authorized()) throw SecurityException()
            val rgba = image.read(EDGE * EDGE * 4) { b -> ByteArray(b.remaining()).also { b.get(it) } }
            if (!VstExposureGate.hasImage(rgba, EDGE)) return null
            return Packet(rgba, k)
        }

        private suspend fun <T> GlobalTensor.read(bytes: Int, decode: (ByteBuffer) -> T): T =
            readbackContentSuspend().use { snapshot ->
                val b = snapshot.buffer.duplicate().order(ByteOrder.nativeOrder())
                b.rewind()
                check(b.remaining() == bytes)
                decode(b)
            }
    }

    private companion object { const val EDGE = 1024 }
}
