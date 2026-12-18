package com.blindassist.adapter.pico

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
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
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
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
 *   and translucent, rounded highlights).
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
    private val activeFootprints = mutableMapOf<String, FootprintNode>()
    private var crystalTexture: TextureResource? = null
    private var texturedShellSupported = true
    private var headCenter = Vec3.ZERO
    private var reticleNode: ReticleNode? = null
    private var dimmerNode: DimmerDomeNode? = null
    private var suppressWorldBoxesForVideoBackdrop: Boolean = false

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
        val parts: List<ModelEntity>,
        val edgeMaterial: UnlitMaterial,
        val volumeMaterial: UnlitMaterial?,
        var lastPos: Vector3,
        val lastSize: Vector3,
        val isWireframeFootprint: Boolean,
        val shell: MeshResource? = null,
    ) {
        fun dispose() {
            parts.forEach { it.destroy() }
            container.destroy()
            shell?.close()
            volumeMaterial?.close()
            edgeMaterial.close()
        }
    }

    /** Flattened discs: one footprint plus up to three tapering wake discs. */
    private data class FootprintNode(
        val discs: List<ModelEntity>,
        val meshes: List<MeshResource>,
        val materials: List<UnlitMaterial>,
        var lastCenter: Vector3,
    ) {
        fun dispose() {
            discs.forEach { it.destroy() }
            meshes.forEach { it.close() }
            materials.forEach { it.close() }
        }
    }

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
        headCenter = headPosition
        dimmerNode?.container?.components?.get(TransformComponent::class.java)?.setPosition(
            Vector3(headPosition.x, headPosition.y, headPosition.z),
        )
    }

    /**
     * When calibrated video-depth playback renders projected 3D perspective cuboids directly onto
     * the camera plane, suppress duplicate world-space boxes while keeping real 3D ECS cuboids enabled
     * for live `PICO_HARDWARE` VST passthrough.
     */
    fun setVideoBackdropProjectionActive(active: Boolean) {
        if (suppressWorldBoxesForVideoBackdrop == active) return
        suppressWorldBoxesForVideoBackdrop = active
        if (active) {
            runOnMain {
                activeBoxes.values.forEach { node ->
                    node.dispose()
                }
                activeBoxes.clear()
            }
        }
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
                node.dispose()
            }
            activeBoxes.clear()
            activeFootprints.values.forEach { it.dispose() }
            activeFootprints.clear()
            crystalTexture?.close()
            crystalTexture = null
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
            activeBoxes.remove("hazard_$uuid")?.dispose()
            activeBoxes.remove("planar_$uuid")?.dispose()
        }
    }

    override fun onMeshAnchorsCleared() {
        runOnMain {
            knownAnchors.clear()
            clearMeshSurfaceEntities()
            activeBoxes.values.forEach { it.dispose() }
            activeBoxes.clear()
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
            val seenFootprintIds = mutableSetOf<String>()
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
                        if (!suppressWorldBoxesForVideoBackdrop) {
                            seenBoxIds += cmd.id
                            upsertBox(
                                id = cmd.id,
                                center = cmd.center,
                                size = cmd.size,
                                rgba = cmd.color,
                                wireframe = true,
                            )
                        }
                    }
                    is DrawCommand.HighlightBox -> {
                        if (!suppressWorldBoxesForVideoBackdrop) {
                            seenBoxIds += cmd.id
                            upsertBox(
                                id = cmd.id,
                                center = cmd.center,
                                size = cmd.size,
                                rgba = cmd.color,
                                wireframe = cmd.wireframe,
                            )
                        }
                    }
                    is DrawCommand.PointingReticle -> {
                        reticleCommand = cmd
                    }
                    is DrawCommand.GroundFootprint -> {
                        if (!suppressWorldBoxesForVideoBackdrop) {
                            seenFootprintIds += cmd.id
                            upsertFootprint(cmd)
                        }
                    }
                }
            }
            for (staleId in activeFootprints.keys - seenFootprintIds) {
                activeFootprints.remove(staleId)?.dispose()
            }

            reconcileDimmerDome(dimmerCmd)
            reconcileMeshSurfacePolicy(meshPolicy)

            // Temporal stabilization is handled by the sensing layer. Do not extend an
            // anchor's lifetime again after the planner has stopped emitting it.
            for (staleId in activeBoxes.keys - seenBoxIds) {
                activeBoxes.remove(staleId)?.dispose()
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

        // This dome only dims the surroundings. The registered ground overlay
        // owns the measured floor, gaps and steps.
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
        val dx = meta.center.x - headCenter.x
        val dz = meta.center.z - headCenter.z
        val distSq = dx * dx + dz * dz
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

    private fun texture(): TextureResource {
        crystalTexture?.let { return it }
        val side = OpticalVolume.SIDE
        val pixels = Bitmap.createBitmap(OpticalVolume.crystalPixels(), side, side, Bitmap.Config.ARGB_8888)
        return try {
            TextureResource.create(pixels).also { crystalTexture = it }
        } finally {
            pixels.recycle()
        }
    }

    private fun createShell(size: Vector3, color: Color4, center: Vector3): BoxNode? {
        if (!texturedShellSupported) return null
        var mesh: MeshResource? = null
        var material: UnlitMaterial? = null
        var model: ModelEntity? = null
        var parent: Entity? = null
        return try {
            val g = OpticalVolume.shell(Vec3(size.x, size.y, size.z))
            val data = MeshModel(
                positions = g.vertices.map { v -> Vector3(v.point.x, v.point.y, v.point.z) },
                triangleIndices = g.triangles,
                normals = g.vertices.map { v -> Vector3(v.normal.x, v.normal.y, v.normal.z) },
                uv0 = g.vertices.map { v -> Vector2(v.u, v.v) },
            )
            val surface = MeshResource.createWithMeshModel(data, name = "reading_shell_${UUID.randomUUID()}").also { mesh = it }
            val mat = UnlitMaterial.create(BlendingMode.TRANSPARENT).also { material = it }.apply {
                setBaseColor(color)
                setBaseColorTexture(texture())
                setDepthWrite(false)
                setCullingMode(MaterialCullingMode.BACK)
            }
            val container = Entity().also { parent = it }
            container.components[TransformComponent::class.java]?.setPosition(center)
            val child = ModelEntity(surface, mat).also { model = it }
            container.addChild(child)
            rootEntity.addChild(container)
            BoxNode(container, listOf(child), mat, null, center, size, false, surface)
        } catch (e: Exception) {
            model?.destroy()
            parent?.destroy()
            material?.close()
            mesh?.close()
            texturedShellSupported = false
            Log.w(TAG, "Falling back to translucent volume: ${e.javaClass.simpleName}")
            null
        }
    }

    private fun upsertBox(
        id: String,
        center: Vec3,
        size: Vec3,
        rgba: RgbaColor,
        wireframe: Boolean,
    ) {
        // Sighted outlines and low-vision translucent shells retain binocular depth in Stage space.
        val effectivePos = Vector3(center.x, center.y, center.z)
        val effectiveSize = Vector3(
            size.x.coerceIn(0.18f, 2.20f),
            size.y.coerceIn(0.18f, 2.30f),
            size.z.coerceIn(0.08f, 2.00f),
        )

        val edgeColor = Color4(
            rgba.r.coerceIn(0f, 1f),
            rgba.g.coerceIn(0f, 1f),
            rgba.b.coerceIn(0f, 1f),
            1.0f,
        )
        val crystalColor = if (rgba.g < .74f) Color4(1f, .62f, .57f, 1f) else Color4(1f, 1f, 1f, .98f)
        val volumeColor = Color4(
            (rgba.r * 0.65f + 0.35f).coerceIn(0f, 1f),
            (rgba.g * 0.65f + 0.34f).coerceIn(0f, 1f),
            (rgba.b * 0.65f + 0.32f).coerceIn(0f, 1f),
            0.12f,
        )

        val existing = activeBoxes[id]
        if (existing != null && (existing.isWireframeFootprint != wireframe || sizeChanged(existing.lastSize, effectiveSize))) {
            existing.dispose()
            activeBoxes.remove(id)
        }

        val current = activeBoxes[id]
        if (current == null) {
            if (!wireframe) {
                createShell(effectiveSize, crystalColor, effectivePos)?.let {
                    activeBoxes[id] = it
                    return
                }
            }
            val container = Entity()
            container.components[TransformComponent::class.java]?.setPosition(effectivePos)

            val edgeMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(edgeColor)
                setPolygonFillMode(PolygonFillMode.FILL)
            }
            val volumeMat = if (!wireframe) {
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(volumeColor)
                    setPolygonFillMode(PolygonFillMode.FILL)
                }
            } else {
                null
            }

            val sx = effectiveSize.x
            val sy = effectiveSize.y
            val sz = effectiveSize.z
            val hx = sx * 0.5f
            val hy = sy * 0.5f
            val hz = sz * 0.5f
            val beam = if (wireframe) 0.005f else 0.010f

            val edgeSpecs = listOf(
                // 4 X-axis horizontal edges (top/bottom x front/back)
                Vector3(0f, hy, hz) to Vector3(sx, beam, beam),
                Vector3(0f, hy, -hz) to Vector3(sx, beam, beam),
                Vector3(0f, -hy, hz) to Vector3(sx, beam, beam),
                Vector3(0f, -hy, -hz) to Vector3(sx, beam, beam),
                // 4 Y-axis vertical pillars
                Vector3(-hx, 0f, hz) to Vector3(beam, sy, beam),
                Vector3(hx, 0f, hz) to Vector3(beam, sy, beam),
                Vector3(-hx, 0f, -hz) to Vector3(beam, sy, beam),
                Vector3(hx, 0f, -hz) to Vector3(beam, sy, beam),
                // 4 Z-axis depth recession edges
                Vector3(-hx, hy, 0f) to Vector3(beam, beam, sz),
                Vector3(hx, hy, 0f) to Vector3(beam, beam, sz),
                Vector3(-hx, -hy, 0f) to Vector3(beam, beam, sz),
                Vector3(hx, -hy, 0f) to Vector3(beam, beam, sz),
            )

            val parts = ArrayList<ModelEntity>(13)
            if (volumeMat != null) {
                parts += ModelEntity(
                    MeshResource.createBox(Vector3((sx - beam).coerceAtLeast(0.06f), (sy - beam).coerceAtLeast(0.06f), (sz - beam).coerceAtLeast(0.04f))),
                    volumeMat,
                ).apply {
                    container.addChild(this)
                }
            }
            for ((offset, boxDim) in edgeSpecs) {
                parts += ModelEntity(MeshResource.createBox(boxDim), edgeMat).apply {
                    components[TransformComponent::class.java]?.setPosition(offset)
                    container.addChild(this)
                }
            }

            rootEntity.addChild(container)
            activeBoxes[id] = BoxNode(
                container = container,
                parts = parts,
                edgeMaterial = edgeMat,
                volumeMaterial = volumeMat,
                lastPos = effectivePos,
                lastSize = effectiveSize,
                isWireframeFootprint = wireframe,
            )
        } else {
            current.edgeMaterial.setBaseColor(if (current.shell != null) crystalColor else edgeColor)
            current.volumeMaterial?.setBaseColor(volumeColor)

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

    /**
     * Hardware path for [DrawCommand.GroundFootprint]: a unit sphere flattened to a 6 mm disc just above
     * the floor, with wake discs laid out along the next second of travel. Emphasis scales brightness and wake
     * count; it never changes the timing, so nothing flickers. Not verified on a headset yet.
     */
    private fun upsertFootprint(cmd: DrawCommand.GroundFootprint) {
        val wakeCount = when {
            cmd.wake == null -> 0
            cmd.emphasis < 0.34f -> 1
            cmd.emphasis < 0.67f -> 2
            else -> 3
        }
        val existing = activeFootprints[cmd.id]
        if (existing != null && existing.discs.size != 1 + wakeCount) {
            activeFootprints.remove(cmd.id)?.dispose()
        }
        val alpha = (0.55f + 0.35f * cmd.emphasis.coerceIn(0f, 1f)) * cmd.color.a
        val node = activeFootprints[cmd.id] ?: run {
            val meshes = mutableListOf<MeshResource>()
            val materials = mutableListOf<UnlitMaterial>()
            val discs = (0..wakeCount).map {
                val mesh = MeshResource.createSphere(1f).also { m -> meshes += m }
                val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).also { m -> materials += m }
                ModelEntity(mesh, material).also { e -> rootEntity.addChild(e) }
            }
            FootprintNode(discs, meshes, materials, Vector3(cmd.center.x, cmd.center.y, cmd.center.z))
                .also { activeFootprints[cmd.id] = it }
        }
        val prev = node.lastCenter
        val center = Vector3(
            prev.x * 0.62f + cmd.center.x * 0.38f,
            cmd.center.y,
            prev.z * 0.62f + cmd.center.z * 0.38f,
        ).takeIf { abs(prev.x - cmd.center.x) + abs(prev.z - cmd.center.z) < 0.6f }
            ?: Vector3(cmd.center.x, cmd.center.y, cmd.center.z)
        node.lastCenter = center
        node.discs.forEachIndexed { index, disc ->
            val t = if (wakeCount == 0) 0f else index / wakeCount.toFloat()
            val radius = cmd.radiusM * (1f - 0.45f * t)
            val w = cmd.wake
            val pos = if (index == 0 || w == null) center else Vector3(
                center.x + w.x * t,
                center.y,
                center.z + w.z * t,
            )
            node.materials[index].setBaseColor(
                Color4(cmd.color.r, cmd.color.g, cmd.color.b, alpha * (1f - 0.6f * t)),
            )
            disc.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(pos.x, pos.y + 0.008f, pos.z))
                setScaleVector(Vector3(radius, 0.003f, radius))
            }
        }
    }

    private fun sizeChanged(a: Vector3, b: Vector3): Boolean =
        abs(a.x - b.x) > 0.03f ||
            abs(a.y - b.y) > 0.03f ||
            abs(a.z - b.z) > 0.03f
}
