package com.blindassist.adapter.pico

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.blindassist.contracts.AssistantHands
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.FrameAccessDomain
import com.blindassist.contracts.FrameRef
import com.blindassist.contracts.FrameRegistration
import com.blindassist.contracts.ImageProjection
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
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.RegisteredGround
import com.blindassist.geometry.SceneSurfaces
import com.blindassist.geometry.SpatialMath
import com.blindassist.geometry.TriangleSurface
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * PICO Spatial SDK 6.3 sensing adapter implementing [SensorInputPort].
 * - Automatically activates MeshTrackingManager, HandTrackingProvider, and permission-bound VST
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
    }

    private val stateLock = Any()
    private data class Scan(val box: MeshBoxSummary, val surface: TriangleSurface?)
    private val meshBoxes = ConcurrentHashMap<UUID, Scan>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var meshJob: Job? = null
    private var meshStarted = false
    private var retryMeshAtNs = 0L
    private var meshRunningLastPoll = false
    private var handProvider: HandTrackingProvider? = null
    private var controllerProvider: ControllerTrackingProvider? = null

    private val poses = PoseHistory()
    private val camera = PicoCameraReadback(context, poses) { worldEpoch }
    private val spatialCamera = SpatialMlCamera(context, scope, poses, { worldEpoch }) {
        sensorsRequested && hasPermission(PERMISSION_CAMERA)
    }

    @Volatile private var panelFocal: Pair<Float, Float>? = null
    @Volatile private var externalExposure: Exposure? = null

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

    @Volatile
    private var prevControllerMenuPressed: Boolean = false

    @Volatile
    private var prevMenuTriggerPressed: Boolean = false

    @Volatile
    private var controllerMenuOpen: Boolean = false

    /**
     * Rising-edge callback invoked whenever the user presses Left X or Right A on a PICO controller
     * for hands-free Push-To-Talk voice control across all input modes.
     */
    @Volatile
    var onControllerVoicePttPressed: (() -> Unit)? = null

    /**
     * Rising-edge callback invoked whenever the user presses Left Y or Right B on a PICO controller
     * to open or dismiss the accessible control dock.
     */
    @Volatile
    var onControllerMenuTogglePressed: (() -> Unit)? = null

    /**
     * Rising-edge callback invoked when the user pulls either controller Trigger while [controllerMenuOpen] is active.
     */
    @Volatile
    var onControllerMenuConfirmPressed: (() -> Unit)? = null

    @Volatile
    private var worldEpoch: Long = 1L

    private val thumbstickRate = ThumbstickSpeechRate()
    private val thumbstickMenu = ThumbstickMenuStepper()
    private val rateSteps = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val speechRateSteps: Flow<Int> = rateSteps
    private val menuSteps = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val menuFocusSteps: Flow<Int> = menuSteps
    private val menuValueSteps = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val menuValueAdjustSteps: Flow<Int> = menuValueSteps

    fun setControllerMenuOpen(open: Boolean) {
        if (controllerMenuOpen != open) {
            controllerMenuOpen = open
            thumbstickMenu.reset()
            thumbstickRate.reset()
            val act = latestControllerAction
            prevMenuTriggerPressed = act?.let {
                it.left.triggerPressed || it.left.triggerValue > .72f ||
                    it.right.triggerPressed || it.right.triggerValue > .72f
            } == true
        }
    }

    @Volatile
    private var panelOwnsPinch = false
    @Volatile
    private var panelReleasedNs = 0L

    /** A click on a SpatialUI control is consumed by that control, never by the free-space gesture. */
    fun setPanelPressed(pressed: Boolean) {
        if (!pressed) panelReleasedNs = SystemClock.elapsedRealtimeNanos()
        panelOwnsPinch = pressed
    }

    private val controllerActionListener =
        ControllerTrackingProvider.ControllerActionListener { actionData ->
            latestControllerAction = actionData
            val left = actionData.left
            val right = actionData.right
            val pttNow = left.xButtonPressed || right.aButtonPressed
            if (pttNow && !prevControllerPttPressed) {
                onControllerVoicePttPressed?.invoke()
            }
            prevControllerPttPressed = pttNow

            val menuToggleNow = left.yButtonPressed || right.bButtonPressed
            if (menuToggleNow && !prevControllerMenuPressed) {
                onControllerMenuTogglePressed?.invoke()
            }
            prevControllerMenuPressed = menuToggleNow

            val triggerNow = left.triggerPressed || left.triggerValue > .72f ||
                right.triggerPressed || right.triggerValue > .72f
            if (controllerMenuOpen) {
                if (triggerNow && !prevMenuTriggerPressed) {
                    onControllerMenuConfirmPressed?.invoke()
                }
                prevMenuTriggerPressed = triggerNow
                thumbstickMenu.update2D(
                    left.thumbstickValue.x, left.thumbstickValue.y,
                    right.thumbstickValue.x, right.thumbstickValue.y,
                )?.let { step ->
                    when (step.axis) {
                        ThumbstickMenuStepper.Axis.HORIZONTAL -> menuSteps.tryEmit(step.delta)
                        ThumbstickMenuStepper.Axis.VERTICAL -> menuValueSteps.tryEmit(step.delta)
                    }
                }
            } else {
                prevMenuTriggerPressed = triggerNow
                thumbstickRate.update(
                    left.thumbstickPressed, left.thumbstickValue.x, left.thumbstickValue.y,
                    right.thumbstickPressed, right.thumbstickValue.x, right.thumbstickValue.y,
                    occupied = pttNow || menuToggleNow || left.triggerPressed || right.triggerPressed || left.gripPressed || right.gripPressed,
                )?.let { rateSteps.tryEmit(it) }
            }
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
        if (!sensorsRequested) return
        val p = pose.position
        val q = pose.rotation
        if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite() ||
            q.x * q.x + q.y * q.y + q.z * q.z + q.w * q.w !in .98f..1.02f
        ) return
        synchronized(stateLock) {
            if (!sensorsRequested) return
            if (poses.add(SystemClock.elapsedRealtimeNanos(), pose)) invalidateWorld(clearPoses = false)
            latestHeadPose = pose
        }
    }

    fun updateViewport(widthM: Float, heightM: Float, distanceM: Float) {
        if (widthM > 0f && heightM > 0f && distanceM > 0f) panelFocal = distanceM / widthM to distanceM / heightM
    }

    /** A calibrated external readback can supersede the approximate headset optical axis. */
    fun submitCapturedImage(frame: CapturedImageFrame?, projection: ImageProjection? = null) {
        externalExposure = frame?.takeIf { sensorsRequested && hasPermission(PERMISSION_CAMERA) }
            ?.let { Exposure(it, projection) }
    }

    fun onRecentered() = synchronized(stateLock) { invalidateWorld() }

    /** Detach the old subscriber before reloading anchors in the next Stage coordinate system. */
    private fun invalidateWorld(clearPoses: Boolean = true) {
        worldEpoch++
        if (clearPoses) poses.clear()
        externalExposure = null
        spatialCamera.stop()
        camera.stop()
        meshJob?.cancel()
        meshJob = null
        meshBoxes.clear()
        latestMeshUpdateNs = 0L
        meshAnchorListener?.onMeshAnchorsCleared()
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

        val now = SystemClock.elapsedRealtimeNanos()
        if (!hasSpatialPerm && meshStarted) {
            runCatching { MeshTrackingManager.stop() }
            meshStarted = false
        }
        if (hasSpatialPerm && !meshStarted && now >= retryMeshAtNs) {
            try {
                MeshTrackingManager.start()
                meshStarted = true
            } catch (t: Exception) {
                retryMeshAtNs = now + 3_000_000_000L
                Log.w(TAG, "Mesh tracking unavailable: ${t.javaClass.simpleName}")
            }
        }
        val status = if (meshStarted) runCatching { MeshTrackingManager.state }.getOrNull() else null
        val meshRunning = status == TrackingState.RUNNING
        if (!meshRunning && meshRunningLastPoll) invalidateWorld()
        meshRunningLastPoll = meshRunning
        if (status == TrackingState.STOPPED || status == TrackingState.INVALID) {
            runCatching { MeshTrackingManager.stop() }
            meshStarted = false
            retryMeshAtNs = now + 1_000_000_000L
        }
        if (meshRunning) {
            meshWasRunning = true
            if (meshJob?.isActive != true && now >= retryMeshAtNs) {
                val epoch = worldEpoch
                meshJob = scope.launch { observeMesh(epoch) }
            }
        }
        if (!hasHandPerm && handProvider != null) {
            runCatching { handProvider?.stop() }
            handProvider = null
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

        _capabilities.value = _capabilities.value.copy(
            hasSpatialMesh = meshRunning,
            hasHandTracking = hasHandPerm && handProvider != null,
        )
    }

    fun stopSensors(keepControllerButtonWatch: Boolean = true) = synchronized(stateLock) {
        sensorsRequested = false
        meshWasRunning = false
        meshRunningLastPoll = false
        invalidateWorld()
        if (meshStarted) runCatching { MeshTrackingManager.stop() }
        meshStarted = false
        retryMeshAtNs = 0L
        if (!keepControllerButtonWatch) {
            runCatching {
                controllerProvider?.removeControllerActionListener(controllerActionListener)
                controllerProvider?.stop()
            }
            controllerProvider = null
            latestControllerAction = null
            prevControllerPttPressed = false
            prevControllerMenuPressed = false
            prevMenuTriggerPressed = false
            thumbstickRate.reset()
            thumbstickMenu.reset()
        }
        runCatching { handProvider?.stop() }
        handProvider = null
        _capabilities.value = _capabilities.value.copy(
            hasSpatialMesh = false, hasHandTracking = false, hasCameraReadback = false,
        )
    }

    fun release() {
        stopSensors(keepControllerButtonWatch = false)
        scope.cancel()
    }

    override val frames: Flow<SensorFrame> = flow {
        var frameId = 0L
        var inputEpoch = -1L
        val aimPolicy = PicoAimPolicy()
        var handSample: HandTrackingData? = null
        var handSampleNs = 0L
        var groundNs = 0L
        var groundPose = Pose.IDENTITY
        var ground = emptyList<com.blindassist.contracts.GroundSlice>()
        while (true) {
            if (sensorsRequested) ensureProvidersStarted()
            val nowNs = SystemClock.elapsedRealtimeNanos()
            val stamp = Stamp(++frameId, nowNs, worldEpoch)
            if (inputEpoch != worldEpoch) {
                aimPolicy.reset()
                inputEpoch = worldEpoch
                groundNs = 0L
                ground = emptyList()
            }
            val pose = poses.at(nowNs, 300_000_000L)
            val hasSpatialPerm = hasPermission(PERMISSION_SPATIAL_DATA)
            val meshState = runCatching { MeshTrackingManager.state }.getOrNull()
            val running = hasSpatialPerm && meshState == TrackingState.RUNNING
            val meshFresh = running && latestMeshUpdateNs > 0L && nowNs - latestMeshUpdateNs in 0L..3_000_000_000L
            val health = when {
                !sensorsRequested || pose == null || meshWasRunning && !running -> TrackingHealth.LOST
                meshFresh && meshBoxes.isNotEmpty() -> TrackingHealth.TRACKING
                else -> TrackingHealth.LIMITED
            }
            if (health == TrackingHealth.LOST) aimPolicy.reset()
            val head = pose ?: latestHeadPose
            val scans = if (meshFresh && health != TrackingHealth.LOST) meshBoxes.values.toList() else emptyList()
            val permitted = sensorsRequested && hasPermission(PERMISSION_CAMERA)
            val external = externalExposure?.takeIf {
                permitted && it.pixels.stamp.worldEpoch == stamp.worldEpoch && nowNs - it.pixels.stamp.timeNs in 0L..500_000_000L
            }
            if (external == null) externalExposure = null
            val live = synchronized(stateLock) {
                val read = sensorsRequested && permitted && external == null && health != TrackingHealth.LOST
                if (!read) {
                    spatialCamera.stop()
                    camera.poll(false, nowNs)
                } else {
                    val vst = spatialCamera.poll(nowNs)
                    // Never open two camera providers concurrently. Only a device
                    // exposing a permission-granted outward Camera2 lens can fall back.
                    if (spatialCamera.useCamera2()) camera.poll(true, nowNs) else vst
                }
            }
            val candidate = external ?: live
            val exposure = candidate?.takeIf {
                health != TrackingHealth.LOST && (it.projection == null || ImageSpace.near(it.projection.pose, head, .22f, .990f))
            }
            val captured = exposure?.pixels
            val projection = exposure?.projection
            val meshSnapshot = if (scans.isNotEmpty()) MeshSnapshot(
                Stamp(frameId, latestMeshUpdateNs.takeIf { it in 1..nowNs } ?: nowNs, stamp.worldEpoch),
                scans.map { item ->
                    val box = item.box
                    if (projection != null) box.copy(imageRoi = ImageSpace.projectBox(projection, box)) else box
                },
            ) else null

            val controllers = runCatching { controllerProvider?.latestData }.getOrNull()
            val currentHands = if (hasPermission(PERMISSION_HAND_TRACKING)) {
                runCatching { handProvider?.latestData }.getOrNull()
            } else null
            if (currentHands !== handSample) {
                handSample = currentHands
                handSampleNs = nowNs
            }
            // A provider can keep returning its last packet after tracking stops.
            val hands = currentHands?.takeIf { nowNs - handSampleNs in 0L..200_000_000L }
            val leftPinchVal = hands?.leftPinch?.takeIf { p -> p.isReady }?.pinchValue
            val rightPinchVal = hands?.rightPinch?.takeIf { p -> p.isReady }?.pinchValue
            val dualPinching = (leftPinchVal ?: 0f) >= 0.62f && (rightPinchVal ?: 0f) >= 0.62f
            val suppressedByPanel = !dualPinching && (panelOwnsPinch || nowNs - panelReleasedNs < 300_000_000L)
            val assistantHands = hands?.takeUnless {
                suppressedByPanel || prevControllerPttPressed
            }?.let {
                AssistantHands(
                    left = leftPinchVal,
                    right = rightPinchVal,
                    leftLocalPos = localHandPinchPos(head, it, right = false),
                    rightLocalPos = localHandPinchPos(head, it, right = true),
                )
            }
            val actions = latestControllerAction
            val mode = when {
                controllers?.left != null && controllers.right != null -> ControllerMode.DUAL
                controllers?.left != null -> ControllerMode.SINGLE_LEFT
                controllers?.right != null -> ControllerMode.SINGLE_RIGHT
                else -> ControllerMode.NONE
            }
            val aim = if (health == TrackingHealth.LOST) null else aimPolicy.choose(
                head, nowNs, buildList {
                    controller(controllers, actions, true)?.let(::add)
                    controller(controllers, actions, false)?.let(::add)
                    bareHand(aimPolicy, hands, true, nowNs)?.let(::add)
                    bareHand(aimPolicy, hands, false, nowNs)?.let(::add)
                },
            )
            val beam = aim?.ray ?: Ray(head.position, SpatialMath.rotate(head.rotation, Vec3.FORWARD))
            val surfaces = scans.mapNotNull { it.surface }
            val scene = if (surfaces.isEmpty()) null else SceneSurfaces(surfaces)
            val hit = scene?.nearest(beam)
            if (scans.isEmpty()) {
                ground = emptyList()
                groundNs = 0L
            } else if (nowNs - groundNs >= 200_000_000L || !ImageSpace.near(groundPose, head)) {
                ground = RegisteredGround.sample(head, surfaces)
                groundNs = nowNs
                groundPose = head
            }
            val viewport = panelFocal?.let { (fx, fy) -> ImageProjection(head, fx, fy, .5f, .5f) }
            _capabilities.value = _capabilities.value.copy(hasCameraReadback = captured != null)
            if (stamp.worldEpoch != worldEpoch) continue
            emit(SensorFrame(
                stamp = stamp, headPose = head, meshSnapshot = meshSnapshot, health = health,
                pointingRay = aim?.ray, pointingSource = aim?.source ?: PointingSource.NONE,
                assistantHands = assistantHands, controllerMode = mode,
                primaryTriggerActive = aim?.primary == true, secondaryTriggerActive = aim?.secondary == true,
                voicePttButtonActive = onControllerVoicePttPressed == null && prevControllerPttPressed,
                capturedImage = captured,
                imageRef = captured?.let {
                    FrameRef("pico_cam_${it.stamp.frameId}", it.stamp, it.width, it.height, FrameAccessDomain.READBACK_ALLOWED)
                },
                registration = FrameRegistration(
                    camera = projection, raycastPerformed = aim != null, surfaceHit = hit.takeIf { aim != null },
                    viewport = viewport, ground = ground, rangeHit = hit, surfaces = scene,
                    cameraAwaitingPose = permitted && health != TrackingHealth.LOST && projection == null &&
                        (candidate != null || spatialCamera.awaitingPose(nowNs)),
                ),
            ))
            delay(pollIntervalMs)
        }
    }.buffer(0).flowOn(Dispatchers.Default)

    private fun controller(data: ControllerTrackingData?, actions: ControllerActionData?, right: Boolean): AimInput? {
        val pose = (if (right) data?.right else data?.left) ?: return null
        val position = pose.position
        val q = pose.rotation
        val action = if (right) actions?.right else actions?.left
        return AimInput(
            ray = Ray(Vec3(position.x, position.y, position.z), SpatialMath.rotate(Quat(q.x, q.y, q.z, q.w), Vec3.FORWARD)),
            right = right, source = PointingSource.CONTROLLER,
            primary = !controllerMenuOpen && action?.let { it.triggerPressed || it.triggerValue > .72f } == true,
            secondary = action?.let { it.gripPressed || it.gripValue > .72f } == true,
        )
    }

    private fun localHandPinchPos(head: Pose, data: HandTrackingData, right: Boolean): Vec3? {
        val pinch = if (right) data.rightPinch else data.leftPinch
        val worldFromPinch = pinch?.takeIf { it.isReady }?.pinchPose?.position?.let { p ->
            Vec3(p.x, p.y, p.z).takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
        }
        val worldPos = worldFromPinch ?: (if (right) data.right else data.left)?.let { joints ->
            runCatching {
                joints[HandJoint.Index.INDEX_TIP].position.let { p ->
                    Vec3(p.x, p.y, p.z).takeIf { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() }
                }
            }.getOrNull()
        }
        return worldPos?.let { ImageSpace.local(head, it) }
    }

    private fun bareHand(policy: PicoAimPolicy, data: HandTrackingData?, right: Boolean, now: Long): AimInput? {
        if (data == null) return null
        val pose = if (right) data.right else data.left
        val aim = if (right) data.rightAim else data.leftAim
        val pinch = if (right) data.rightPinch else data.leftPinch
        val ray = aim?.takeIf { it.isReady }?.aimPose?.let {
            val p = it.position
            val q = it.rotation
            Ray(Vec3(p.x, p.y, p.z), SpatialMath.rotate(Quat(q.x, q.y, q.z, q.w), Vec3.FORWARD))
        }
        val finger = pose?.let {
            runCatching {
                fun joint(index: HandJoint.Index) = it[index].position.let { p -> Vec3(p.x, p.y, p.z) }
                FingerPose(
                    joint(HandJoint.Index.WRIST), joint(HandJoint.Index.INDEX_PROXIMAL),
                    joint(HandJoint.Index.INDEX_INTERMEDIATE), joint(HandJoint.Index.INDEX_TIP),
                    joint(HandJoint.Index.MIDDLE_TIP), joint(HandJoint.Index.RING_TIP),
                )
            }.getOrNull()
        }
        return policy.hand(right, finger, ray, pinch?.takeIf { it.isReady }?.pinchValue ?: 0f, now)
            ?.takeUnless { it.pinch }
    }

    /**
     * Subscribe before the full read so changes arriving while it suspends are queued.
     * A quiet stream is revalidated from the SDK instead of re-stamping a cached mesh.
     */
    private suspend fun observeMesh(epoch: Long) = kotlinx.coroutines.coroutineScope {
        val updates = MeshTrackingManager.anchorUpdates()
            .catch { Log.w(TAG, "Mesh update failed: ${it.javaClass.simpleName}") }
            .produceIn(this)
        try {
            var refresh = true
            while (isActive && worldEpoch == epoch && sensorsRequested) {
                if (refresh) {
                    val anchors = withTimeoutOrNull(2_000L) { MeshTrackingManager.loadAllAnchors() }
                    if (anchors != null) {
                        val ids = anchors.mapTo(mutableSetOf()) { it.anchorUUID }
                        for (anchor in anchors) {
                            if (!isActive || epoch != worldEpoch) return@coroutineScope
                            upsertAnchor(epoch, anchor)
                        }
                        synchronized(stateLock) {
                            if (epoch != worldEpoch) return@coroutineScope
                            for (id in meshBoxes.keys.filterNot { it in ids }) removeAnchor(id)
                            latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
                        }
                    }
                }
                val event = withTimeoutOrNull(1_800L) { updates.receiveCatching() }
                refresh = event == null
                if (event == null) continue
                val update = event.getOrNull() ?: break
                when (update.event) {
                    AnchorUpdate.Event.ADDED, AnchorUpdate.Event.UPDATED, AnchorUpdate.Event.LOADED ->
                        upsertAnchor(epoch, update.anchor)
                    AnchorUpdate.Event.REMOVED -> synchronized(stateLock) {
                        if (epoch == worldEpoch) removeAnchor(update.anchor.anchorUUID)
                    }
                    AnchorUpdate.Event.UNKNOWN -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Mesh stream unavailable: ${e.javaClass.simpleName}")
        } finally {
            updates.cancel()
            synchronized(stateLock) {
                if (epoch == worldEpoch && sensorsRequested) {
                    retryMeshAtNs = SystemClock.elapsedRealtimeNanos() + 1_000_000_000L
                    invalidateWorld()
                }
            }
        }
    }

    private fun upsertAnchor(epoch: Long, anchor: MeshAnchor) {
        val scan = anchor.toScan()
        synchronized(stateLock) {
            if (epoch != worldEpoch || !sensorsRequested) return
            val previous = meshBoxes.put(anchor.anchorUUID, scan)
            latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
            if (previous?.box != scan.box) notifyAnchorUpserted(anchor, scan.box.semantic)
        }
    }

    private fun removeAnchor(id: UUID) {
        meshBoxes.remove(id)
        latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
        meshAnchorListener?.onMeshAnchorRemoved(id)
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

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun MeshAnchor.toScan(): Scan {
        val primarySemantic = semantics
            .firstOrNull { it != SemanticLabelType.UNKNOWN && it != SemanticLabelType.FLOOR }
            ?.toContractSemantic()
            ?: semantics.firstOrNull()?.toContractSemantic()
            ?: SemanticClass.UNKNOWN

        val isPlanarSignOrScreen = primarySemantic == SemanticClass.SCREEN ||
            semantics.contains(SemanticLabelType.WALL_ART)

        val box = MeshBoxSummary(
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
        val rotation = transform.quaternion
        val pose = Pose(box.center, Quat(rotation.x, rotation.y, rotation.z, rotation.w))
        val surface = runCatching {
            TriangleSurface.create(box, pose, vertices.map { Vec3(it.x, it.y, it.z) }, indices)
        }.getOrNull()
        return Scan(surface?.bounds ?: box, surface)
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
