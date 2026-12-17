package com.blindassist.adapter.ai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Roi
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class RenderedVideoScene(
    val assetPath: String,
    val titleZh: String,
    val depthAssetPath: String? = null,
) {
    SCENE1_CROSSWALK_SIGNAL(
        assetPath = "test_videos/scene1_crosswalk_traffic_light.mp4",
        titleZh = "3D视频1: 斑马线与红绿灯切换",
    ),
    SCENE2_WORKZONE_NO_ENTRY(
        assetPath = "test_videos/scene2_workzone_no_entry.mp4",
        titleZh = "3D视频2: 施工警示与禁止通行",
    ),
    SCENE3_INDOOR_SIGNS(
        assetPath = "test_videos/scene3_indoor_public_signs.mp4",
        titleZh = "3D视频3: 无障碍与安全出口牌",
    ),
    SCENE4_REAL_2D_OBJECTS(
        assetPath = "test_videos/scene4_real_2d_objects.mp4",
        titleZh = "实景2D视频4: 桌椅门廊与街景识别",
    ),
    SCENE5_DYNAMIC_DISTRACTORS(
        assetPath = "test_videos/scene5_dynamic_street_distractors.mp4",
        titleZh = "3D动态5: 强干扰街景(车尾灯/倒影/红绿灯)",
    ),
    SCENE6_DYNAMIC_CROWD(
        assetPath = "test_videos/scene6_dynamic_crowd_flow.mp4",
        titleZh = "3D动态6: 双向穿行人群避障与抗干扰",
    ),
    SCENE7_BLENDER_STREET(
        assetPath = "test_videos/scene7_blender_photoreal_street.mp4",
        titleZh = "见晴 · 林荫路口",
        depthAssetPath = "test_videos/scene7_blender_photoreal_street.depth",
    ),
    SCENE8_BLENDER_CROWD(
        assetPath = "test_videos/scene8_blender_photoreal_crowd.mp4",
        titleZh = "Blender实景8: 真实人群穿行与深度点云避障",
        depthAssetPath = "test_videos/scene8_blender_photoreal_crowd.depth",
    ),
    SCENE9_SOLCLAIR_ENTRY(
        assetPath = "test_videos/scene9_solclair_entry.mp4",
        titleZh = "见晴 · 门牌与行人",
        depthAssetPath = "test_videos/scene9_solclair_entry.depth",
    ),
}

/**
 * Decodes real H.264 `.mp4` 3D-modeled rendered scene videos from APK `assets/test_videos/`
 * using Android hardware/native [MediaMetadataRetriever] and streams [SensorFrame]s into the
 * multiplatform orchestrator for end-to-end 2D sign/signal recognition, ML Kit OCR, and audio testing.
 */
class RenderedVideoSceneSensorInput(
    context: Context,
    initialScene: RenderedVideoScene = RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL,
    private val frameIntervalMs: Long = 140L,
) : SensorInputPort {

    companion object {
        private const val TAG = "BlindAssistVideoInput"
        private const val TARGET_W = 640
        private const val TARGET_H = 480
    }

    private data class RecordedDepthSample(
        val headPose: Pose,
        val width: Int,
        val height: Int,
        val millimeters: ShortArray,
    )

    private val appContext = context.applicationContext
    private val decodeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private data class VideoSample(val index: Int, val rgba: ByteArray)
    private val decodedCache = ConcurrentHashMap<RenderedVideoScene, CopyOnWriteArrayList<VideoSample>>()
    private val activeDecodeJobs = ConcurrentHashMap<RenderedVideoScene, Job>()
    private val depthCache = ConcurrentHashMap<RenderedVideoScene, List<RecordedDepthSample>>()

    @Volatile
    private var activeScene: RenderedVideoScene = initialScene

    @Volatile
    private var controllerMode: ControllerMode = ControllerMode.DUAL

    @Volatile
    private var autoPointAtSign: Boolean = false

    @Volatile
    private var worldEpoch: Long = 100L

    private val _capabilities = MutableStateFlow(
        PlatformCapabilities(
            platformName = initialScene.titleZh,
            hasSpatialMesh = true,
            hasRawDepth = false,
            hasHandTracking = true,
            hasCameraReadback = true,
            hasSpatialAudio = true,
        ),
    )
    override val capabilities: StateFlow<PlatformCapabilities> = _capabilities.asStateFlow()

    fun getScene(): RenderedVideoScene = activeScene

    fun setScene(scene: RenderedVideoScene) {
        if (activeScene != scene) {
            activeScene = scene
            worldEpoch += 1L
            _capabilities.value = _capabilities.value.copy(platformName = scene.titleZh)
        }
    }

    fun cycleScene(): RenderedVideoScene {
        val all = RenderedVideoScene.entries
        val next = all[(all.indexOf(activeScene) + 1) % all.size]
        setScene(next)
        return next
    }

    fun setAutoPointAtSign(enabled: Boolean) {
        autoPointAtSign = enabled
    }

    fun isAutoPointAtSign(): Boolean = autoPointAtSign

    fun setControllerMode(mode: ControllerMode) {
        controllerMode = mode
    }

    override val frames: Flow<SensorFrame> = flow {
        var frameId = 0L
        var simTimeNs = 2_000_000_000L
        var cursor = 0
        var loadedScene: RenderedVideoScene? = null
        var currentFrames: CopyOnWriteArrayList<VideoSample>? = null
        var decodeRetries = 0

        while (true) {
            val scene = activeScene
            if (scene != loadedScene) {
                val epochBeforeDecode = worldEpoch
                val streamList = withContext(Dispatchers.IO) { ensureFirstFrameAndScheduleRest(scene) }
                if (scene != activeScene || epochBeforeDecode != worldEpoch) {
                    decodeRetries = 0
                    continue
                }
                if (streamList.isEmpty() && decodeRetries < 5) {
                    decodeRetries += 1
                    delay(200L)
                    continue
                }
                decodeRetries = 0
                currentFrames = streamList
                loadedScene = scene
                cursor = 0
            }

            val currentEpoch = worldEpoch
            if (scene != activeScene) continue
            val activeStepMs = when (scene) {
                RenderedVideoScene.SCENE4_REAL_2D_OBJECTS -> 250L
                RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS,
                RenderedVideoScene.SCENE6_DYNAMIC_CROWD,
                RenderedVideoScene.SCENE7_BLENDER_STREET,
                RenderedVideoScene.SCENE8_BLENDER_CROWD,
                RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY,
                -> 200L
                else -> frameIntervalMs
            }
            frameId += 1L
            simTimeNs += activeStepMs * 1_000_000L
            val stamp = Stamp(frameId = frameId, timeNs = simTimeNs, worldEpoch = currentEpoch)

            var currentIdx = 0
            val availCount = currentFrames?.size ?: 0
            val rgba = if (availCount > 0 && currentFrames != null) {
                val item = currentFrames[cursor % availCount]
                currentIdx = item.index
                cursor = (cursor + 1) % availCount.coerceAtLeast(1)
                item.rgba
            } else {
                null
            }

            val captured = rgba?.let {
                CapturedImageFrame(
                    stamp = stamp,
                    width = TARGET_W,
                    height = TARGET_H,
                    rgbaBytes = it,
                )
            }

            val depthSamples = if (scene.depthAssetPath != null) {
                withContext(Dispatchers.IO) { getOrLoadDepthStream(scene) }
            } else {
                emptyList()
            }
            val depthRec = if (captured != null) depthSamples.getOrNull(currentIdx) else null
            val depthFrame = depthRec?.let { rec ->
                DepthFrame(
                    stamp = stamp,
                    width = rec.width,
                    height = rec.height,
                    minRangeM = 0.35f,
                    maxRangeM = 18.5f,
                    depthMillimeters = rec.millimeters,
                    hfovDeg = 66.0f,
                    vfovDeg = 51.85f,
                )
            }
            val boxes = buildSynchronized3DBoxes(scene, currentIdx)
            val meshSnap = if (depthFrame != null && boxes.isEmpty()) {
                null
            } else {
                MeshSnapshot(stamp = stamp, boxes = boxes)
            }
            val effectivePose = depthRec?.let {
                // Keep horizontal origin centered on headset Stage while preserving true vertical bob & 3D IMU pitch/roll/yaw
                Pose(Vec3(0f, it.headPose.position.y, 0f), it.headPose.rotation)
            } ?: Pose(Vec3(0f, 1.60f, 0f))

            val pointReady = autoPointAtSign &&
                (scene != RenderedVideoScene.SCENE3_INDOOR_SIGNS || availCount == 0 || cursor >= availCount / 3)
            val ray = if (pointReady) buildScenePointingRay(scene) else null

            emit(
                SensorFrame(
                    stamp = stamp,
                    headPose = effectivePose,
                    velocityHint = if (depthFrame != null) Vec3.ZERO else null,
                    meshSnapshot = meshSnap,
                    depthFrame = depthFrame,
                    pointingRay = ray,
                    pinchActive = pointReady && scene == RenderedVideoScene.SCENE3_INDOOR_SIGNS,
                    imageRef = captured?.let {
                        FrameRef(
                            id = "vid_${scene.name}_$frameId",
                            stamp = stamp,
                            width = TARGET_W,
                            height = TARGET_H,
                            accessDomain = FrameAccessDomain.READBACK_ALLOWED,
                        )
                    },
                    health = TrackingHealth.TRACKING,
                    pointingSource = if (pointReady) PointingSource.CONTROLLER else PointingSource.NONE,
                    controllerMode = controllerMode,
                    primaryTriggerActive = pointReady && scene != RenderedVideoScene.SCENE3_INDOOR_SIGNS,
                    secondaryTriggerActive = pointReady && scene == RenderedVideoScene.SCENE3_INDOOR_SIGNS,
                    capturedImage = captured,
                ),
            )
            delay(activeStepMs)
        }
    }

    /**
     * Decodes Frame 0 synchronously in < 100 ms so startup is never black, then streams the remaining
     * frames progressively into [CopyOnWriteArrayList] on a background IO worker.
     */
    @Synchronized
    private fun ensureFirstFrameAndScheduleRest(scene: RenderedVideoScene): CopyOnWriteArrayList<VideoSample> {
        decodedCache[scene]?.takeIf { it.isNotEmpty() }?.let { return it }

        val list = CopyOnWriteArrayList<VideoSample>()
        // Use the media in the installed APK, so an in-place upgrade cannot mix an old
        // cached video with the current package's depth stream.
        fun openClip(retriever: MediaMetadataRetriever) {
            appContext.assets.openFd(scene.assetPath).use { fd ->
                retriever.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
        }
        fun appendFrame(retriever: MediaMetadataRetriever, timeMs: Long) {
            decodeFrameAtMs(retriever, timeMs)?.let { list.add(VideoSample((timeMs / 200).toInt(), it)) }
        }
        var durationMs = 6000L
        val firstRetriever = MediaMetadataRetriever()
        try {
            openClip(firstRetriever)
            durationMs = firstRetriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1L) ?: 6000L
            appendFrame(firstRetriever, 0L)
            if (durationMs > 250L) {
                appendFrame(firstRetriever, 200L)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Initial frame decode error for ${scene.assetPath}: ${t.javaClass.simpleName}")
        } finally {
            runCatching { firstRetriever.release() }
        }

        if (list.isNotEmpty()) {
            decodedCache[scene] = list
            if (durationMs > 400L && activeDecodeJobs[scene]?.isActive != true) {
                val finalDuration = durationMs
                activeDecodeJobs[scene] = decodeScope.launch {
                    val bgRetriever = MediaMetadataRetriever()
                    try {
                        openClip(bgRetriever)
                        var tMs = 400L
                        while (tMs < finalDuration) {
                            appendFrame(bgRetriever, tMs)
                            tMs += 200L
                        }
                        Log.i(TAG, "Background decoded ${list.size} frames from ${scene.assetPath}")
                    } catch (t: Throwable) {
                        Log.w(TAG, "Background decode error for ${scene.assetPath}: ${t.javaClass.simpleName}")
                    } finally {
                        runCatching { bgRetriever.release() }
                    }
                }
            }
        }
        return list
    }

    private fun decodeFrameAtMs(retriever: MediaMetadataRetriever, tMs: Long): ByteArray? {
        val rawBmp = retriever.getFrameAtTime(
            tMs * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST,
        ) ?: retriever.getFrameAtTime(
            tMs * 1000L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
        ) ?: return null
        val scaled = if (rawBmp.width != TARGET_W || rawBmp.height != TARGET_H) {
            Bitmap.createScaledBitmap(rawBmp, TARGET_W, TARGET_H, true).also {
                rawBmp.recycle()
            }
        } else {
            rawBmp
        }
        val bytes = ImageFrameBitmapConverter.fromBitmap(scaled, Stamp(0L, 0L, 1L)).rgbaBytes
        scaled.recycle()
        return bytes
    }

    @Synchronized
    private fun getOrLoadDepthStream(scene: RenderedVideoScene): List<RecordedDepthSample> {
        depthCache[scene]?.let { return it }
        val path = scene.depthAssetPath ?: return emptyList()
        val out = ArrayList<RecordedDepthSample>()
        try {
            val bytes = appContext.assets.open(path).use { it.readBytes() }
            if (bytes.size < 16) return emptyList()
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val magic = buf.int
            val count = buf.int
            val w = buf.int
            val h = buf.int
            if (magic != 0x42445031 || count <= 0 || w <= 0 || h <= 0) return emptyList()
            val framePixels = w * h
            val recordBytes = 28 + framePixels * 2
            for (i in 0 until count) {
                if (buf.remaining() < recordBytes) break
                val hx = buf.float
                val hy = buf.float
                val hz = buf.float
                val qx = buf.float
                val qy = buf.float
                val qz = buf.float
                val qw = buf.float
                val mm = ShortArray(framePixels)
                for (p in 0 until framePixels) {
                    mm[p] = buf.short
                }
                out += RecordedDepthSample(
                    headPose = Pose(Vec3(hx, hy, hz), Quat(qx, qy, qz, qw)),
                    width = w,
                    height = h,
                    millimeters = mm,
                )
            }
            Log.i(TAG, "Loaded ${out.size} metric Z-depth frames (${w}x$h) from $path")
        } catch (t: Throwable) {
            Log.w(TAG, "Depth stream load error for $path: ${t.javaClass.simpleName}")
        }
        if (out.isNotEmpty()) {
            depthCache[scene] = out
        }
        return out
    }

    private fun buildSynchronized3DBoxes(scene: RenderedVideoScene, frameIdx: Int): List<MeshBoxSummary> =
        when (scene) {
            RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL -> listOf(
                MeshBoxSummary(
                    id = "vid_signal_pole",
                    center = Vec3(0.85f, 1.85f, -3.2f),
                    size = Vec3(0.55f, 1.35f, 0.35f),
                    semantic = SemanticClass.COLUMN,
                    label = "路口信号灯杆",
                    isPlanarSurfaceTarget = true,
                    imageRoi = Roi(0.54f, 0.02f, 0.94f, 0.56f),
                ),
            )
            RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY -> listOf(
                MeshBoxSummary(
                    id = "vid_caution_board",
                    center = Vec3(-0.62f, 0.86f, -1.95f),
                    size = Vec3(0.75f, 1.02f, 0.45f),
                    semantic = SemanticClass.OBSTACLE_GENERIC,
                    label = "施工警示围挡",
                    imageRoi = Roi(0.08f, 0.42f, 0.48f, 0.96f),
                ),
                MeshBoxSummary(
                    id = "vid_no_entry_sign",
                    center = Vec3(0.68f, 1.55f, -2.25f),
                    size = Vec3(0.62f, 0.62f, 0.15f),
                    semantic = SemanticClass.SCREEN,
                    label = "禁止通行牌",
                    isPlanarSurfaceTarget = true,
                    imageRoi = Roi(0.52f, 0.22f, 0.88f, 0.68f),
                ),
            )
            RenderedVideoScene.SCENE3_INDOOR_SIGNS -> listOf(
                MeshBoxSummary(
                    id = "vid_accessible_plaque",
                    center = Vec3(-1.05f, 1.50f, -2.85f),
                    size = Vec3(0.58f, 0.58f, 0.08f),
                    semantic = SemanticClass.SCREEN,
                    label = "无障碍通道牌",
                    isPlanarSurfaceTarget = true,
                    imageRoi = Roi(0.16f, 0.34f, 0.42f, 0.66f),
                ),
                MeshBoxSummary(
                    id = "vid_exit_lightbox",
                    center = Vec3(0.0f, 2.25f, -2.80f),
                    size = Vec3(1.10f, 0.44f, 0.10f),
                    semantic = SemanticClass.SCREEN,
                    label = "安全出口灯箱",
                    hasReadableText = true,
                    isPlanarSurfaceTarget = true,
                    imageRoi = Roi(0.36f, 0.18f, 0.64f, 0.36f),
                ),
            )
            RenderedVideoScene.SCENE4_REAL_2D_OBJECTS -> {
                // Pure 2D blind object recognition (`label = null`, generic ID): neural 2D classifier identifies
                // the cropped 2D object pixels without any 3D mesh semantic cheat hint.
                val slot = (frameIdx / 10) % 4
                listOf(
                    MeshBoxSummary(
                        id = "pure2d_slot_$slot",
                        center = Vec3(0.0f, 1.35f, -2.10f),
                        size = Vec3(0.85f, 0.85f, 0.25f),
                        semantic = SemanticClass.OBSTACLE_GENERIC,
                        label = null,
                        isPlanarSurfaceTarget = true,
                        imageRoi = Roi(0.14f, 0.14f, 0.86f, 0.88f),
                    ),
                )
            }
            RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS -> buildDynamicDistractorStreetBoxes(frameIdx)
            RenderedVideoScene.SCENE6_DYNAMIC_CROWD -> buildDynamicCrowdBoxes(frameIdx)
            // Pure metric Z-depth + RGB scenes: ZERO hardcoded obstacle cheat boxes!
            // All 3D obstacles, pedestrians, velocities, and distances are measured live from DepthFrame + RGB.
            RenderedVideoScene.SCENE7_BLENDER_STREET,
            RenderedVideoScene.SCENE8_BLENDER_CROWD,
            RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY,
            -> emptyList()
        }

    private fun buildDynamicDistractorStreetBoxes(frameIdx: Int): List<MeshBoxSummary> {
        val t = (frameIdx % 45) * 0.20f
        val list = ArrayList<MeshBoxSummary>(4)
        list += MeshBoxSummary(
            id = "vid5_caution_curb",
            center = Vec3(-1.08f, 0.78f, -2.45f),
            size = Vec3(0.62f, 0.90f, 0.20f),
            semantic = SemanticClass.OBSTACLE_GENERIC,
            label = "人行道警示围挡",
            imageRoi = Roi(0.03f, 0.56f, 0.30f, 0.98f),
        )
        list += MeshBoxSummary(
            id = "vid5_signal_pole",
            center = Vec3(1.18f, 2.38f, -3.55f),
            size = Vec3(0.46f, 1.12f, 0.30f),
            semantic = SemanticClass.COLUMN,
            label = "路口信号灯杆",
            isPlanarSurfaceTarget = true,
            imageRoi = Roi(0.68f, 0.04f, 0.95f, 0.48f),
        )
        if (t in 3.2f..8.4f) {
            val u = (t - 3.2f) / 5.2f
            val pedX = -2.1f + u * 4.2f
            list += MeshBoxSummary(
                id = "vid5_crosswalk_walker",
                center = Vec3(pedX, 0.88f, -3.25f),
                size = Vec3(0.48f, 1.72f, 0.42f),
                semantic = SemanticClass.HUMAN,
                isDynamic = true,
            )
        }
        return list
    }

    private fun buildDynamicCrowdBoxes(frameIdx: Int): List<MeshBoxSummary> {
        val t = (frameIdx % 45) * 0.20f
        val humanSize = Vec3(0.48f, 1.72f, 0.42f)

        val zAhead = -1.95f - 0.30f * t
        val zLeft = -5.2f + ((t * 1.15f) % 5.4f)
        val zRight = -5.8f + (((t + 1.8f) * 1.10f) % 5.6f)

        val (cx1, cz1) = if (t <= 4.6f) {
            val u = t / 4.6f
            (-1.55f + u * 1.35f) to (-2.45f + u * 0.65f)
        } else {
            val u = (t - 4.6f) / 4.4f
            (-0.20f + u * 2.10f) to (-1.80f - u * 0.50f)
        }

        val (cx2, cz2) = if (t <= 4.4f) {
            val u = t / 4.4f
            (-0.92f + u * 0.30f) to (-2.15f + u * 0.35f)
        } else {
            val u = (t - 4.4f) / 4.6f
            (-0.62f - u * 1.15f) to (-1.80f + u * 1.10f)
        }

        val (ox, oz) = when {
            t < 3.0f -> 0.12f to (-5.4f + t * 0.45f)
            t <= 6.0f -> {
                val u = (t - 3.0f) / 3.0f
                (0.12f - u * 0.06f) to (-4.05f + u * 3.23f)
            }
            else -> {
                val u = (t - 6.0f) / 3.0f
                (0.06f + u * 1.35f) to (-0.82f - u * 0.35f)
            }
        }

        return listOf(
            MeshBoxSummary("ped_ahead", Vec3(-0.18f, 0.86f, zAhead), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary("ped_left_lane", Vec3(-1.48f, 0.86f, zLeft), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary("ped_right_lane", Vec3(1.50f, 0.86f, zRight), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary("ped_cross_1", Vec3(cx1, 0.86f, cz1), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary("ped_cross_2", Vec3(cx2, 0.86f, cz2), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary("ped_oncoming", Vec3(ox, 0.86f, oz), humanSize, SemanticClass.HUMAN, isDynamic = true),
            MeshBoxSummary(
                id = "vid6_concourse_exit",
                center = Vec3(0.0f, 2.72f, -4.30f),
                size = Vec3(1.16f, 0.42f, 0.12f),
                semantic = SemanticClass.SCREEN,
                label = "安全出口指示灯箱",
                hasReadableText = true,
                isPlanarSurfaceTarget = true,
                imageRoi = Roi(0.35f, 0.14f, 0.65f, 0.30f),
            ),
        )
    }

    private fun buildScenePointingRay(scene: RenderedVideoScene): Ray = when (scene) {
        RenderedVideoScene.SCENE1_CROSSWALK_SIGNAL ->
            Ray(Vec3(0.1f, 1.3f, -0.2f), Vec3(0.75f, 0.55f, -3.0f))
        RenderedVideoScene.SCENE2_WORKZONE_NO_ENTRY ->
            Ray(Vec3(0.1f, 1.3f, -0.2f), Vec3(0.58f, 0.25f, -2.05f))
        RenderedVideoScene.SCENE3_INDOOR_SIGNS ->
            Ray(Vec3(0.0f, 1.35f, -0.2f), Vec3(0.0f, 0.90f, -2.60f))
        RenderedVideoScene.SCENE4_REAL_2D_OBJECTS ->
            Ray(Vec3(0.0f, 1.35f, -0.2f), Vec3(0.0f, 0.0f, -1.90f))
        RenderedVideoScene.SCENE5_DYNAMIC_DISTRACTORS ->
            Ray(Vec3(0.1f, 1.35f, -0.2f), Vec3(1.08f, 1.03f, -3.35f))
        RenderedVideoScene.SCENE6_DYNAMIC_CROWD ->
            Ray(Vec3(0.0f, 1.35f, -0.2f), Vec3(0.0f, 1.37f, -4.10f))
        RenderedVideoScene.SCENE7_BLENDER_STREET ->
            Ray(Vec3(0.1f, 1.35f, -0.2f), Vec3(0.85f, -0.35f, -3.20f))
        RenderedVideoScene.SCENE8_BLENDER_CROWD ->
            Ray(Vec3(0.0f, 1.35f, -0.2f), Vec3(0.0f, 1.25f, -4.50f))
        RenderedVideoScene.SCENE9_SOLCLAIR_ENTRY ->
            Ray(Vec3(0f, 1.4f, -0.2f), Vec3(0.96f, 0.20f, -2.56f))
    }
}
