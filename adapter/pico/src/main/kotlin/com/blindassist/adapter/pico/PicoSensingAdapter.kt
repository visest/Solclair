package com.blindassist.adapter.pico

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PlatformCapabilities
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.Ray
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.SensorInputPort
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.SpatialMath
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.SemanticLabelType
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.mesh.MeshAnchor
import com.pico.spatial.sense.mesh.MeshTrackingManager
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandTrackingData
import com.pico.spatial.tracking.hand.HandTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * PICO Spatial SDK 6.3 sensing adapter implementing [SensorInputPort].
 * - Automatically activates MeshTrackingManager, HandTrackingProvider, and Camera2 YUV->RGBA readback
 *   as soon as runtime permissions flip to GRANTED (handling async permission dialogs cleanly).
 * - Emits Fail-Closed [TrackingHealth.LOST] and suppresses stale cached meshes whenever tracking stops.
 */
class PicoSensingAdapter(
    private val context: Context,
    private val pollIntervalMs: Long = 50L,
) : SensorInputPort {

    interface MeshAnchorListener {
        fun onMeshAnchorUpserted(
            uuid: UUID,
            center: Vec3,
            rotation: Quat,
            semantic: SemanticClass,
        )

        fun onMeshAnchorRemoved(uuid: UUID)
        fun onMeshAnchorsCleared()
    }

    companion object {
        private const val TAG = "PicoSensingAdapter"
        const val PERMISSION_SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"
        const val PERMISSION_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"
        const val PERMISSION_CAMERA = "android.permission.CAMERA"
        const val PERMISSION_RECORD_AUDIO = "android.permission.RECORD_AUDIO"
        private const val CAM_TARGET_W = 480
        private const val CAM_TARGET_H = 360
        private const val CAM_MIN_INTERVAL_NS = 250_000_000L // 4 Hz camera readback throttle
    }

    private val stateLock = Any()
    private val meshBoxes = ConcurrentHashMap<UUID, MeshBoxSummary>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var meshJob: Job? = null
    private var handProvider: HandTrackingProvider? = null
    private var controllerProvider: ControllerTrackingProvider? = null

    // Optional Camera2 live frame producer for on-device OCR & localized Sobel magnification
    private var cameraThread: HandlerThread? = null
    private var cameraHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var cameraInitAttempted: Boolean = false
    private var lastCameraSampleNs: Long = 0L

    @Volatile
    private var sensorsRequested: Boolean = false

    @Volatile
    private var meshWasRunning: Boolean = false

    @Volatile
    var meshAnchorListener: MeshAnchorListener? = null

    @Volatile
    private var latestHeadPose: Pose = Pose(Vec3(0f, 1.6f, 0f))

    @Volatile
    private var latestMeshUpdateNs: Long = 0L

    @Volatile
    private var latestControllerAction: ControllerActionData? = null

    @Volatile
    private var prevControllerPttPressed: Boolean = false

    /**
     * Rising-edge callback invoked whenever the user presses Left X/Y or Right A/B on a PICO controller
     * for hands-free Push-To-Talk voice control across all input modes.
     */
    @Volatile
    var onControllerVoicePttPressed: (() -> Unit)? = null

    @Volatile
    private var latestCapturedImage: CapturedImageFrame? = null

    @Volatile
    private var worldEpoch: Long = 1L

    private val controllerActionListener =
        ControllerTrackingProvider.ControllerActionListener { actionData ->
            latestControllerAction = actionData
            val pttNow = actionData.left.xButtonPressed ||
                actionData.left.yButtonPressed ||
                actionData.right.aButtonPressed ||
                actionData.right.bButtonPressed
            if (pttNow && !prevControllerPttPressed) {
                onControllerVoicePttPressed?.invoke()
            }
            prevControllerPttPressed = pttNow
        }

    private val _capabilities = MutableStateFlow(
        PlatformCapabilities(
            platformName = "PICO Spatial SDK 6.3 (实机感知)",
            hasSpatialMesh = false,
            hasRawDepth = false,
            hasHandTracking = false,
            hasCameraReadback = false,
            hasSpatialAudio = true,
        ),
    )
    override val capabilities: StateFlow<PlatformCapabilities> = _capabilities.asStateFlow()

    fun updateHeadPose(pose: Pose) {
        latestHeadPose = pose
    }

    /** External SpatialML / Readback pipeline hook overriding Camera2 when supplied. */
    fun submitCapturedImage(frame: CapturedImageFrame?) {
        latestCapturedImage = frame
    }

    fun onRecentered() {
        worldEpoch += 1L
    }

    fun startSensors() {
        sensorsRequested = true
        ensureProvidersStarted()
    }

    /**
     * Keeps PICO controller X/Y/A/B Push-To-Talk button monitoring active even when the viewport is
     * replaying a 3D depth scene or simulated room.
     */
    fun startControllerButtonWatch() = synchronized(stateLock) {
        if (controllerProvider == null) {
            try {
                controllerProvider = ControllerTrackingProvider().also { provider ->
                    provider.addControllerActionListener(controllerActionListener)
                    provider.start()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "ControllerTrackingProvider unavailable for PTT watch: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun ensureProvidersStarted() = synchronized(stateLock) {
        if (!sensorsRequested) return
        val hasSpatialPerm = hasPermission(PERMISSION_SPATIAL_DATA)
        val hasHandPerm = hasPermission(PERMISSION_HAND_TRACKING)
        val hasCameraPerm = hasPermission(PERMISSION_CAMERA)

        if (hasSpatialPerm && meshJob == null) {
            try {
                MeshTrackingManager.start()
                meshJob = scope.launch {
                    // Initial anchor load runs inside meshJob so stopSensors() cancels it atomically
                    runCatching {
                        if (MeshTrackingManager.state == TrackingState.RUNNING) {
                            MeshTrackingManager.loadAllAnchors().forEach { anchor ->
                                if (!isActive || !sensorsRequested) return@launch
                                val summary = anchor.toBoxSummary()
                                meshBoxes[anchor.anchorUUID] = summary
                                notifyAnchorUpserted(anchor, summary.semantic)
                            }
                            latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
                        }
                    }
                    MeshTrackingManager.anchorUpdates().collect { update ->
                        if (isActive && sensorsRequested) {
                            handleMeshUpdate(update)
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "MeshTrackingManager unavailable in current runtime: ${t.javaClass.simpleName}")
            }
        }

        if (controllerProvider == null) {
            try {
                controllerProvider = ControllerTrackingProvider().also { provider ->
                    provider.addControllerActionListener(controllerActionListener)
                    provider.start()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "ControllerTrackingProvider unavailable in current runtime: ${t.javaClass.simpleName}")
            }
        }

        if (hasHandPerm && handProvider == null) {
            try {
                handProvider = HandTrackingProvider().also { it.start() }
            } catch (t: Throwable) {
                Log.w(TAG, "HandTrackingProvider unavailable in current runtime: ${t.javaClass.simpleName}")
            }
        }

        if (hasCameraPerm && !cameraInitAttempted && cameraDevice == null) {
            cameraInitAttempted = true
            startCamera2ReadbackLocked()
        }

        val meshRunning = hasSpatialPerm && runCatching { MeshTrackingManager.state == TrackingState.RUNNING }.getOrDefault(false)
        if (meshRunning) meshWasRunning = true

        _capabilities.value = _capabilities.value.copy(
            hasSpatialMesh = meshRunning,
            hasHandTracking = (hasHandPerm && handProvider != null) || controllerProvider != null,
            hasCameraReadback = hasCameraPerm && (cameraDevice != null || imageReader != null),
        )
    }

    fun stopSensors(keepControllerButtonWatch: Boolean = true) = synchronized(stateLock) {
        sensorsRequested = false
        meshWasRunning = false
        meshJob?.cancel()
        meshJob = null
        runCatching { MeshTrackingManager.stop() }
        if (!keepControllerButtonWatch) {
            runCatching {
                controllerProvider?.removeControllerActionListener(controllerActionListener)
                controllerProvider?.stop()
            }
            controllerProvider = null
            latestControllerAction = null
            prevControllerPttPressed = false
        }
        runCatching { handProvider?.stop() }
        handProvider = null
        stopCamera2ReadbackLocked()
        latestCapturedImage = null
        meshBoxes.clear()
        latestMeshUpdateNs = 0L
        meshAnchorListener?.onMeshAnchorsCleared()
    }

    fun release() {
        stopSensors(keepControllerButtonWatch = false)
        scope.cancel()
    }

    override val frames: Flow<SensorFrame> = flow {
        var frameId = 0L
        while (true) {
            frameId += 1L
            if (sensorsRequested) {
                ensureProvidersStarted()
            }
            val nowNs = SystemClock.elapsedRealtimeNanos()
            val stamp = Stamp(frameId = frameId, timeNs = nowNs, worldEpoch = worldEpoch)

            val hasSpatialPerm = hasPermission(PERMISSION_SPATIAL_DATA)
            val meshState = runCatching { MeshTrackingManager.state }.getOrNull()
            if (meshState == TrackingState.RUNNING) {
                meshWasRunning = true
            }

            // Fail-Closed rule: emit LOST and withhold stale geometry whenever tracking stops
            val health = when {
                !sensorsRequested -> TrackingHealth.LOST
                meshWasRunning && meshState != TrackingState.RUNNING -> TrackingHealth.LOST
                !hasSpatialPerm -> TrackingHealth.LIMITED
                meshState == TrackingState.RUNNING && meshBoxes.isNotEmpty() -> TrackingHealth.TRACKING
                else -> TrackingHealth.LIMITED
            }

            val meshList = if (health == TrackingHealth.LOST || meshState != TrackingState.RUNNING) {
                emptyList()
            } else {
                meshBoxes.values.toList()
            }
            val meshSnapshot = if (meshList.isNotEmpty()) {
                MeshSnapshot(
                    stamp = Stamp(frameId, latestMeshUpdateNs.takeIf { it > 0L } ?: nowNs, worldEpoch),
                    boxes = meshList,
                )
            } else {
                null
            }

            val controllerData = runCatching { controllerProvider?.latestData }.getOrNull()
            val controllerInteraction = extractControllerPointing(controllerData, latestControllerAction)

            val pointingRay: Ray?
            val pointingSource: PointingSource
            val pinchActive: Boolean
            val primaryTrigger: Boolean
            val secondaryTrigger: Boolean

            if (controllerInteraction.mode != ControllerMode.NONE && controllerInteraction.ray != null) {
                pointingRay = controllerInteraction.ray
                pointingSource = PointingSource.CONTROLLER
                pinchActive = false
                primaryTrigger = controllerInteraction.primaryTrigger
                secondaryTrigger = controllerInteraction.secondaryTrigger
            } else {
                val handData = runCatching { handProvider?.latestData }.getOrNull()
                val (handRay, handPinch) = extractBareHandPointing(handData)
                pointingRay = handRay
                pointingSource = if (handRay != null) PointingSource.BARE_HAND else PointingSource.NONE
                pinchActive = handPinch
                primaryTrigger = false
                secondaryTrigger = false
            }

            val camImageFresh = latestCapturedImage != null &&
                SystemClock.elapsedRealtimeNanos() - lastCameraSampleNs <= 1_200_000_000L
            if (!camImageFresh) {
                latestCapturedImage = null
            }
            val captured = if (health == TrackingHealth.LOST || !camImageFresh) {
                null
            } else {
                latestCapturedImage?.copy(stamp = stamp)
            }
            val imageRef = captured?.let {
                FrameRef(
                    id = "pico_cam_$frameId",
                    stamp = stamp,
                    width = it.width,
                    height = it.height,
                    accessDomain = FrameAccessDomain.READBACK_ALLOWED,
                )
            }

            emit(
                SensorFrame(
                    stamp = stamp,
                    headPose = latestHeadPose,
                    meshSnapshot = meshSnapshot,
                    pointingRay = pointingRay,
                    pinchActive = pinchActive,
                    imageRef = imageRef,
                    health = health,
                    pointingSource = pointingSource,
                    controllerMode = controllerInteraction.mode,
                    primaryTriggerActive = primaryTrigger,
                    secondaryTriggerActive = secondaryTrigger,
                    voicePttButtonActive = controllerInteraction.voicePttPressed,
                    capturedImage = captured,
                ),
            )
            delay(pollIntervalMs)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startCamera2ReadbackLocked() {
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                val facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
                facing == CameraCharacteristics.LENS_FACING_BACK || facing == CameraCharacteristics.LENS_FACING_EXTERNAL
            } ?: manager.cameraIdList.firstOrNull() ?: return

            val thread = HandlerThread("BlindAssistPicoCam").also { it.start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(CAM_TARGET_W, CAM_TARGET_H, ImageFormat.YUV_420_888, 2)
            reader.setOnImageAvailableListener({ ir ->
                val image = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.elapsedRealtimeNanos()
                    if (sensorsRequested && now - lastCameraSampleNs >= CAM_MIN_INTERVAL_NS) {
                        lastCameraSampleNs = now
                        latestCapturedImage = yuv420ToRgbaFrame(image, Stamp(0L, now, worldEpoch))
                    }
                } finally {
                    image.close()
                }
            }, handler)

            cameraThread = thread
            cameraHandler = handler
            imageReader = reader

            manager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        synchronized(stateLock) {
                            if (!sensorsRequested) {
                                camera.close()
                                return
                            }
                            cameraDevice = camera
                            val surface = reader.surface
                            runCatching {
                                @Suppress("DEPRECATION")
                                camera.createCaptureSession(
                                    listOf(surface),
                                    object : CameraCaptureSession.StateCallback() {
                                        override fun onConfigured(session: CameraCaptureSession) {
                                            synchronized(stateLock) {
                                                if (!sensorsRequested) {
                                                    session.close()
                                                    return
                                                }
                                                captureSession = session
                                                runCatching {
                                                    val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                                        addTarget(surface)
                                                    }.build()
                                                    session.setRepeatingRequest(req, null, handler)
                                                }
                                            }
                                        }

                                        override fun onConfigureFailed(session: CameraCaptureSession) {
                                            session.close()
                                        }
                                    },
                                    handler,
                                )
                            }
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        latestCapturedImage = null
                        camera.close()
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        latestCapturedImage = null
                        camera.close()
                    }
                },
                handler,
            )
        }.onFailure { err ->
            Log.w(TAG, "Standard Camera2 stream unavailable on this headset/emulator: ${err.javaClass.simpleName}")
        }
    }

    private fun stopCamera2ReadbackLocked() {
        cameraInitAttempted = false
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { cameraThread?.quitSafely() }
        cameraThread = null
        cameraHandler = null
    }

    private fun yuv420ToRgbaFrame(image: Image, stamp: Stamp): CapturedImageFrame {
        val w = image.width
        val h = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val rgba = ByteArray(w * h * 4)
        var outIdx = 0
        for (row in 0 until h) {
            val yRowOffset = row * yRowStride
            val uvRowOffset = (row shr 1) * uvRowStride
            for (col in 0 until w) {
                val yVal = (yBuf.get(yRowOffset + col).toInt() and 0xFF) - 16
                val uvOffset = uvRowOffset + (col shr 1) * uvPixelStride
                val uVal = (uBuf.get(uvOffset).toInt() and 0xFF) - 128
                val vVal = (vBuf.get(uvOffset).toInt() and 0xFF) - 128

                val y1192 = 1192 * yVal.coerceAtLeast(0)
                val r = ((y1192 + 1634 * vVal) shr 10).coerceIn(0, 255)
                val g = ((y1192 - 833 * vVal - 400 * uVal) shr 10).coerceIn(0, 255)
                val b = ((y1192 + 2066 * uVal) shr 10).coerceIn(0, 255)

                rgba[outIdx] = r.toByte()
                rgba[outIdx + 1] = g.toByte()
                rgba[outIdx + 2] = b.toByte()
                rgba[outIdx + 3] = 0xFF.toByte()
                outIdx += 4
            }
        }
        return CapturedImageFrame(stamp = stamp, width = w, height = h, rgbaBytes = rgba)
    }

    private data class ControllerInteraction(
        val mode: ControllerMode,
        val ray: Ray?,
        val primaryTrigger: Boolean,
        val secondaryTrigger: Boolean,
        val voicePttPressed: Boolean,
    )

    private fun extractControllerPointing(
        tracking: ControllerTrackingData?,
        actions: ControllerActionData?,
    ): ControllerInteraction {
        val leftAct = actions?.left
        val rightAct = actions?.right
        val voicePtt = (leftAct?.let { it.xButtonPressed || it.yButtonPressed } == true) ||
            (rightAct?.let { it.aButtonPressed || it.bButtonPressed } == true)

        val leftPose = tracking?.left
        val rightPose = tracking?.right
        val mode = when {
            leftPose != null && rightPose != null -> ControllerMode.DUAL
            leftPose != null -> ControllerMode.SINGLE_LEFT
            rightPose != null -> ControllerMode.SINGLE_RIGHT
            else -> return ControllerInteraction(ControllerMode.NONE, null, false, false, voicePtt)
        }

        val leftTriggered = leftAct != null &&
            (leftAct.triggerPressed || leftAct.triggerValue > 0.72f || leftAct.gripPressed || leftAct.gripValue > 0.72f)
        val rightTriggered = rightAct != null &&
            (rightAct.triggerPressed || rightAct.triggerValue > 0.72f || rightAct.gripPressed || rightAct.gripValue > 0.72f)

        val chosenPose = when {
            rightTriggered && rightPose != null -> rightPose
            leftTriggered && leftPose != null -> leftPose
            else -> rightPose ?: leftPose
        }

        val ray = chosenPose?.let { pose ->
            val origin = Vec3(pose.position.x, pose.position.y, pose.position.z)
            val rot = Quat(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w)
            Ray(origin = origin, direction = SpatialMath.rotate(rot, Vec3.FORWARD))
        }

        val primary = (rightAct?.let { it.triggerPressed || it.triggerValue > 0.72f } == true) ||
            (leftAct?.let { it.triggerPressed || it.triggerValue > 0.72f } == true)
        val secondary = (rightAct?.let { it.gripPressed || it.gripValue > 0.72f } == true) ||
            (leftAct?.let { it.gripPressed || it.gripValue > 0.72f } == true)

        return ControllerInteraction(
            mode = mode,
            ray = ray,
            primaryTrigger = primary,
            secondaryTrigger = secondary,
            voicePttPressed = voicePtt,
        )
    }

    private fun handleMeshUpdate(update: AnchorUpdate<MeshAnchor>) {
        when (update.event) {
            AnchorUpdate.Event.ADDED,
            AnchorUpdate.Event.UPDATED,
            AnchorUpdate.Event.LOADED,
            -> {
                val summary = update.anchor.toBoxSummary()
                meshBoxes[update.anchor.anchorUUID] = summary
                latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
                notifyAnchorUpserted(update.anchor, summary.semantic)
            }
            AnchorUpdate.Event.REMOVED -> {
                meshBoxes.remove(update.anchor.anchorUUID)
                latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
                meshAnchorListener?.onMeshAnchorRemoved(update.anchor.anchorUUID)
            }
            AnchorUpdate.Event.UNKNOWN -> Unit
        }
    }

    private fun notifyAnchorUpserted(anchor: MeshAnchor, semantic: SemanticClass) {
        val pos = anchor.transform.position
        val rot = anchor.transform.quaternion
        meshAnchorListener?.onMeshAnchorUpserted(
            uuid = anchor.anchorUUID,
            center = Vec3(pos.x, pos.y, pos.z),
            rotation = Quat(rot.x, rot.y, rot.z, rot.w),
            semantic = semantic,
        )
    }

    private fun extractBareHandPointing(data: HandTrackingData?): Pair<Ray?, Boolean> {
        if (data == null) return null to false

        val rightAim = data.rightAim?.takeIf { it.isReady }
        val leftAim = data.leftAim?.takeIf { it.isReady }
        val preferredAim = rightAim ?: leftAim
        val pinchActive = (data.rightPinch?.let { it.isReady && it.pinchValue > 0.75f } == true) ||
            (data.leftPinch?.let { it.isReady && it.pinchValue > 0.75f } == true)

        if (preferredAim != null) {
            val origin = Vec3(
                preferredAim.aimPose.position.x,
                preferredAim.aimPose.position.y,
                preferredAim.aimPose.position.z,
            )
            val rot = Quat(
                preferredAim.aimPose.rotation.x,
                preferredAim.aimPose.rotation.y,
                preferredAim.aimPose.rotation.z,
                preferredAim.aimPose.rotation.w,
            )
            val dir = SpatialMath.rotate(rot, Vec3.FORWARD)
            return Ray(origin, dir) to pinchActive
        }

        val handPose = data.right ?: data.left ?: return null to pinchActive
        val proximal = runCatching { handPose[HandJoint.Index.INDEX_PROXIMAL] }.getOrNull() ?: return null to pinchActive
        val tip = runCatching { handPose[HandJoint.Index.INDEX_TIP] }.getOrNull() ?: return null to pinchActive
        val origin = Vec3(tip.position.x, tip.position.y, tip.position.z)
        val dir = SpatialMath.normalize(
            Vec3(
                tip.position.x - proximal.position.x,
                tip.position.y - proximal.position.y,
                tip.position.z - proximal.position.z,
            ),
        )
        return Ray(origin, dir) to pinchActive
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun MeshAnchor.toBoxSummary(): MeshBoxSummary {
        val primarySemantic = semantics
            .firstOrNull { it != SemanticLabelType.UNKNOWN && it != SemanticLabelType.FLOOR }
            ?.toContractSemantic()
            ?: semantics.firstOrNull()?.toContractSemantic()
            ?: SemanticClass.UNKNOWN

        val isPlanarSignOrScreen = primarySemantic == SemanticClass.SCREEN ||
            semantics.contains(SemanticLabelType.WALL_ART)

        return MeshBoxSummary(
            id = anchorUUID.toString(),
            center = Vec3(transform.position.x, transform.position.y, transform.position.z),
            size = Vec3(
                boundingBoxSize.x.coerceAtLeast(0.15f),
                boundingBoxSize.y.coerceAtLeast(0.15f),
                boundingBoxSize.z.coerceAtLeast(0.15f),
            ),
            semantic = primarySemantic,
            label = primarySemantic.displayNameZh,
            hasReadableText = isPlanarSignOrScreen,
            isPlanarSurfaceTarget = isPlanarSignOrScreen,
        )
    }

    private fun SemanticLabelType.toContractSemantic(): SemanticClass = when (this) {
        SemanticLabelType.FLOOR -> SemanticClass.FLOOR
        SemanticLabelType.CEILING -> SemanticClass.CEILING
        SemanticLabelType.WALL,
        SemanticLabelType.VIRTUAL_WALL,
        SemanticLabelType.WALL_ART,
        SemanticLabelType.CURTAIN,
        -> SemanticClass.WALL
        SemanticLabelType.DOOR -> SemanticClass.DOOR
        SemanticLabelType.WINDOW -> SemanticClass.WINDOW
        SemanticLabelType.TABLE -> SemanticClass.TABLE
        SemanticLabelType.SOFA -> SemanticClass.SOFA
        SemanticLabelType.CHAIR -> SemanticClass.CHAIR
        SemanticLabelType.HUMAN -> SemanticClass.HUMAN
        SemanticLabelType.COLUMN,
        SemanticLabelType.BEAM,
        -> SemanticClass.COLUMN
        SemanticLabelType.CABINET,
        SemanticLabelType.REFRIGERATOR,
        SemanticLabelType.WASHING_MACHINE,
        SemanticLabelType.AIR_CONDITIONER,
        -> SemanticClass.CABINET
        SemanticLabelType.BED -> SemanticClass.BED
        SemanticLabelType.PLANT -> SemanticClass.PLANT
        SemanticLabelType.SCREEN -> SemanticClass.SCREEN
        SemanticLabelType.STAIRWAY -> SemanticClass.STAIRWAY
        else -> SemanticClass.UNKNOWN
    }
}
