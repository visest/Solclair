package com.blindassist.adapter.ai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.File
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.Roi
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

enum class RenderedVideoScene(
    val assetPath: String,
    val titleZh: String,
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
        private const val TARGET_W = 480
        private const val TARGET_H = 360
    }

    private val appContext = context.applicationContext
    private val decodedCache = HashMap<RenderedVideoScene, List<ByteArray>>()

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
        var currentFrames: List<ByteArray> = emptyList()

        while (true) {
            val scene = activeScene
            if (scene != loadedScene) {
                val epochBeforeDecode = worldEpoch
                val decoded = withContext(Dispatchers.IO) { getOrDecodeScene(scene) }
                if (scene != activeScene || epochBeforeDecode != worldEpoch) continue
                currentFrames = decoded
                loadedScene = scene
                cursor = 0
            }

            val currentEpoch = worldEpoch
            if (scene != activeScene) continue
            val activeStepMs = if (scene == RenderedVideoScene.SCENE4_REAL_2D_OBJECTS) 250L else frameIntervalMs
            frameId += 1L
            simTimeNs += activeStepMs * 1_000_000L
            val stamp = Stamp(frameId = frameId, timeNs = simTimeNs, worldEpoch = currentEpoch)

            var currentIdx = 0
            val rgba = if (currentFrames.isNotEmpty()) {
                currentIdx = cursor % currentFrames.size
                val item = currentFrames[currentIdx]
                cursor = (cursor + 1) % currentFrames.size
                item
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

            val boxes = buildSynchronized3DBoxes(scene, currentIdx)
            val pointReady = autoPointAtSign &&
                (scene != RenderedVideoScene.SCENE3_INDOOR_SIGNS || currentFrames.isEmpty() || cursor >= currentFrames.size / 3)
            val ray = if (pointReady) buildScenePointingRay(scene) else null

            emit(
                SensorFrame(
                    stamp = stamp,
                    headPose = Pose(Vec3(0f, 1.60f, 0f)),
                    meshSnapshot = MeshSnapshot(stamp = stamp, boxes = boxes),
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

    @Synchronized
    private fun getOrDecodeScene(scene: RenderedVideoScene): List<ByteArray> {
        decodedCache[scene]?.let { return it }
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<ByteArray>()
        val tempFile = File(appContext.cacheDir, "blind_assist_${scene.name.lowercase()}.mp4")
        try {
            appContext.assets.open(scene.assetPath).use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            retriever.setDataSource(tempFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(500L) ?: 6000L
            // Sample at 5 fps (200 ms step) across the video for crisp playback & fast cold decode
            var tMs = 0L
            while (tMs < durationMs) {
                val rawBmp = retriever.getFrameAtTime(
                    tMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                )
                if (rawBmp != null) {
                    val scaled = if (rawBmp.width != TARGET_W || rawBmp.height != TARGET_H) {
                        Bitmap.createScaledBitmap(rawBmp, TARGET_W, TARGET_H, true).also {
                            rawBmp.recycle()
                        }
                    } else {
                        rawBmp
                    }
                    frames += ImageFrameBitmapConverter.fromBitmap(scaled, Stamp(0L, 0L, 1L)).rgbaBytes
                    scaled.recycle()
                }
                tMs += 200L
            }
            Log.i(TAG, "Decoded ${frames.size} video frames from ${scene.assetPath}")
        } catch (t: Throwable) {
            Log.w(TAG, "Video decode error for ${scene.assetPath}: ${t.javaClass.simpleName}")
        } finally {
            runCatching { retriever.release() }
        }
        if (frames.isNotEmpty()) {
            decodedCache[scene] = frames
        }
        return frames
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
    }
}
