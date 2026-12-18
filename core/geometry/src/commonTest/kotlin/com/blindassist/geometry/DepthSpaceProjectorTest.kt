package com.blindassist.geometry

import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Stamp
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DepthSpaceProjectorTest {

    @Test
    fun extractsDistinctPedestriansAndRejectsGroundAndIsolatedDepthSpikes() {
        val w = 80
        val h = 60
        val hfov = 66f
        val vfov = 52f
        val tanH = tan(hfov * PI / 360.0).toFloat()
        val tanV = tan(vfov * PI / 360.0).toFloat()
        val eyeY = 1.60f
        val samples = ShortArray(w * h)

        // Fill ground plane (worldY = 0.0 m) + 2 distinct pedestrians:
        //   Person A: dead-ahead at z = -1.65 m, x in [-0.22..+0.22], y in [0..1.72]
        //   Person B: right lane at z = -3.10 m, x in [+1.25..+1.70], y in [0..1.70]
        for (v in 0 until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            for (u in 0 until w) {
                val nx = 2f * (u + 0.5f) / w - 1f
                // Default ground intersection if looking below horizon
                var zM = if (ny < -0.04f) (eyeY / (-ny * tanV)).coerceAtMost(12f) else 0f

                // Check Person A at z = 1.65 m
                val xAtA = nx * 1.65f * tanH
                val yAtA = eyeY + ny * 1.65f * tanV
                if (xAtA in -0.22f..0.22f && yAtA in 0.02f..1.72f) {
                    zM = 1.65f
                } else {
                    // Check Person B at z = 3.10 m
                    val xAtB = nx * 3.10f * tanH
                    val yAtB = eyeY + ny * 3.10f * tanV
                    if (xAtB in 1.25f..1.70f && yAtB in 0.02f..1.70f) {
                        zM = 3.10f
                    }
                }
                if (zM in 0.35f..10.0f) {
                    samples[v * w + u] = (zM * 1000f).toInt().toShort()
                }
            }
        }
        // Inject isolated 1-pixel ToF flying-pixel noise spike at 0.85 m -> must be rejected!
        samples[24 * w + 16] = 850.toShort()

        val stamp = Stamp(1L, 1_000_000_000L)
        val depthFrame = DepthFrame(stamp, w, h, 0.35f, 8.0f, samples, hfov, vfov)
        val headPose = Pose(Vec3(0f, eyeY, 0f))

        val clusters = DepthSpaceProjector.extractObstaclesFromDepth(depthFrame, headPose)
        assertEquals(2, clusters.size, "Expected exactly 2 human clusters: $clusters")

        val nearHuman = clusters.minBy { abs(it.center.z) }
        val farHuman = clusters.maxBy { abs(it.center.z) }

        assertEquals(SemanticClass.HUMAN, nearHuman.semantic)
        assertTrue(abs(nearHuman.center.z - (-1.65f)) <= 0.14f, "Near z=${nearHuman.center.z}")
        assertTrue(abs(nearHuman.center.x) <= 0.12f, "Near x=${nearHuman.center.x}")

        assertEquals(SemanticClass.HUMAN, farHuman.semantic)
        assertTrue(abs(farHuman.center.z - (-3.10f)) <= 0.18f, "Far z=${farHuman.center.z}")
        assertTrue(abs(farHuman.center.x - 1.47f) <= 0.18f, "Far x=${farHuman.center.x}")
    }

    @Test
    fun enriches2DSignDetectionsWithTrueMetricDepthAndFormatsDistancePrompt() {
        val w = 80
        val h = 60
        val samples = ShortArray(w * h) // 0 = sky background
        // Elevated traffic signal housing around u in [54..66], v in [8..22] at planar Z = 5.20 m
        for (v in 8..22) {
            for (u in 54..66) {
                samples[v * w + u] = 5200.toShort()
            }
        }
        val stamp = Stamp(2L, 2_000_000_000L)
        val depthFrame = DepthFrame(stamp, w, h, 0.35f, 12.0f, samples, 66f, 52f)
        val raw = listOf(
            Salient2DDetection(
                category = VisualSignCategory.TRAFFIC_LIGHT_RED,
                roi = Roi(56 / 80f, 10 / 60f, 64 / 80f, 18 / 60f),
                confidence = 0.94f,
                stamp = stamp,
            ),
        )
        val enriched = DepthSpaceProjector.enrichDetectionsWithDistance(raw, depthFrame, Pose(Vec3(0f, 1.6f, 0f)))
        val dist = assertNotNull(enriched.single().estimatedDistanceM)
        // Radial distance from (0, 1.6, 0) to off-axis lamp at Z = 5.20 m is ~5.4-5.7 m
        assertTrue(dist in 5.15f..5.85f, "Unexpected radial distance: $dist")
        val prompt = enriched.single().formatAnnouncementZh()
        assertTrue(prompt == "红灯停，5米" || prompt == "红灯停，6米", "Unexpected terse prompt: $prompt")
    }

    @Test
    fun measuresLaserRangeSlantClearanceZeroEchoAndTwoPointPassageWidth() {
        val w = 80
        val h = 60
        val samples = ShortArray(w * h)
        // Center sightline patch around (aimU=0.50 -> u=40, aimV=0.62 -> v=37) at 3.40 m (3400 mm), with one noisy 0 mm hole
        for (v in 36..38) {
            for (u in 39..41) {
                samples[v * w + u] = 3400.toShort()
            }
        }
        samples[37 * w + 40] = 0
        val stamp = Stamp(3L, 3_000_000_000L)
        val depthFrame = DepthFrame(stamp, w, h, 0.35f, 12.0f, samples, 74f, 58f)
        val headPose = Pose(Vec3(0f, 1.6f, 0f))

        val reading = DepthSpaceProjector.measureLaserRange(
            enabled = true,
            headPose = headPose,
            depthFrame = depthFrame,
            meshSnapshot = null,
            pointingRay = null,
            anchorA = Vec3(-0.95f, 0.4f, -3.0f),
            anchorB = Vec3(0.90f, 0.4f, -3.0f),
        )
        assertTrue(reading.hasValidEcho)
        val slant = assertNotNull(reading.slantDistanceM)
        val clearance = assertNotNull(reading.horizontalClearanceM)
        assertTrue(slant in 3.38f..3.45f, "Unexpected slant distance: $slant")
        assertTrue(clearance in 3.05f..3.15f, "Unexpected horizontal body clearance: $clearance")
        val span = assertNotNull(reading.measuredSpanM)
        assertTrue(span in 1.84f..1.86f, "Unexpected 2-point span: $span")
        assertTrue(reading.isSpanPassable == true)

        // Aiming into a 0 mm specular puddle / sky void returns null slantDistanceM ("无深度回波")
        val emptyFrame = DepthFrame(stamp, w, h, 0.35f, 12.0f, ShortArray(w * h), 74f, 58f)
        val noEcho = DepthSpaceProjector.measureLaserRange(
            enabled = true,
            headPose = headPose,
            depthFrame = emptyFrame,
            meshSnapshot = null,
            pointingRay = null,
            anchorA = Vec3(-0.30f, 0f, -2f),
            anchorB = Vec3(0.32f, 0f, -2f),
        )
        assertTrue(!noEcho.hasValidEcho)
        assertTrue(noEcho.isSpanPassable == false)
    }

    @Test
    fun depthDiscontinuityDetectorIgnoresFlatFloorGradientAndExtractsTruePhysicalStepEdges() {
        val w = 64
        val h = 48
        val headPose = Pose(Vec3(0f, 1.6f, 0f))
        val tanHalfV = kotlin.math.tan(58.0 * kotlin.math.PI / 360.0).toFloat()

        // 1. Pure flat floor plane (1/Z linear in v, simulating patterned carpet or tile grout with zero 3D step)
        val flatFloor = ShortArray(w * h)
        for (v in 0 until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            val zM = if (ny < -0.10f) (1.6f / (-ny * tanHalfV)).coerceIn(0.6f, 9.0f) else 8.5f
            val mm = (zM * 1000f).toInt().toShort()
            for (u in 0 until w) flatFloor[v * w + u] = mm
        }
        val flatFrame = DepthFrame(Stamp(10L, 10_000_000L), w, h, 0.35f, 12.0f, flatFloor, 74f, 58f)
        // Below horizon (v > h/2), flat inclined floor must produce ZERO false texture edges
        val flatFloorEdges = DepthSpaceProjector.extractDepthDiscontinuitySegments(flatFrame, headPose)
            .filter { it.start.v > 0.56f && it.end.v > 0.56f }
        assertTrue(flatFloorEdges.isEmpty(), "Expected zero edges on flat floor, got $flatFloorEdges")

        // 2. Insert a true 3D physical bollard / table box at Z = 1.45 m in front of background Z = 4.20 m
        val withObstacle = flatFloor.copyOf()
        for (v in 16..34) {
            for (u in 24..38) {
                withObstacle[v * w + u] = 1450.toShort()
            }
        }
        val stepFrame = DepthFrame(Stamp(11L, 20_000_000L), w, h, 0.35f, 12.0f, withObstacle, 74f, 58f)
        val edges = DepthSpaceProjector.extractDepthDiscontinuitySegments(stepFrame, headPose)
        assertTrue(edges.size >= 3, "Expected physical boundary segments around 1.45m obstacle, got ${edges.size}")
        assertTrue(edges.any { it.risk == com.blindassist.contracts.RiskLevel.CRITICAL })
    }

    @Test
    fun extractsHeadLevelOverhangingBarClustersAndSkyBoundaryEdgesWithoutSpeckleFalsePositives() {
        val w = 80
        val h = 60
        val hfov = 66f
        val vfov = 52f
        val tanH = tan(hfov * PI / 360.0).toFloat()
        val tanV = tan(vfov * PI / 360.0).toFloat()
        val headPose = Pose(Vec3(0f, 1.50f, 0f))

        // 1. Head-level floating bar (0.35 m tall x 0.80 m wide at y = 1.55 m) against 0 mm sky across 1.4 m..2.6 m
        for (distM in listOf(1.4f, 1.8f, 2.2f, 2.6f)) {
            val samples = ShortArray(w * h)
            for (v in 0 until h) {
                val ny = 1f - 2f * (v + 0.5f) / h
                val y = headPose.position.y + ny * distM * tanV
                if (y !in 1.375f..1.725f) continue
                for (u in 0 until w) {
                    val nx = 2f * (u + 0.5f) / w - 1f
                    val x = nx * distM * tanH
                    if (x in -0.40f..0.40f) {
                        samples[v * w + u] = (distM * 1000f).toInt().toShort()
                    }
                }
            }
            val depthFrame = DepthFrame(Stamp(20L, 20_000_000L), w, h, 0.35f, 8.0f, samples, hfov, vfov)
            val clusters = DepthSpaceProjector.extractObstaclesFromDepth(depthFrame, headPose)
            assertEquals(1, clusters.size, "Expected 1 overhang cluster at dist=$distM, got $clusters")
            assertEquals(SemanticClass.OBSTACLE_GENERIC, clusters.single().semantic)
            assertEquals("悬空障碍", clusters.single().label)

            val edges = DepthSpaceProjector.extractDepthDiscontinuitySegments(depthFrame, headPose)
            assertTrue(
                edges.any { it.isOverheadOrDrop },
                "Expected at least one isOverheadOrDrop=true DepthEdgeSegment at dist=$distM, got $edges",
            )
        }

        // 2. Flat wall + flat floor with 15% random 0 mm dropout holes must NOT create false overhang clusters
        val flatSamples = ShortArray(w * h)
        var rng = 0x13579BDFu
        for (v in 0 until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            for (u in 0 until w) {
                rng = rng * 1664525u + 1013904223u
                val dropOut = (rng shr 16) % 100u < 15u
                if (dropOut) continue
                val zM = if (ny < -0.15f) {
                    minOf(2.4f, headPose.position.y / (-ny * tanV))
                } else {
                    2.4f
                }
                if (zM in 0.35f..8.0f) {
                    flatSamples[v * w + u] = (zM * 1000f).toInt().toShort()
                }
            }
        }
        val noisyFlatFrame = DepthFrame(Stamp(21L, 21_000_000L), w, h, 0.35f, 8.0f, flatSamples, hfov, vfov)
        val flatClusters = DepthSpaceProjector.extractObstaclesFromDepth(noisyFlatFrame, headPose)
        assertTrue(
            flatClusters.none { it.label == "悬空障碍" },
            "Random 15% 0 mm dropouts on wall/floor must not produce overhang clusters: $flatClusters",
        )
        val floorNoiseEdges = DepthSpaceProjector.extractDepthDiscontinuitySegments(noisyFlatFrame, headPose)
            .filter { it.start.v > 0.62f && it.end.v > 0.62f }
        assertTrue(
            floorNoiseEdges.isEmpty(),
            "Random 15% 0 mm dropouts on floor must not produce floor edge segments: $floorNoiseEdges",
        )
    }
}
