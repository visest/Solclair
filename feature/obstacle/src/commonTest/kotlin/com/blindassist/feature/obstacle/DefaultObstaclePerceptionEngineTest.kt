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
}
