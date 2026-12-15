package com.blindassist.adapter.pico

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RgbaColor
import com.blindassist.contracts.SceneRenderPort
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Vec3
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs

/**
 * PICO SpatialEngine 3D overlay renderer for low-vision MR enhancement.
 * Supports:
 * - Severe Low-Vision 88% Dark-Isolation Dome (`DrawCommand.BackgroundDimmerDome` at +/-7.0m around HMD,
 *   suppressing VST background glare while keeping foreground solid `FILL` high-luminance obstacle volumes
 *   and pure-white rim edges at 100% un-dimmed brightness!)
 * - Path B real-world 3D mesh wireframes (`MeshResource.loadFromMeshAnchor` + `PolygonFillMode.LINE`)
 * - Planar visual target frames (`DrawCommand.PlanarTargetHighlight`)
 * - 3D obstacle wireframe or solid high-luminance volumes (`DrawCommand.HighlightBox`)
 * - Finger / controller pointing lock reticle (`DrawCommand.PointingReticle`)
 */
class PicoEnhancementRenderer : SceneRenderPort, PicoSensingAdapter.MeshAnchorListener {

    companion object {
        private const val TAG = "PicoEnhancementRenderer"
        private const val DIMMER_DIST_M = 7.0f
        private const val DIMMER_SLAB_SPAN_M = 16.0f
        private const val DIMMER_SLAB_THICK_M = 0.08f
    }

    val rootEntity: Entity = Entity()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val activeBoxes = mutableMapOf<String, BoxNode>()
    private var reticleNode: ReticleNode? = null
    private var dimmerNode: DimmerDomeNode? = null

    private val knownAnchors = mutableMapOf<UUID, AnchorMeta>()
    private val meshSurfaceNodes = mutableMapOf<UUID, MeshSurfaceNode>()
    private val meshLoadJobs = mutableMapOf<UUID, Job>()
    private var activeMeshPolicy: DrawCommand.MeshSurfacePolicy? = null

    private data class AnchorMeta(
        val uuid: UUID,
        val center: Vec3,
        val rotation: Quat,
        val semantic: SemanticClass,
    )

    private data class MeshSurfaceNode(
        val entity: ModelEntity,
        val material: UnlitMaterial,
    )

    private data class BoxNode(
        val entity: ModelEntity,
        val material: UnlitMaterial,
        val rimEntity: ModelEntity,
        val rimMaterial: UnlitMaterial,
        var lastPos: Vector3,
        var lastSize: Vector3,
        val isWireframeFootprint: Boolean,
        var lastSeenMs: Long,
    )

    private data class ReticleNode(
        val entity: ModelEntity,
        val material: UnlitMaterial,
    )

    private data class DimmerDomeNode(
        val container: Entity,
        val slabs: List<ModelEntity>,
        val material: UnlitMaterial,
        var lastAlpha: Float,
    )

    /** Keeps the 7m dark-isolation backdrop centered on the wearer's head position. */
    fun updateHeadCenter(headPosition: Vec3) {
        dimmerNode?.container?.components?.get(TransformComponent::class.java)?.setPosition(
            Vector3(headPosition.x, headPosition.y, headPosition.z),
        )
    }

    override fun render(commands: List<DrawCommand>) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyCommandsOnMainThread(commands)
        } else {
            mainHandler.post { applyCommandsOnMainThread(commands) }
        }
    }

    override fun clear() {
        render(emptyList())
    }

    fun release() {
        mainScope.cancel()
        runOnMain {
            clearMeshSurfaceEntities()
            knownAnchors.clear()
            destroyDimmerDome()
            activeBoxes.values.forEach {
                it.rimEntity.destroy()
                it.entity.destroy()
            }
            activeBoxes.clear()
            reticleNode?.entity?.destroy()
            reticleNode = null
            runCatching { rootEntity.destroy() }
        }
    }

    override fun onMeshAnchorUpserted(
        uuid: UUID,
        center: Vec3,
        rotation: Quat,
        semantic: SemanticClass,
    ) {
        runOnMain {
            val meta = AnchorMeta(uuid, center, rotation, semantic)
            knownAnchors[uuid] = meta
            val policy = activeMeshPolicy
            if (policy != null && policy.enabled && shouldRenderAnchor(meta, policy)) {
                scheduleMeshAnchorLoad(meta, policy.wireframeColor)
            } else {
                removeMeshSurfaceNode(uuid)
            }
        }
    }

    override fun onMeshAnchorRemoved(uuid: UUID) {
        runOnMain {
            knownAnchors.remove(uuid)
            removeMeshSurfaceNode(uuid)
        }
    }

    override fun onMeshAnchorsCleared() {
        runOnMain {
            knownAnchors.clear()
            clearMeshSurfaceEntities()
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun applyCommandsOnMainThread(commands: List<DrawCommand>) {
        try {
            val seenBoxIds = mutableSetOf<String>()
            var reticleCommand: DrawCommand.PointingReticle? = null
            var meshPolicy: DrawCommand.MeshSurfacePolicy? = null
            var dimmerCmd: DrawCommand.BackgroundDimmerDome? = null

            for (cmd in commands) {
                when (cmd) {
                    is DrawCommand.BackgroundDimmerDome -> {
                        dimmerCmd = cmd
                    }
                    is DrawCommand.MeshSurfacePolicy -> {
                        meshPolicy = cmd
                    }
                    is DrawCommand.PlanarTargetHighlight -> {
                        seenBoxIds += cmd.id
                        upsertBox(
                            id = cmd.id,
                            center = cmd.center,
                            size = Vec3(
                                cmd.size.x.coerceAtLeast(0.08f),
                                cmd.size.y.coerceAtLeast(0.08f),
                                cmd.size.z.coerceIn(0.02f, 0.12f),
                            ),
                            rgba = cmd.color,
                            wireframe = dimmerCmd?.enabled != true,
                        )
                    }
                    is DrawCommand.HighlightBox -> {
                        seenBoxIds += cmd.id
                        upsertBox(
                            id = cmd.id,
                            center = cmd.center,
                            size = Vec3(
                                cmd.size.x.coerceAtLeast(0.08f),
                                cmd.size.y.coerceAtLeast(0.08f),
                                cmd.size.z.coerceAtLeast(0.08f),
                            ),
                            rgba = cmd.color,
                            wireframe = cmd.wireframe,
                        )
                    }
                    is DrawCommand.PointingReticle -> {
                        reticleCommand = cmd
                    }
                }
            }

            reconcileDimmerDome(dimmerCmd)
            reconcileMeshSurfacePolicy(meshPolicy)

            val nowMs = SystemClock.elapsedRealtime()
            val forceImmediateClear = commands.isEmpty()
            val staleIds = activeBoxes.entries
                .filter { (id, node) ->
                    id !in seenBoxIds && (forceImmediateClear || nowMs - node.lastSeenMs > 850L)
                }
                .map { it.key }
            for (staleId in staleIds) {
                activeBoxes.remove(staleId)?.let {
                    it.rimEntity.destroy()
                    it.entity.destroy()
                }
            }

            if (reticleCommand != null) {
                upsertReticle(reticleCommand)
            } else {
                reticleNode?.entity?.destroy()
                reticleNode = null
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to update 3D enhancement entities: ${t.message}", t)
        }
    }

    private fun reconcileDimmerDome(cmd: DrawCommand.BackgroundDimmerDome?) {
        if (cmd == null || !cmd.enabled) {
            destroyDimmerDome()
            return
        }
        val alpha = cmd.dimAlpha.coerceIn(0.65f, 0.96f)
        val existing = dimmerNode
        if (existing != null) {
            if (abs(existing.lastAlpha - alpha) > 0.01f) {
                existing.material.setBaseColor(Color4(0f, 0f, 0f, alpha))
                existing.lastAlpha = alpha
            }
            return
        }

        val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0f, 0f, 0f, alpha))
        }
        val container = Entity()
        container.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 1.6f, 0f))

        val wallSpecs = listOf(
            Vector3(0f, 0f, -DIMMER_DIST_M) to Vector3(DIMMER_SLAB_SPAN_M, DIMMER_SLAB_SPAN_M, DIMMER_SLAB_THICK_M),
            Vector3(0f, 0f, DIMMER_DIST_M) to Vector3(DIMMER_SLAB_SPAN_M, DIMMER_SLAB_SPAN_M, DIMMER_SLAB_THICK_M),
            Vector3(-DIMMER_DIST_M, 0f, 0f) to Vector3(DIMMER_SLAB_THICK_M, DIMMER_SLAB_SPAN_M, DIMMER_SLAB_SPAN_M),
            Vector3(DIMMER_DIST_M, 0f, 0f) to Vector3(DIMMER_SLAB_THICK_M, DIMMER_SLAB_SPAN_M, DIMMER_SLAB_SPAN_M),
            Vector3(0f, DIMMER_DIST_M, 0f) to Vector3(DIMMER_SLAB_SPAN_M, DIMMER_SLAB_THICK_M, DIMMER_SLAB_SPAN_M),
            Vector3(0f, -DIMMER_DIST_M, 0f) to Vector3(DIMMER_SLAB_SPAN_M, DIMMER_SLAB_THICK_M, DIMMER_SLAB_SPAN_M),
        )
        val slabs = wallSpecs.map { (pos, sz) ->
            ModelEntity(MeshResource.createBox(sz), mat).apply {
                components[TransformComponent::class.java]?.setPosition(pos)
                container.addChild(this)
            }
        }.toMutableList()

        // Minimalist emerald-green ground safe-corridor rails inside 88% dark-isolation dome
        val railMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
            setBaseColor(Color4(0.12f, 0.96f, 0.54f, 0.72f))
        }
        for (railX in listOf(-0.44f, 0.44f)) {
            val rail = ModelEntity(MeshResource.createBox(Vector3(0.032f, 0.012f, 2.25f)), railMat).apply {
                components[TransformComponent::class.java]?.setPosition(Vector3(railX, -1.52f, -2.05f))
                container.addChild(this)
            }
            slabs += rail
        }
        rootEntity.addChild(container)
        dimmerNode = DimmerDomeNode(container, slabs, mat, alpha)
    }

    private fun destroyDimmerDome() {
        dimmerNode?.let { node ->
            node.slabs.forEach { it.destroy() }
            node.container.destroy()
        }
        dimmerNode = null
    }

    private fun reconcileMeshSurfacePolicy(policy: DrawCommand.MeshSurfacePolicy?) {
        activeMeshPolicy = policy
        if (policy == null || !policy.enabled) {
            clearMeshSurfaceEntities()
            return
        }

        val color = Color4(
            policy.wireframeColor.r,
            policy.wireframeColor.g,
            policy.wireframeColor.b,
            policy.wireframeColor.a,
        )

        for ((uuid, meta) in knownAnchors) {
            if (!shouldRenderAnchor(meta, policy)) {
                removeMeshSurfaceNode(uuid)
                continue
            }
            val existing = meshSurfaceNodes[uuid]
            if (existing != null) {
                existing.material.setBaseColor(color)
                applyAnchorTransform(existing.entity, meta)
            } else if (meshLoadJobs[uuid]?.isActive != true) {
                scheduleMeshAnchorLoad(meta, policy.wireframeColor)
            }
        }
    }

    private fun shouldRenderAnchor(
        meta: AnchorMeta,
        policy: DrawCommand.MeshSurfacePolicy,
    ): Boolean {
        if (policy.filterFloorAndCeiling &&
            (meta.semantic == SemanticClass.FLOOR || meta.semantic == SemanticClass.CEILING)
        ) {
            return false
        }
        val distSq = meta.center.x * meta.center.x + meta.center.z * meta.center.z
        val limit = policy.maxRangeM + 1.5f
        return distSq <= limit * limit
    }

    private fun scheduleMeshAnchorLoad(meta: AnchorMeta, rgba: RgbaColor) {
        meshLoadJobs.remove(meta.uuid)?.cancel()
        meshLoadJobs[meta.uuid] = mainScope.launch {
            val loadedMesh = runCatching {
                withContext(Dispatchers.IO) {
                    MeshResource.loadFromMeshAnchor(meta.uuid)
                }
            }.getOrElse { err ->
                Log.w(TAG, "MeshResource.loadFromMeshAnchor(${meta.uuid}) unavailable: ${err.message}")
                return@launch
            }

            val latestMeta = knownAnchors[meta.uuid]
            val policy = activeMeshPolicy
            if (latestMeta == null || policy == null || !policy.enabled || !shouldRenderAnchor(latestMeta, policy)) {
                runCatching { loadedMesh.close() }
                return@launch
            }

            val color = Color4(rgba.r, rgba.g, rgba.b, rgba.a)
            val existing = meshSurfaceNodes[meta.uuid]
            if (existing == null) {
                val material = UnlitMaterial.create().apply {
                    setBaseColor(color)
                    setPolygonFillMode(PolygonFillMode.LINE)
                }
                val entity = ModelEntity(loadedMesh, material)
                applyAnchorTransform(entity, latestMeta)
                rootEntity.addChild(entity)
                meshSurfaceNodes[meta.uuid] = MeshSurfaceNode(entity, material)
            } else {
                existing.material.setBaseColor(color)
                existing.entity.components[ModelComponent::class.java]?.mesh = loadedMesh
                applyAnchorTransform(existing.entity, latestMeta)
            }
        }
    }

    private fun applyAnchorTransform(entity: ModelEntity, meta: AnchorMeta) {
        entity.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(meta.center.x, meta.center.y, meta.center.z))
            setQuaternion(
                com.pico.spatial.core.math.Quat(
                    meta.rotation.x,
                    meta.rotation.y,
                    meta.rotation.z,
                    meta.rotation.w,
                ),
            )
        }
    }

    private fun removeMeshSurfaceNode(uuid: UUID) {
        meshLoadJobs.remove(uuid)?.cancel()
        meshSurfaceNodes.remove(uuid)?.entity?.destroy()
    }

    private fun clearMeshSurfaceEntities() {
        meshLoadJobs.values.forEach { it.cancel() }
        meshLoadJobs.clear()
        meshSurfaceNodes.values.forEach { it.entity.destroy() }
        meshSurfaceNodes.clear()
    }

    private fun upsertBox(
        id: String,
        center: Vec3,
        size: Vec3,
        rgba: RgbaColor,
        wireframe: Boolean,
    ) {
        // Minimalist unobstructed rendering:
        // - In wireframe mode (Sighted Tester & Low-Vision Contour), render a sleek ground-contact footprint pad
        //   + low-profile perimeter collar at the base of the obstacle instead of a full-height diagonal-mesh cube,
        //   leaving the upper 95% of the real person/chair/sign completely unobstructed.
        // - In solid mode (Severe 88% Dark Isolation), render the full-height luminous obstacle volume + pure-white rim.
        val baseThickness = size.y.coerceAtMost(0.048f).coerceAtLeast(0.024f)
        val effectiveSize = if (wireframe) {
            Vector3(size.x, baseThickness, size.z)
        } else {
            Vector3(size.x, size.y, size.z)
        }
        val rimSize = Vector3(
            effectiveSize.x + 0.018f,
            effectiveSize.y + if (wireframe) 0.008f else 0.016f,
            effectiveSize.z + 0.018f,
        )
        val effectivePos = if (wireframe) {
            Vector3(center.x, center.y - size.y * 0.5f + baseThickness * 0.5f, center.z)
        } else {
            Vector3(center.x, center.y, center.z)
        }

        val bodyColor = if (wireframe) {
            Color4(rgba.r, rgba.g, rgba.b, 0.36f)
        } else {
            Color4(rgba.r, rgba.g, rgba.b, 1.0f)
        }
        val rimColor = if (wireframe) {
            Color4(rgba.r, rgba.g, rgba.b, 0.96f)
        } else {
            Color4(1f, 1f, 1f, 1f)
        }

        val existing = activeBoxes[id]
        if (existing != null && existing.isWireframeFootprint != wireframe) {
            existing.rimEntity.destroy()
            existing.entity.destroy()
            activeBoxes.remove(id)
        }

        val nowMs = SystemClock.elapsedRealtime()
        val current = activeBoxes[id]
        if (current == null) {
            val mesh = MeshResource.createBox(effectiveSize)
            val blend = if (wireframe) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE
            val material = UnlitMaterial.create(blend).apply {
                setBaseColor(bodyColor)
                setPolygonFillMode(PolygonFillMode.FILL)
            }
            val entity = ModelEntity(mesh, material).apply {
                components[TransformComponent::class.java]?.setPosition(effectivePos)
            }
            val rimMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(rimColor)
                setPolygonFillMode(PolygonFillMode.LINE)
            }
            val rimEntity = ModelEntity(MeshResource.createBox(rimSize), rimMat).apply {
                components[TransformComponent::class.java]?.setPosition(effectivePos)
            }
            rootEntity.addChild(entity)
            rootEntity.addChild(rimEntity)
            activeBoxes[id] = BoxNode(entity, material, rimEntity, rimMat, effectivePos, effectiveSize, wireframe, nowMs)
        } else {
            current.lastSeenMs = nowMs
            current.material.setBaseColor(bodyColor)
            current.rimMaterial.setBaseColor(rimColor)

            // Smooth small sub-voxel position & size jitter so 3D spatial markers never vibrate
            val prevPos = current.lastPos
            val dx = effectivePos.x - prevPos.x
            val dy = effectivePos.y - prevPos.y
            val dz = effectivePos.z - prevPos.z
            val smoothedPos = if (dx * dx + dy * dy + dz * dz < 0.36f) {
                Vector3(
                    prevPos.x * 0.62f + effectivePos.x * 0.38f,
                    prevPos.y * 0.62f + effectivePos.y * 0.38f,
                    prevPos.z * 0.62f + effectivePos.z * 0.38f,
                )
            } else {
                effectivePos
            }
            current.lastPos = smoothedPos

            val prevSz = current.lastSize
            val smoothedSize = if (abs(effectiveSize.x - prevSz.x) < 0.40f && abs(effectiveSize.z - prevSz.z) < 0.40f) {
                Vector3(
                    prevSz.x * 0.65f + effectiveSize.x * 0.35f,
                    prevSz.y * 0.65f + effectiveSize.y * 0.35f,
                    prevSz.z * 0.65f + effectiveSize.z * 0.35f,
                )
            } else {
                effectiveSize
            }
            if (sizeChanged(current.lastSize, smoothedSize)) {
                val smoothedRim = Vector3(
                    smoothedSize.x + 0.018f,
                    smoothedSize.y + if (wireframe) 0.008f else 0.016f,
                    smoothedSize.z + 0.018f,
                )
                current.entity.components[ModelComponent::class.java]?.mesh = MeshResource.createBox(smoothedSize)
                current.rimEntity.components[ModelComponent::class.java]?.mesh = MeshResource.createBox(smoothedRim)
                current.lastSize = smoothedSize
            }
            current.entity.components[TransformComponent::class.java]?.setPosition(smoothedPos)
            current.rimEntity.components[TransformComponent::class.java]?.setPosition(smoothedPos)
        }
    }

    private fun upsertReticle(cmd: DrawCommand.PointingReticle) {
        val color = Color4(cmd.color.r, cmd.color.g, cmd.color.b, 1.0f)
        val existing = reticleNode
        if (existing == null) {
            val mesh = MeshResource.createSphere(cmd.radiusM.coerceAtLeast(0.02f))
            val material = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
            }
            val entity = ModelEntity(mesh, material).apply {
                components[TransformComponent::class.java]?.setPosition(
                    Vector3(cmd.position.x, cmd.position.y, cmd.position.z),
                )
            }
            rootEntity.addChild(entity)
            reticleNode = ReticleNode(entity, material)
        } else {
            existing.material.setBaseColor(color)
            existing.entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(cmd.position.x, cmd.position.y, cmd.position.z),
            )
        }
    }

    private fun sizeChanged(a: Vector3, b: Vector3): Boolean =
        abs(a.x - b.x) > 0.03f ||
            abs(a.y - b.y) > 0.03f ||
            abs(a.z - b.z) > 0.03f
}
