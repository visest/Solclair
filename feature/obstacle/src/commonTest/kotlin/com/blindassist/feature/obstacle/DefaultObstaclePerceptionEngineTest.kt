package com.blindassist.feature.obstacle

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.Pose
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.Test

class DefaultObstaclePerceptionEngineTest {

    @Test
    fun returnsUnknownSentinelWhenTrackingIsLost() {
        val engine = DefaultObstaclePerceptionEngine()
        val hazards = engine.evaluate(
            SensorFrame(
                stamp = Stamp(1L, 1_000_000L),
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
                health = TrackingHealth.LOST,
            ),
        )
        assertEquals(1, hazards.size)
        assertEquals(RiskLevel.UNKNOWN, hazards.first().risk)
    }

    @Test
    fun classifiesCriticalWarnAndFiltersFloor() {
        val engine = DefaultObstaclePerceptionEngine()
        val stamp = Stamp(2L, 2_000_000L)
        val mesh = MeshSnapshot(
            stamp = stamp,
            boxes = listOf(
                MeshBoxSummary("paint", Vec3.FORWARD, Vec3(1f, 0f, 0f), isPlanarSurfaceTarget = true),
                MeshBoxSummary("floor", Vec3(0f, 0f, -2f), Vec3(6f, 0.05f, 6f), SemanticClass.FLOOR),
                MeshBoxSummary("chair_near", Vec3(0f, 0.6f, -1.0f), Vec3(0.5f, 0.9f, 0.5f), SemanticClass.CHAIR),
                MeshBoxSummary("table_mid", Vec3(0.8f, 0.5f, -2.0f), Vec3(0.8f, 0.8f, 0.8f), SemanticClass.TABLE),
            ),
        )
        val hazards = engine.evaluate(
            SensorFrame(
                stamp = stamp,
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
                meshSnapshot = mesh,
            ),
        )
        assertEquals(2, hazards.size)
        assertEquals("chair_near", hazards[0].id)
        assertEquals(RiskLevel.CRITICAL, hazards[0].risk)
        assertEquals("table_mid", hazards[1].id)
        assertEquals(RiskLevel.WARN, hazards[1].risk)
        assertTrue(hazards.none { it.semantic == SemanticClass.FLOOR })
    }

    @Test
    fun promotesOncomingCollisionWalkerAndSuppressesRecedingOrSafeLateralCrowdPassersby() {
        val engine = DefaultObstaclePerceptionEngine()
        val headPos = Vec3(0f, 1.6f, 0f)
        val userVel = Vec3(0f, 0f, -0.8f) // walking forward along -Z at 0.8 m/s

        // Frame 1 (t = 0.0 s): seed 3 pedestrians in the WARN range (~1.7 - 2.3 m)
        val t1 = Stamp(1L, 1_000_000_000L)
        engine.evaluate(
            SensorFrame(
                stamp = t1,
                headPose = Pose(headPos),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = t1,
                    boxes = listOf(
                        // 1) Oncoming pedestrian directly ahead walking +Z toward user at 1.3 m/s
                        MeshBoxSummary("ped_oncoming", Vec3(0.05f, 0.85f, -2.35f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // 2) Same-direction pedestrian ahead walking -Z away at 1.1 m/s (faster than user)
                        MeshBoxSummary("ped_receding", Vec3(-0.15f, 0.85f, -1.75f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // 3) Lateral sidewalk passerby on left lane (x = -1.35 m -> CPA clearance > 0.65 m)
                        MeshBoxSummary("ped_lateral", Vec3(-1.35f, 0.85f, -1.95f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        )

        // Frame 2 (t = 0.20 s): advance each pedestrian along their velocity vector
        val t2 = Stamp(2L, 1_200_000_000L)
        val hazards = engine.evaluate(
            SensorFrame(
                stamp = t2,
                headPose = Pose(Vec3(0f, 1.6f, -0.16f)),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = t2,
                    boxes = listOf(
                        // Moved +0.26 m toward user (+1.3 m/s); clearance ~ 1.36 m, closing speed 2.1 m/s -> TTC ~ 0.65 s <= 1.2 s!
                        MeshBoxSummary("ped_oncoming", Vec3(0.05f, 0.85f, -2.09f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // Moved -0.22 m forward (-1.1 m/s); receding relative to user -> downgraded to LOW
                        MeshBoxSummary("ped_receding", Vec3(-0.15f, 0.85f, -1.97f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // Moved +0.22 m along left lane (x = -1.35 m); safe CPA clearance > 0.65 m -> downgraded to LOW
                        MeshBoxSummary("ped_lateral", Vec3(-1.35f, 0.85f, -1.73f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        )

        val byId = hazards.associateBy { it.id }
        val oncoming = byId.getValue("ped_oncoming")
        assertEquals(RiskLevel.CRITICAL, oncoming.risk)
        assertEquals("迎面行人", oncoming.label)
        assertTrue((oncoming.ttcSec ?: 99f) <= 1.2f)

        assertEquals(RiskLevel.LOW, byId.getValue("ped_receding").risk)
        assertEquals(RiskLevel.LOW, byId.getValue("ped_lateral").risk)
    }
}
