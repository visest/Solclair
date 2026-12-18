package com.blindassist.feature.enhancement

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Vec3
import kotlin.math.sqrt

/**
 * Ground footprint shown under an obstacle only once it needs attention.
 *
 * Attention means the obstacle engine's WARN/CRITICAL latch: a clearance of about two to three
 * steps (2.0 m) or a predicted contact within 2.6 s, with the engine's 1.4 s hold and exit margins.
 * Sound, haptics and this footprint therefore start and stop together and cannot blink.
 */
data class GroundFootprint(
    /** Floor point under the obstacle, world metres. */
    val center: Vec3,
    /** Footprint radius on the floor, metres. */
    val radiusM: Float,
    /** 0..1 conspicuity driven by the speed at which the gap to the wearer closes. */
    val emphasis: Float,
    val critical: Boolean,
    /** Floor displacement covered in [WAKE_HORIZON_S], or null for a static obstacle. */
    val wake: Vec3?,
)

object AttentionFootprint {
    const val MIN_SPEED_MPS = 0.22f
    const val FULL_EMPHASIS_SPEED_MPS = 2.5f
    const val WAKE_HORIZON_S = 1.0f
    private const val MAX_WAKE_M = 2.5f
    /** A base this high above the floor is an overhang; it is marked at head height, not on the ground. */
    private const val OVERHANG_BASE_M = 0.45f
    /** Matches the display rim: a warning this close is already drawn in the critical colour. */
    const val CLOSE_CRITICAL_M = 1.85f

    fun plan(hazard: Hazard, floorY: Float = 0f): GroundFootprint? {
        if (hazard.risk != RiskLevel.WARN && hazard.risk != RiskLevel.CRITICAL) return null
        if (hazard.semantic == SemanticClass.FLOOR || hazard.semantic == SemanticClass.CEILING) return null
        val base = hazard.worldPosition.y - hazard.size.y / 2
        if (base - floorY > OVERHANG_BASE_M) return null
        val closing = hazard.closingSpeedMps?.takeIf { it.isFinite() } ?: 0f
        val emphasis = ((closing - MIN_SPEED_MPS) / (FULL_EMPHASIS_SPEED_MPS - MIN_SPEED_MPS)).coerceIn(0f, 1f)
        val v = hazard.velocity
        val speed = if (v == null) 0f else sqrt(v.x * v.x + v.z * v.z)
        val wake = if (v != null && speed >= MIN_SPEED_MPS) {
            val scale = (speed * WAKE_HORIZON_S).coerceAtMost(MAX_WAKE_M) / speed
            Vec3(v.x * scale, 0f, v.z * scale)
        } else null
        val half = maxOf(hazard.size.x, hazard.size.z) / 2
        return GroundFootprint(
            center = Vec3(hazard.worldPosition.x, floorY, hazard.worldPosition.z),
            radiusM = half * 1.1f + .08f,
            emphasis = emphasis,
            critical = hazard.risk == RiskLevel.CRITICAL || hazard.distanceM <= CLOSE_CRITICAL_M,
            wake = wake,
        )
    }
}
