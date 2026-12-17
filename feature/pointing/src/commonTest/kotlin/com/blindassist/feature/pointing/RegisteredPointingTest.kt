package com.blindassist.feature.pointing

import com.blindassist.contracts.*
import kotlin.test.*

class RegisteredPointingTest {
    private val stamp = Stamp(1, 100_000_000, 3)
    private val camera = ImageProjection(Pose.IDENTITY, .6f, .8f, .5f, .5f)
    private val panel = MeshBoxSummary("wall", Vec3(0f, 0f, -2f), Vec3(4f, 2f, .15f))
    private val input = SensorFrame(
        stamp, Pose.IDENTITY, meshSnapshot = MeshSnapshot(stamp, listOf(panel)),
        pointingRay = Ray(Vec3.ZERO, Vec3(-1f, 0f, -2f)),
        registration = FrameRegistration(camera, true, SurfaceHit(panel.id, Vec3(-1f, 0f, -2f))),
    )

    @Test fun distinctLabelsOnSamePanelDontShareDwellOrCenterFallback() {
        val engine = DefaultPointingLocatorEngine()
        val left = assertNotNull(engine.update(input))
        assertTrue(left.roi.right < .5f)
        val locked = engine.update(input.copy(stamp = Stamp(2, 505_000_000, 3)))!!
        assertTrue(locked.isLocked)
        val right = engine.update(input.copy(
            stamp = Stamp(3, 540_000_000, 3), pointingRay = Ray(Vec3.ZERO, Vec3(1f, 0f, -2f)),
            registration = FrameRegistration(camera, true, SurfaceHit(panel.id, Vec3(1f, 0f, -2f))),
        ))!!
        assertNotEquals(left.requestId, right.requestId)
        assertTrue(right.roi.left > .5f)
        assertFalse(right.isLocked)
        assertFalse(engine.update(input.copy(registration = null))!!.hasImageProjection)
    }

    @Test fun aMissMayLocatePixelsButDoesNotInventWorldDepth() {
        val engine = DefaultPointingLocatorEngine()
        val frame = input.copy(registration = FrameRegistration(camera, raycastPerformed = true))
        val focus = assertNotNull(engine.update(frame))
        assertNull(focus.worldHitPoint)
        assertTrue(focus.roi.right < .5f)
        assertNull(engine.update(frame.copy(pointingRay = Ray(Vec3.ZERO, Vec3(0f, 0f, 1f)))))
        assertNull(engine.update(frame.copy(health = TrackingHealth.LOST)))
        assertNull(engine.update(frame.copy(registration = FrameRegistration(null, raycastPerformed = true))))
    }
}
