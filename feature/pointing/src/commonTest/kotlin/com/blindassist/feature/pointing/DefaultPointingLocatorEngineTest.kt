package com.blindassist.feature.pointing

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.PointingSource
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Ray
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class DefaultPointingLocatorEngineTest {

    @Test
    fun touchAndControllerBypassDwellAndHeldTriggersDeduplicate() {
        val engine = DefaultPointingLocatorEngine()
        val stamp = Stamp(1, 1)
        val box = MeshBoxSummary("target", Vec3.FORWARD, Vec3(1f, 1f, 0.1f))
        val frame = SensorFrame(
            stamp, Pose.IDENTITY, meshSnapshot = MeshSnapshot(stamp, listOf(box)),
            pointingRay = Ray(Vec3.ZERO, Vec3.FORWARD), primaryTriggerActive = true,
            pointingSource = PointingSource.CONTROLLER,
        )
        val first = assertNotNull(engine.update(frame))
        assertTrue(first.isLocked)
        assertFalse(first.requestTextOcr)
        assertEquals(0L, first.dwellMs)
        assertEquals(PointingSource.CONTROLLER, first.source)
        assertEquals(first.requestId, engine.update(frame)?.requestId)
        val touch = frame.copy(
            primaryTriggerActive = false, secondaryTriggerActive = true, pointingSource = PointingSource.TOUCH_RAY,
        )
        val second = assertNotNull(engine.update(touch))
        assertTrue(second.isLocked && second.requestTextOcr)
        assertEquals(PointingSource.TOUCH_RAY, second.source)
        assertTrue(second.requestId != first.requestId)
        val pinch = assertNotNull(engine.update(SensorFrame(
            stamp, Pose.IDENTITY, meshSnapshot = frame.meshSnapshot, pointingRay = frame.pointingRay, pinchActive = true,
        )))
        assertTrue(pinch.requestTextOcr)
        assertFalse(pinch.isLocked)
    }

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
        assertFalse(t0.isLocked)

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
        assertTrue(tLocked.isLocked)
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
