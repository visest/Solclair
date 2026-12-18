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

    private fun pitchedHead(pitchDeg: Float, eyeY: Float = 1.48f): Pose {
        val halfRad = pitchDeg * kotlin.math.PI / 360.0
        val rot = Quat(kotlin.math.sin(halfRad).toFloat(), 0f, 0f, kotlin.math.cos(halfRad).toFloat())
        return Pose(Vec3(0f, eyeY, 0f), rot)
    }

    private fun synthesizeStepDepthFrame(
        stamp: Stamp,
        head: Pose,
        stepDistanceM: Float,
        stepDeltaYM: Float,
        includeUpperTread: Boolean = true,
        noiseMmAtWall: Int = 0,
    ): DepthFrame {
        val w = 80
        val h = 60
        val hfov = 66f
        val vfov = 52f
        val tanH = kotlin.math.tan(hfov * kotlin.math.PI / 360.0).toFloat()
        val tanV = kotlin.math.tan(vfov * kotlin.math.PI / 360.0).toFloat()
        val pixels = ShortArray(w * h)
        for (v in 0 until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            for (u in 0 until w) {
                val nx = 2f * (u + 0.5f) / w - 1f
                val dir = SpatialMath.rotate(head.rotation, Vec3(nx * tanH, ny * tanV, -1f))
                var bestT = Float.POSITIVE_INFINITY

                // 1. Lower floor (y = 0, z in [-stepDistanceM..0])
                if (dir.y < -1e-4f) {
                    val tFloor = -head.position.y / dir.y
                    val zWorld = head.position.z + dir.z * tFloor
                    if (tFloor > 0.25f && zWorld >= -stepDistanceM && zWorld <= 0f) {
                        bestT = minOf(bestT, tFloor)
                    }
                }

                // 2. Vertical step riser or tall wall at z = -stepDistanceM
                if (dir.z < -1e-4f) {
                    val tWall = (-stepDistanceM - head.position.z) / dir.z
                    val yWorld = head.position.y + dir.y * tWall
                    val maxRiserY = if (includeUpperTread) stepDeltaYM else 2.2f
                    if (tWall > 0.25f && ((stepDeltaYM > 0f && yWorld in 0f..maxRiserY) || !includeUpperTread && yWorld in 0f..maxRiserY)) {
                        bestT = minOf(bestT, tWall)
                    }
                }

                // 3. Upper/lower tread (y = stepDeltaYM, z <= -stepDistanceM)
                if (includeUpperTread && dir.y < -1e-4f) {
                    val tTread = (stepDeltaYM - head.position.y) / dir.y
                    val zWorld = head.position.z + dir.z * tTread
                    if (tTread > 0.25f && zWorld <= -stepDistanceM) {
                        bestT = minOf(bestT, tTread)
                    }
                }

                if (bestT.isFinite() && bestT in 0.2f..5.8f) {
                    var mm = (bestT * 1000f).toInt()
                    if (!includeUpperTread && noiseMmAtWall != 0 && (u + v) % 2 == 0) {
                        mm += noiseMmAtWall
                    }
                    pixels[v * w + u] = mm.coerceIn(200, 5800).toShort()
                }
            }
        }
        return DepthFrame(stamp, w, h, 0.2f, 5.8f, pixels, hfov, vfov)
    }

    @Test fun fromDepthDetectsUpwardStepsAndDownwardDropOffsUnderWalkingPitch() {
        val pitchHead = pitchedHead(-18f)
        val stepHeightsCm = listOf(10, 15, 20)
        val distancesM = listOf(1.8f, 2.4f)
        var seq = 10L
        for (dist in distancesM) {
            for (cm in stepHeightsCm) {
                val frame = synthesizeStepDepthFrame(Stamp(seq, seq * 1_000_000L), pitchHead, dist, cm / 100f)
                seq++
                val reg = RegisteredGround.fromDepth(frame, pitchHead)
                val (path, marks) = RegisteredGround.project(reg, emptyList(), emptyList())
                assertEquals(1, marks.size, "Expected 1 step-up marker at dist=$dist cm=$cm, got $marks")
                val mark = marks.single()
                assertFalse(mark.isDropOff, "Expected upward step (isDropOff=false) at dist=$dist cm=$cm")
                assertTrue(mark.labelZh.startsWith("上行台阶"), "Unexpected label: ${mark.labelZh}")
                assertTrue(kotlin.math.abs(mark.heightDeltaCm - cm) <= 2, "Expected ~${cm}cm, got ${mark.heightDeltaCm}cm")
                assertTrue(path.isVisible, "Expected walkable corridor before step at dist=$dist cm=$cm")
                assertTrue(path.safeClearanceM <= dist + 0.05f, "Corridor must stop before step: ${path.safeClearanceM} vs $dist")
            }

            // Downward drop-off (-14 cm)
            val dropFrame = synthesizeStepDepthFrame(Stamp(seq, seq * 1_000_000L), pitchHead, dist, -0.14f)
            seq++
            val dropReg = RegisteredGround.fromDepth(dropFrame, pitchHead)
            val (dropPath, dropMarks) = RegisteredGround.project(dropReg, emptyList(), emptyList())
            assertEquals(1, dropMarks.size, "Expected 1 drop-off marker at dist=$dist")
            assertTrue(dropMarks.single().isDropOff)
            assertTrue(kotlin.math.abs(dropMarks.single().heightDeltaCm - 14) <= 2)
            assertTrue(dropPath.isVisible && dropPath.safeClearanceM <= dist + 0.05f)
        }
    }

    @Test fun tallWallWithFloorOrWithoutFloorProducesZeroFalseStepMarkers() {
        val pitchHead = pitchedHead(-18f)
        val wallWithFloor = synthesizeStepDepthFrame(
            stamp = Stamp(99L, 99_000_000L),
            head = pitchHead,
            stepDistanceM = 2.0f,
            stepDeltaYM = 2.2f,
            includeUpperTread = false,
            noiseMmAtWall = 5,
        )
        val reg = RegisteredGround.fromDepth(wallWithFloor, pitchHead)
        val (path, marks) = RegisteredGround.project(reg, emptyList(), emptyList())
        assertTrue(marks.isEmpty(), "Tall vertical wall must produce 0 false step markers, got $marks")
        assertTrue(path.safeClearanceM <= 2.05f)
    }
}
