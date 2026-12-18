package com.blindassist.feature.enhancement

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttentionFootprintTest {
    private fun hazard(
        risk: RiskLevel,
        closing: Float? = null,
        velocity: Vec3? = null,
        centerY: Float = .86f,
        height: Float = 1.7f,
    ) = Hazard(
        "p", Stamp(0, 0), Vec3(.3f, centerY, -1.8f), Vec3(.5f, height, .4f), 1.6f, 0f, null,
        SemanticClass.HUMAN, null, 1f, risk, velocity = velocity, closingSpeedMps = closing,
    )

    @Test fun onlyObstaclesThatNeedAttentionGetAFootprint() {
        assertNull(AttentionFootprint.plan(hazard(RiskLevel.LOW)))
        assertNull(AttentionFootprint.plan(hazard(RiskLevel.UNKNOWN)))
        val near = assertNotNull(AttentionFootprint.plan(hazard(RiskLevel.WARN)))
        assertEquals(Vec3(.3f, 0f, -1.8f), near.center)
        assertEquals(0f, near.emphasis)
        assertNull(near.wake)
        assertTrue(assertNotNull(AttentionFootprint.plan(hazard(RiskLevel.CRITICAL))).critical)
    }

    @Test fun anOverhangIsNotMarkedOnTheFloor() {
        assertNull(AttentionFootprint.plan(hazard(RiskLevel.CRITICAL, centerY = 1.75f, height = .5f)))
    }

    @Test fun emphasisFollowsClosingSpeedAndTheWakeCoversOneSecond() {
        val slow = assertNotNull(AttentionFootprint.plan(hazard(RiskLevel.WARN, .7f, Vec3(.7f, 0f, 0f))))
        val fast = assertNotNull(AttentionFootprint.plan(hazard(RiskLevel.CRITICAL, 2.5f, Vec3(0f, 0f, 2.5f))))
        assertTrue(slow.emphasis in .15f..0.3f)
        assertEquals(1f, fast.emphasis)
        assertEquals(.7f, assertNotNull(slow.wake).x, 1e-4f)
        assertEquals(2.5f, assertNotNull(fast.wake).z, 1e-4f)
        assertNull(AttentionFootprint.plan(hazard(RiskLevel.WARN, .1f, Vec3(.1f, 0f, 0f)))?.wake)
        val receding = assertNotNull(AttentionFootprint.plan(hazard(RiskLevel.WARN, 0f, Vec3(0f, 0f, -3f))))
        assertEquals(0f, receding.emphasis)
    }
}
