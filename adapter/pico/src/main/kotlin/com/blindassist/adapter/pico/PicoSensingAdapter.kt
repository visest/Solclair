package com.blindassist.adapter.pico

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PlatformCapabilities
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
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * PICO Spatial SDK 6.3 sensing adapter implementing [SensorInputPort].
 * Isolates all PICO-specific MeshTrackingManager and HandTrackingProvider calls behind
 * standard contracts so business modules remain 100% platform-agnostic.
 */
class PicoSensingAdapter(
    private val context: Context,
    private val pollIntervalMs: Long = 50L,
) : SensorInputPort {

    companion object {
        private const val TAG = "PicoSensingAdapter"
        const val PERMISSION_SPATIAL_DATA = "com.picovr.permission.SPATIAL_DATA"
        const val PERMISSION_HAND_TRACKING = "com.picovr.permission.HAND_TRACKING"
    }

    private val meshBoxes = ConcurrentHashMap<UUID, MeshBoxSummary>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var meshJob: Job? = null
    private var handProvider: HandTrackingProvider? = null

    @Volatile
    private var latestHeadPose: Pose = Pose(Vec3(0f, 1.6f, 0f))

    @Volatile
    private var latestMeshUpdateNs: Long = 0L

    @Volatile
    private var worldEpoch: Long = 1L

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

    fun onRecentered() {
        worldEpoch += 1L
    }

    fun startSensors() {
        val hasSpatialPerm = hasPermission(PERMISSION_SPATIAL_DATA)
        val hasHandPerm = hasPermission(PERMISSION_HAND_TRACKING)

        if (hasSpatialPerm && meshJob == null) {
            try {
                meshJob = scope.launch {
                    MeshTrackingManager.anchorUpdates().collect { update ->
                        handleMeshUpdate(update)
                    }
                }
                MeshTrackingManager.start()
                scope.launch {
                    if (MeshTrackingManager.state == TrackingState.RUNNING) {
                        MeshTrackingManager.loadAllAnchors().forEach { anchor ->
                            meshBoxes[anchor.anchorUUID] = anchor.toBoxSummary()
                        }
                        latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "MeshTrackingManager unavailable in current runtime: ${t.message}")
            }
        }

        if (hasHandPerm && handProvider == null) {
            try {
                handProvider = HandTrackingProvider().also { it.start() }
            } catch (t: Throwable) {
                Log.w(TAG, "HandTrackingProvider unavailable in current runtime: ${t.message}")
            }
        }

        _capabilities.value = _capabilities.value.copy(
            hasSpatialMesh = hasSpatialPerm && MeshTrackingManager.state == TrackingState.RUNNING,
            hasHandTracking = hasHandPerm && handProvider != null,
        )
    }

    fun stopSensors() {
        meshJob?.cancel()
        meshJob = null
        runCatching { MeshTrackingManager.stop() }
        runCatching { handProvider?.stop() }
        handProvider = null
        meshBoxes.clear()
    }

    fun release() {
        stopSensors()
        scope.cancel()
    }

    override val frames: Flow<SensorFrame> = flow {
        var frameId = 0L
        while (true) {
            frameId += 1L
            val nowNs = SystemClock.elapsedRealtimeNanos()
            val stamp = Stamp(frameId = frameId, timeNs = nowNs, worldEpoch = worldEpoch)

            val meshList = meshBoxes.values.toList()
            val meshSnapshot = if (meshList.isNotEmpty()) {
                MeshSnapshot(
                    stamp = Stamp(frameId, latestMeshUpdateNs.takeIf { it > 0L } ?: nowNs, worldEpoch),
                    boxes = meshList,
                )
            } else {
                null
            }

            val handData = runCatching { handProvider?.latestData }.getOrNull()
            val (ray, pinch) = extractPointing(handData)

            val health = when {
                !hasPermission(PERMISSION_SPATIAL_DATA) -> TrackingHealth.LIMITED
                MeshTrackingManager.state == TrackingState.RUNNING && meshSnapshot != null -> TrackingHealth.TRACKING
                else -> TrackingHealth.LIMITED
            }

            emit(
                SensorFrame(
                    stamp = stamp,
                    headPose = latestHeadPose,
                    meshSnapshot = meshSnapshot,
                    pointingRay = ray,
                    pinchActive = pinch,
                    health = health,
                ),
            )
            delay(pollIntervalMs)
        }
    }

    private fun handleMeshUpdate(update: AnchorUpdate<MeshAnchor>) {
        when (update.event) {
            AnchorUpdate.Event.ADDED,
            AnchorUpdate.Event.UPDATED,
            AnchorUpdate.Event.LOADED,
            -> {
                meshBoxes[update.anchor.anchorUUID] = update.anchor.toBoxSummary()
                latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
            }
            AnchorUpdate.Event.REMOVED -> {
                meshBoxes.remove(update.anchor.anchorUUID)
                latestMeshUpdateNs = SystemClock.elapsedRealtimeNanos()
            }
            AnchorUpdate.Event.UNKNOWN -> Unit
        }
    }

    private fun extractPointing(data: HandTrackingData?): Pair<Ray?, Boolean> {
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

        // Fallback: index finger proximal -> tip vector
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
