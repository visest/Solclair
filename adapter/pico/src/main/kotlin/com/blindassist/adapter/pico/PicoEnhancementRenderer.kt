package com.blindassist.adapter.pico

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
 * - Path B real-world 3D mesh wireframes (`MeshResource.loadFromMeshAnchor` + `PolygonFillMode.LINE`)
 * - Planar visual target frames (`DrawCommand.PlanarTargetHighlight`)
 * - 3D obstacle bounding wireframes (`DrawCommand.HighlightBox`)
 * - Finger / controller pointing lock reticle (`DrawCommand.PointingReticle`)
 */
class PicoEnhancementRenderer : SceneRenderPort, PicoSensingAdapter.MeshAnchorListener {

    companion object {
        private const val TAG = "PicoEnhancementRenderer"
    }

    val rootEntity: Entity = Entity()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val activeBoxes = mutableMapOf<String, BoxNode>()
    private var reticleNode: ReticleNode? = null

    // Path B real-world surface mesh state (mutated exclusively on main thread)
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
        var lastSize: Vector3,
    )

    private data class ReticleNode(
        val entity: ModelEntity,
        val material: UnlitMaterial,
    )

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
            activeBoxes.values.forEach { it.entity.destroy() }
            activeBoxes.clear()
            reticleNode?.entity?.destroy()
            reticleNode = null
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

            for (cmd in commands) {
                when (cmd) {
                    is DrawCommand.MeshSurfacePolicy -> {
                        meshPolicy = cmd
                    }
                    is DrawCommand.PlanarTargetHighlight -> {
                        seenBoxIds += cmd.id
                        upsertWireframeBox(
                            id = cmd.id,
                            center = cmd.center,
                            size = Vec3(
                                cmd.size.x.coerceAtLeast(0.08f),
                                cmd.size.y.coerceAtLeast(0.08f),
                                cmd.size.z.coerceIn(0.02f, 0.12f),
                            ),
                            rgba = cmd.color,
                            wireframe = true,
                        )
                    }
                    is DrawCommand.HighlightBox -> {
                        seenBoxIds += cmd.id
                        upsertWireframeBox(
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

            reconcileMeshSurfacePolicy(meshPolicy)

            val staleIds = activeBoxes.keys.filter { it !in seenBoxIds }
            for (staleId in staleIds) {
                activeBoxes.remove(staleId)?.entity?.destroy()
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

    private fun upsertWireframeBox(
        id: String,
        center: Vec3,
        size: Vec3,
        rgba: RgbaColor,
        wireframe: Boolean,
    ) {
        val targetSize = Vector3(size.x, size.y, size.z)
        val color = Color4(rgba.r, rgba.g, rgba.b, rgba.a)
        val fillMode = if (wireframe) PolygonFillMode.LINE else PolygonFillMode.FILL

        val existing = activeBoxes[id]
        if (existing == null) {
            val mesh = MeshResource.createBox(targetSize)
            val material = UnlitMaterial.create().apply {
                setBaseColor(color)
                setPolygonFillMode(fillMode)
            }
            val entity = ModelEntity(mesh, material).apply {
                components[TransformComponent::class.java]?.setPosition(
                    Vector3(center.x, center.y, center.z),
                )
            }
            rootEntity.addChild(entity)
            activeBoxes[id] = BoxNode(entity, material, targetSize)
        } else {
            existing.material.setBaseColor(color)
            existing.material.setPolygonFillMode(fillMode)
            if (sizeChanged(existing.lastSize, targetSize)) {
                existing.entity.components[ModelComponent::class.java]?.mesh =
                    MeshResource.createBox(targetSize)
                existing.lastSize = targetSize
            }
            existing.entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(center.x, center.y, center.z),
            )
        }
    }

    private fun upsertReticle(cmd: DrawCommand.PointingReticle) {
        val color = Color4(cmd.color.r, cmd.color.g, cmd.color.b, cmd.color.a)
        val existing = reticleNode
        if (existing == null) {
            val mesh = MeshResource.createSphere(cmd.radiusM.coerceAtLeast(0.02f))
            val material = UnlitMaterial.create().apply {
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
