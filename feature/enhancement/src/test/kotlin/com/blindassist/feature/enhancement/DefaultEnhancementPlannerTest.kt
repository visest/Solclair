package com.blindassist.feature.enhancement

import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.Pose
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultEnhancementPlannerTest {

    @Test
    fun hidesAllOverlaysWhenTrackingLost() {
        val planner = DefaultEnhancementPlanner()
        val stamp = Stamp(1L, 1_000_000L)
        val hazard = Hazard(
            id = "h1",
            stamp = stamp,
            worldPosition = Vec3(0f, 1f, -1.5f),
            size = Vec3(0.5f, 0.8f, 0.5f),
            distanceM = 1.2f,
            azimuthDeg = 0f,
            ttcSec = null,
            semantic = SemanticClass.CHAIR,
            label = "椅子",
            confidence = 0.9f,
            risk = RiskLevel.WARN,
        )
        val lostCommands = planner.plan(
            frame = SensorFrame(stamp, Pose.IDENTITY, health = TrackingHealth.LOST),
            hazards = listOf(hazard),
            pointingTarget = null,
        )
        assertTrue(lostCommands.isEmpty())

        val activeCommands = planner.plan(
            frame = SensorFrame(stamp, Pose.IDENTITY, health = TrackingHealth.TRACKING),
            hazards = listOf(hazard),
            pointingTarget = null,
            config = EnhancementConfig(enabled = true),
        )
        assertEquals(1, activeCommands.size)
        assertTrue(activeCommands.first() is DrawCommand.HighlightBox)
    }
}
