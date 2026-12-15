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
        val container: Entity,
        val puffs: List<ModelEntity>,
        val coreMaterial: UnlitMaterial,
        val haloMaterial: UnlitMaterial,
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
            activeBoxes.values.forEach { node ->
                node.puffs.forEach { it.destroy() }
                node.container.destroy()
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
                        // Full-silhouette Luminous Cloud-Contour Envelopes render on the crisp anti-aliased
                        // spatial viewport overlay, avoiding dark-premultiplied 3D alpha sphere artifacts.
                    }
                    is DrawCommand.HighlightBox -> {
                        // Rendered by LuminousCloudContourOverlay with 98%-luminance scalloped Bézier cloud arcs.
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
                activeBoxes.remove(staleId)?.let { node ->
                    node.puffs.forEach { it.destroy() }
                    node.container.destroy()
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
        // Organic 3D Cloud-Puff Halo Cluster (replaces harsh rigid createBox / diagonal wireframe lines):
        // Renders a soft ground-hugging luminous cloud cushion of overlapping translucent spheres in 3D space,
        // while the full-silhouette scalloped Cloud-Contour Envelope wraps 100% of the object's viewport contour.
        val floorY = center.y - size.y * 0.5f + 0.06f
        val effectivePos = Vector3(center.x, floorY, center.z)
        val effectiveSize = Vector3(
            size.x.coerceIn(0.24f, 1.80f),
            size.y.coerceIn(0.24f, 1.95f),
            size.z.coerceIn(0.24f, 1.60f),
        )

        // High-luminance pastel pearl core + soft dawn halo (never opaque brick yellow!)
        val coreAlpha = if (wireframe) 0.26f else 0.52f
        val haloAlpha = if (wireframe) 0.14f else 0.30f
        val coreColor = Color4(
            (rgba.r * 0.45f + 0.55f).coerceIn(0f, 1f),
            (rgba.g * 0.45f + 0.54f).coerceIn(0f, 1f),
            (rgba.b * 0.45f + 0.53f).coerceIn(0f, 1f),
            coreAlpha,
        )
        val haloColor = Color4(rgba.r, rgba.g, rgba.b, haloAlpha)

        val existing = activeBoxes[id]
        if (existing != null && existing.isWireframeFootprint != wireframe) {
            existing.puffs.forEach { it.destroy() }
            existing.container.destroy()
            activeBoxes.remove(id)
        }

        val nowMs = SystemClock.elapsedRealtime()
        val current = activeBoxes[id]
        if (current == null) {
            val container = Entity()
            container.components[TransformComponent::class.java]?.setPosition(effectivePos)

            val coreMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(coreColor)
                setPolygonFillMode(PolygonFillMode.FILL)
            }
            val haloMat = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(haloColor)
                setPolygonFillMode(PolygonFillMode.FILL)
            }

            val rx = (effectiveSize.x * 0.34f).coerceIn(0.10f, 0.46f)
            val rz = (effectiveSize.z * 0.34f).coerceIn(0.10f, 0.42f)
            val baseR = ((rx + rz) * 0.42f).coerceIn(0.09f, 0.32f)

            val puffSpecs = listOf(
                Triple(Vector3(0f, 0.02f, 0f), baseR * 1.18f, true),
                Triple(Vector3(-rx * 0.72f, 0.0f, -rz * 0.25f), baseR * 0.88f, false),
                Triple(Vector3(rx * 0.72f, 0.0f, -rz * 0.25f), baseR * 0.88f, false),
                Triple(Vector3(-rx * 0.46f, 0.01f, rz * 0.52f), baseR * 0.78f, false),
                Triple(Vector3(rx * 0.46f, 0.01f, rz * 0.52f), baseR * 0.78f, false),
                Triple(Vector3(0f, 0.03f, -rz * 0.62f), baseR * 0.84f, true),
            )
            val puffs = puffSpecs.map { (offset, rad, isCore) ->
                ModelEntity(
                    MeshResource.createSphere(rad),
                    if (isCore) coreMat else haloMat,
                ).apply {
                    components[TransformComponent::class.java]?.apply {
                        setPosition(offset)
                        // Flatten spheres vertically into soft billowing cloud cushions
                        scaleVector = Vector3(1.18f, 0.36f, 1.12f)
                    }
                    container.addChild(this)
                }
            }
            rootEntity.addChild(container)
            activeBoxes[id] = BoxNode(
                container = container,
                puffs = puffs,
                coreMaterial = coreMat,
                haloMaterial = haloMat,
                lastPos = effectivePos,
                lastSize = effectiveSize,
                isWireframeFootprint = wireframe,
                lastSeenMs = nowMs,
            )
        } else {
            current.lastSeenMs = nowMs
            current.coreMaterial.setBaseColor(coreColor)
            current.haloMaterial.setBaseColor(haloColor)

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
            current.lastSize = effectiveSize
            current.container.components[TransformComponent::class.java]?.setPosition(smoothedPos)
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
