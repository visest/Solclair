package com.blindassist.geometry

import com.blindassist.contracts.*
import kotlin.test.*

class RegisteredGroundTest {
    private val head = Pose(Vec3(0f, 1.48f, 0f))
    private val view = ImageProjection(head, .55f, .72f, .5f, .5f)
    private fun surface(start: Float, end: Float, y: Float) = TriangleSurface.create(
        MeshBoxSummary("floor", Vec3.ZERO, Vec3.ZERO, SemanticClass.FLOOR), Pose.IDENTITY,
        listOf(Vec3(-2f, y, -start), Vec3(2f, y, -start), Vec3(2f, y, -end), Vec3(-2f, y, -end)),
        listOf(0, 1, 2, 2, 3, 0),
    )!!

    @Test fun noGroundOrVerticalWallCannotImplyAWalkablePathOrAFifteenCentimeterDrop() {
        val stamp = Stamp(1, 1L)
        val signs = listOf(Salient2DDetection(VisualSignCategory.TRAFFIC_LIGHT_RED, Roi.FULL, 1f, stamp))
        val (path, steps) = DepthSpaceProjector.analyzeWalkwayAndElevation(null, null, head, emptyList(), signs)
        assertTrue(steps.isEmpty())
        assertFalse(path.isVisible)
        val wall = DepthFrame(stamp, 80, 60, .2f, 5f, ShortArray(4800) { 2400 })
        val wallResult = DepthSpaceProjector.analyzeWalkwayAndElevation(wall, null, head, emptyList(), emptyList())
        assertFalse(wallResult.first.isVisible)
        assertTrue(wallResult.second.isEmpty())
    }

    @Test fun onlyTheMeasuredStepIsReportedAndFloorStopsBeforeIt() {
        val rows = RegisteredGround.sample(head, listOf(surface(0f, 2.5f, 0f), surface(2.5f, 4f, -.14f)))
        val registration = FrameRegistration(null, viewport = view, ground = rows)
        val (path, marks) = RegisteredGround.project(registration, emptyList(), emptyList())
        assertEquals(14, marks.single().heightDeltaCm)
        assertTrue(marks.single().isDropOff)
        assertTrue(path.isVisible && path.safeClearanceM < 2.5f)
        val gap = RegisteredGround.sample(head, listOf(surface(0f, .62f, 0f), surface(2f, 4f, 0f)))
        assertTrue(gap.size <= 2)
        assertFalse(RegisteredGround.project(registration.copy(ground = gap), emptyList(), emptyList()).first.isVisible)
    }

    @Test fun thinPostStaysAPostAsItsApparentWidthChanges() {
        for (columns in 2..5) {
            val mm = ShortArray(4800)
            for (row in 19..(if (columns == 2) 38 else 51)) for (x in 4 until 4 + columns) mm[row * 80 + x] = 3440
            val depth = DepthFrame(Stamp(1, 1), 80, 60, .2f, 5f, mm)
            val item = DepthSpaceProjector.extractObstaclesFromDepth(depth, head).single()
            assertEquals(SemanticClass.COLUMN, item.semantic)
            assertFalse(item.isDynamic)
        }
    }

    @Test fun headDistanceUsesRealHitAndAMissDoesNotHoldThePreviousDistance() {
        val registration = FrameRegistration(null, viewport = view, rangeHit = SurfaceHit("a", Vec3(0f, 1.48f, -2f)))
        val frame = SensorFrame(Stamp(1, 1), head, registration = registration)
        assertEquals(2f, RegisteredGround.range(frame, true, null, null).slantDistanceM)
        assertFalse(RegisteredGround.range(frame.copy(registration = registration.copy(rangeHit = null)), true, null, null).hasValidEcho)
    }

    @Test fun redSignalMarksMeasuredCorridorAsStopLineAndOffAxisBystanderDoesNotTruncateIt() {
        val stamp = Stamp(2, 2L)
        val rows = RegisteredGround.sample(head, listOf(surface(0f, 4.8f, 0f)))
        val registration = FrameRegistration(null, viewport = view, ground = rows)
        val offAxisHuman = Hazard(
            "left_ped", stamp, Vec3(-0.78f, 0.85f, -2.6f), Vec3(0.55f, 1.7f, 0.45f),
            2.7f, -16.7f, null, SemanticClass.HUMAN, "行人", 0.95f, RiskLevel.WARN,
        )
        val red = listOf(Salient2DDetection(VisualSignCategory.TRAFFIC_LIGHT_RED, Roi(0.7f, 0.1f, 0.8f, 0.2f), 0.95f, stamp))
        val (corridor, _) = RegisteredGround.project(registration, listOf(offAxisHuman), red)
        assertTrue(corridor.isVisible)
        assertTrue(corridor.isStopBeforeRedOrDrop)
        assertTrue(corridor.safeClearanceM > 3.2f)
    }
}
