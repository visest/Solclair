package com.blindassist.feature.enhancement

import com.blindassist.contracts.DisplayViewerMode
import com.blindassist.contracts.DrawCommand
import com.blindassist.contracts.EnhancementConfig
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.LightPerceptionCell
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.Pose
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DefaultEnhancementPlannerTest {
    private val planner = DefaultEnhancementPlanner()
    private val blocks = EnhancementConfig(enableLightPerceptionBlocks = true)
    private val frame = SensorFrame(Stamp(1L, 1_000_000L), Pose(Vec3(0f, 1.6f, 0f)))
    private val hazard = Hazard(
        id = "h1",
        stamp = frame.stamp,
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

    @Test
    fun onlyTheNearestThreeAttentionHazardsGetAFloorFootprint() {
        val grounded = hazard.copy(worldPosition = Vec3(0f, .45f, -1.5f), size = Vec3(.5f, .9f, .5f))
        val hazards = (0 until 5).map { i ->
            grounded.copy(id = "g$i", distanceM = 1f + i * .3f, risk = if (i == 0) RiskLevel.CRITICAL else RiskLevel.WARN)
        } + grounded.copy(id = "far", risk = RiskLevel.LOW, distanceM = 3f)
        val config = EnhancementConfig(showLowRiskContours = true)
        val footprints = planner.plan(frame, hazards, null, config).filterIsInstance<DrawCommand.GroundFootprint>()
        assertEquals(listOf("footprint_g0", "footprint_g1", "footprint_g2"), footprints.map { it.id })
        assertTrue(footprints.first().critical)
        assertEquals(0f, footprints.first().center.y)
    }

    @Test
    fun registeredLowVisionKeepsOneVolumeAndLeavesWallLetteringClear() {
        val display = com.blindassist.contracts.ImageProjection(frame.headPose, .55f, .89f, .5f, .5f)
        val hardware = frame.copy(registration = com.blindassist.contracts.FrameRegistration(null, viewport = display))
        val mode = EnhancementConfig(viewerMode = DisplayViewerMode.LOW_VISION_CONTOUR, showLowRiskContours = false)
        val human = hazard.copy(semantic = SemanticClass.HUMAN, risk = RiskLevel.LOW)
        val wall = hazard.copy(id = "wall", semantic = SemanticClass.WALL, size = Vec3(3.5f, 2f, .1f))
        val commands = planner.plan(hardware, listOf(human, wall), null, mode)
        assertTrue(commands.none { it is DrawCommand.MeshSurfacePolicy })
        assertTrue(!commands.filterIsInstance<DrawCommand.HighlightBox>().single().wireframe)
        val warning = planner.plan(hardware, listOf(wall.copy(risk = RiskLevel.CRITICAL)), null, mode)
        assertTrue(warning.any { it is DrawCommand.HighlightBox })
    }

    @Test
    fun isolationDimsBackgroundClampsAlphaAndFillsOnlyKnownHazards() {
        val config = EnhancementConfig(viewerMode = DisplayViewerMode.SEVERE_DARK_ISOLATION)
        val hazards = listOf(hazard, hazard.copy(id = "unknown", risk = RiskLevel.UNKNOWN))
        for ((alpha, expected) in listOf(config.backgroundDimAlpha to 0.88f, 0f to 0.70f, 1f to 0.96f)) {
            val commands = planner.plan(frame, hazards, null, config.copy(backgroundDimAlpha = alpha))
            assertEquals(DrawCommand.BackgroundDimmerDome(enabled = true, dimAlpha = expected), commands.first())
            assertTrue(commands.none { it is DrawCommand.MeshSurfacePolicy })
            assertTrue(!commands.filterIsInstance<DrawCommand.HighlightBox>().single().wireframe)
        }
        assertTrue(planner.plan(frame.copy(health = TrackingHealth.LOST), hazards, null, config).isEmpty())
        assertTrue(planner.plan(frame, hazards, null, config.copy(enabled = false)).isEmpty())
        for (mode in listOf(DisplayViewerMode.TESTER_TRANSLUCENT, DisplayViewerMode.LOW_VISION_CONTOUR)) {
            val commands = planner.plan(frame, hazards, null, config.copy(viewerMode = mode))
            assertTrue(commands.none { it is DrawCommand.BackgroundDimmerDome })
            assertTrue(commands.filterIsInstance<DrawCommand.HighlightBox>().single().wireframe)
        }
    }

    @Test
    fun mapsHeadRelativeRowsAndEncodesAllCellsWithContoursOff() {
        val hazards = listOf(
            hazard.copy(azimuthDeg = -60f, worldPosition = Vec3(-1f, 1.9f, -1f)),
            hazard.copy(azimuthDeg = -30f, worldPosition = Vec3(-1f, 0.4f, -1f)),
            hazard.copy(risk = RiskLevel.CRITICAL),
            hazard.copy(azimuthDeg = 30f, semantic = SemanticClass.STAIRWAY),
            hazard.copy(azimuthDeg = 60f),
        )
        val config = blocks.copy(enabled = false)
        assertTrue(planner.plan(frame, hazards, null, config).isEmpty())
        val grid = assertNotNull(planner.planLightGrid(frame, hazards, config))
        assertEquals(frame.stamp, grid.stamp)
        assertEquals(5, grid.cols)
        assertEquals(3, grid.rows)
        assertEquals(15, grid.cells.size)
        for (row in 0..2) for (col in 0..4) {
            val expected = when (col to row) {
                2 to 1 -> LightPerceptionCell(col, row, 1f, true, RiskLevel.CRITICAL)
                0 to 0, 1 to 2, 3 to 2, 4 to 1 -> LightPerceptionCell(col, row, 0.65f, false, RiskLevel.WARN)
                else -> LightPerceptionCell(col, row, 0f, false, RiskLevel.LOW)
            }
            assertEquals(expected, grid.cells[row * 5 + col])
        }
    }

    @Test
    fun usesObstacleTopForGroundAndCenterForOverheadWithStrictCutoffs() {
        val atOrigin = frame.copy(headPose = Pose.IDENTITY)
        fun rowAt(centerY: Float, height: Float): Int {
            val box = hazard.copy(worldPosition = Vec3(0f, centerY, -1f), size = Vec3(1f, height, 1f))
            val grid = assertNotNull(planner.planLightGrid(atOrigin, listOf(box), blocks))
            return grid.cells.single { it.risk == RiskLevel.WARN }.row
        }
        assertEquals(2, rowAt(-1f, 0.68f))
        assertEquals(1, rowAt(-1f, 0.70f))
        assertEquals(1, rowAt(0.20f, 1f))
        assertEquals(0, rowAt(0.21f, 1f))
    }

    @Test
    fun includesSectorEdgesAndMaxRange() {
        val config = blocks.copy(maxRangeM = hazard.distanceM)
        val edges = listOf(
            -85f to 0, -45.01f to 0, -45f to 1, -15.01f to 1, -15f to 2,
            15f to 2, 15.01f to 3, 45f to 3, 45.01f to 4, 85f to 4,
        )
        for ((angle, col) in edges) {
            val grid = assertNotNull(planner.planLightGrid(frame, listOf(hazard.copy(azimuthDeg = angle)), config))
            assertEquals(col, grid.cells.single { it.risk == RiskLevel.WARN }.col, "angle=$angle")
        }
    }

    @Test
    fun ignoresLowUnknownOutOfRangeAndOutsideSectorsEvenWithLowContoursOn() {
        val hazards = listOf(
            hazard.copy(risk = RiskLevel.LOW),
            hazard.copy(risk = RiskLevel.UNKNOWN),
            hazard.copy(distanceM = 2.01f),
            hazard.copy(azimuthDeg = -85.01f),
            hazard.copy(azimuthDeg = 85.01f),
        )
        val config = blocks.copy(maxRangeM = 2f, showLowRiskContours = true)
        val grid = assertNotNull(planner.planLightGrid(frame, hazards, config))
        assertTrue(grid.cells.all { it.risk == RiskLevel.LOW && it.luminance == 0f && !it.pulseSlow3Hz })
    }

    @Test
    fun criticalWinsInEitherOrderAndClearsOnNextEmptyFrame() {
        val hazards = listOf(hazard, hazard.copy(id = "critical", risk = RiskLevel.CRITICAL))
        for (ordered in listOf(hazards, hazards.reversed())) {
            val grid = assertNotNull(planner.planLightGrid(frame, ordered, blocks))
            assertEquals(LightPerceptionCell(2, 1, 1f, true, RiskLevel.CRITICAL), grid.cellAt(2, 1))
        }
        val empty = assertNotNull(planner.planLightGrid(frame, emptyList(), blocks))
        assertTrue(empty.cells.all { it.luminance == 0f && !it.pulseSlow3Hz })
    }

    @Test
    fun omitsGridByDefaultAndOnLostTracking() {
        assertNull(planner.planLightGrid(frame, listOf(hazard)))
        val lost = frame.copy(health = TrackingHealth.LOST)
        assertNull(planner.planLightGrid(lost, listOf(hazard), blocks))
    }

    @Test
    fun highlightsReadableSurfacesIndependentlyOfObstacleFiltering() {
        val stamp = Stamp(1, 0)
        val surface = MeshBoxSummary(
            "stripe", Vec3.FORWARD, Vec3(0.3f, 0.1f, 0f), SemanticClass.FLOOR,
            isPlanarSurfaceTarget = true, imageRoi = Roi.FULL,
        )
        val boxes = listOf(
            surface,
            surface.copy(id = "screen", semantic = SemanticClass.SCREEN, isPlanarSurfaceTarget = false),
            surface.copy(id = "text", hasReadableText = true, isPlanarSurfaceTarget = false),
            surface.copy(id = "far", center = Vec3(0f, 0f, -6f)),
        )
        val frame = SensorFrame(stamp, Pose.IDENTITY, meshSnapshot = MeshSnapshot(stamp, boxes))
        val commands = planner.plan(frame, emptyList(), null)
        val policy = commands.filterIsInstance<DrawCommand.MeshSurfacePolicy>().single()
        assertTrue(policy.enabled && policy.filterFloorAndCeiling)
        val highlights = commands.filterIsInstance<DrawCommand.PlanarTargetHighlight>()
        assertEquals(listOf("planar_stripe", "planar_screen", "planar_text"), highlights.map { it.id })
        assertTrue(highlights.all { it.roi == Roi.FULL })
        val off = EnhancementConfig(enableRealMeshWireframe = false, enablePlanarHighlights = false)
        assertTrue(planner.plan(frame, emptyList(), null, off).isEmpty())
        assertTrue(planner.plan(frame, emptyList(), null, EnhancementConfig(enabled = false)).isEmpty())
    }

    @Test
    fun hidesAllOverlaysWhenTrackingLost() {
        val lostCommands = planner.plan(
            frame = frame.copy(health = TrackingHealth.LOST),
            hazards = listOf(hazard),
            pointingTarget = null,
        )
        assertTrue(lostCommands.isEmpty())

        val activeCommands = planner.plan(
            frame = frame,
            hazards = listOf(hazard),
            pointingTarget = null,
            config = EnhancementConfig(enabled = true),
        )
        assertEquals(2, activeCommands.size)
        assertTrue(activeCommands.first() is DrawCommand.MeshSurfacePolicy)
        assertTrue(activeCommands.last() is DrawCommand.HighlightBox)
    }
}
