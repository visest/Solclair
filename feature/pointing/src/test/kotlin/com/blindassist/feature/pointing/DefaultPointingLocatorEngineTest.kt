package com.blindassist.feature.pointing

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultPointingLocatorEngineTest {

    @Test
    fun locksAfterStableDwellAndSupportsPinchOcr() {
        val engine = DefaultPointingLocatorEngine(dwellThresholdMs = 400L)
        val box = MeshBoxSummary(
            id = "sign_exit",
            center = Vec3(0f, 1.4f, -1.8f),
            size = Vec3(0.5f, 0.4f, 0.1f),
            semantic = SemanticClass.SCREEN,
            label = "安全出口标识牌",
            hasReadableText = true,
        )
        val ray = Ray(Vec3(0f, 1.4f, 0f), Vec3(0f, 0f, -1f))

        val t0 = engine.update(
            SensorFrame(
                stamp = Stamp(1L, 1_000_000_000L),
                headPose = Pose.IDENTITY,
                meshSnapshot = MeshSnapshot(Stamp(1L, 1_000_000_000L), listOf(box)),
                pointingRay = ray,
            ),
        )
        assertNotNull(t0)
        assertFalse(t0!!.isLocked)

        val tLocked = engine.update(
            SensorFrame(
                stamp = Stamp(2L, 1_450_000_000L),
                headPose = Pose.IDENTITY,
                meshSnapshot = MeshSnapshot(Stamp(2L, 1_450_000_000L), listOf(box)),
                pointingRay = ray,
                pinchActive = true,
            ),
        )
        assertNotNull(tLocked)
        assertTrue(tLocked!!.isLocked)
        assertTrue(tLocked.requestTextOcr)
        assertEquals(t0.requestId, tLocked.requestId)

        val tCleared = engine.update(
            SensorFrame(
                stamp = Stamp(3L, 1_600_000_000L),
                headPose = Pose.IDENTITY,
                meshSnapshot = MeshSnapshot(Stamp(3L, 1_600_000_000L), listOf(box)),
                pointingRay = null,
            ),
        )
        assertNull(tCleared)
    }
}
