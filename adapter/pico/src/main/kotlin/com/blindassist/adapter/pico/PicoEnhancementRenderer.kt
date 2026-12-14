package com.blindassist.adapter.pico

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.SceneRenderPort
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PolygonFillMode
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3

/**
 * PICO SpatialEngine 3D overlay renderer for low-vision L1 enhancement.
 * Reconciles platform-agnostic [DrawCommand]s into high-contrast wireframe/solid ECS entities.
 * All ECS mutations are marshalled onto the Android main thread.
 */
class PicoEnhancementRenderer : SceneRenderPort {

    companion object {
        private const val TAG = "PicoEnhancementRenderer"
    }

    val rootEntity: Entity = Entity()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeBoxes = mutableMapOf<String, BoxNode>()
    private var reticleNode: ReticleNode? = null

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

    private fun applyCommandsOnMainThread(commands: List<DrawCommand>) {
        try {
            val seenBoxIds = mutableSetOf<String>()
            var reticleCommand: DrawCommand.PointingReticle? = null

            for (cmd in commands) {
                when (cmd) {
                    is DrawCommand.HighlightBox -> {
                        seenBoxIds += cmd.id
                        upsertBox(cmd)
                    }
                    is DrawCommand.PointingReticle -> {
                        reticleCommand = cmd
                    }
                }
            }

            // Remove stale boxes
            val staleIds = activeBoxes.keys.filter { it !in seenBoxIds }
            for (staleId in staleIds) {
                activeBoxes.remove(staleId)?.entity?.destroy()
            }

            // Update or remove pointing reticle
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

    private fun upsertBox(cmd: DrawCommand.HighlightBox) {
        val targetSize = Vector3(
            cmd.size.x.coerceAtLeast(0.08f),
            cmd.size.y.coerceAtLeast(0.08f),
            cmd.size.z.coerceAtLeast(0.08f),
        )
        val color = Color4(cmd.color.r, cmd.color.g, cmd.color.b, cmd.color.a)
        val fillMode = if (cmd.wireframe) PolygonFillMode.LINE else PolygonFillMode.FILL

        val existing = activeBoxes[cmd.id]
        if (existing == null) {
            val mesh = MeshResource.createBox(targetSize)
            val material = UnlitMaterial.create().apply {
                setBaseColor(color)
                setPolygonFillMode(fillMode)
            }
            val entity = ModelEntity(mesh, material).apply {
                components[TransformComponent::class.java]?.setPosition(
                    Vector3(cmd.center.x, cmd.center.y, cmd.center.z),
                )
            }
            rootEntity.addChild(entity)
            activeBoxes[cmd.id] = BoxNode(entity, material, targetSize)
        } else {
            existing.material.setBaseColor(color)
            existing.material.setPolygonFillMode(fillMode)
            if (sizeChanged(existing.lastSize, targetSize)) {
                existing.entity.components[ModelComponent::class.java]?.mesh =
                    MeshResource.createBox(targetSize)
                existing.lastSize = targetSize
            }
            existing.entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(cmd.center.x, cmd.center.y, cmd.center.z),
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
        kotlin.math.abs(a.x - b.x) > 0.03f ||
            kotlin.math.abs(a.y - b.y) > 0.03f ||
            kotlin.math.abs(a.z - b.z) > 0.03f
}
