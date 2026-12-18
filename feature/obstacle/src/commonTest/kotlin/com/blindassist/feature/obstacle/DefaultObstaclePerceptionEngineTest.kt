package com.blindassist.feature.obstacle

import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.ObstacleSensitivityTier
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

    @Test
    fun promotesOncomingCollisionWalkerAndSuppressesRecedingOrSafeLateralCrowdPassersby() {
        val engine = DefaultObstaclePerceptionEngine()
        val headPos = Vec3(0f, 1.6f, 0f)
        val userVel = Vec3(0f, 0f, -0.8f) // walking forward along -Z at 0.8 m/s

        // Frame 1 (t = 0.0 s): seed 3 pedestrians in the WARN range (~1.7 - 2.3 m)
        val t1 = Stamp(1L, 1_000_000_000L)
        engine.evaluate(
            SensorFrame(
                stamp = t1,
                headPose = Pose(headPos),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = t1,
                    boxes = listOf(
                        // 1) Oncoming pedestrian directly ahead walking +Z toward user at 1.3 m/s
                        MeshBoxSummary("ped_oncoming", Vec3(0.05f, 0.85f, -2.35f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // 2) Same-direction pedestrian ahead walking -Z away at 1.1 m/s (faster than user)
                        MeshBoxSummary("ped_receding", Vec3(-0.15f, 0.85f, -1.75f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // 3) Lateral sidewalk passerby on left lane (x = -1.35 m -> CPA clearance > 0.65 m)
                        MeshBoxSummary("ped_lateral", Vec3(-1.35f, 0.85f, -1.95f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        )

        // Frame 2 (t = 0.20 s): advance each pedestrian along their velocity vector
        val t2 = Stamp(2L, 1_200_000_000L)
        val hazards = engine.evaluate(
            SensorFrame(
                stamp = t2,
                headPose = Pose(Vec3(0f, 1.6f, -0.16f)),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = t2,
                    boxes = listOf(
                        // Moved +0.26 m toward user (+1.3 m/s); clearance ~ 1.36 m, closing speed 2.1 m/s -> TTC ~ 0.65 s <= 1.2 s!
                        MeshBoxSummary("ped_oncoming", Vec3(0.05f, 0.85f, -2.09f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // Moved -0.22 m forward (-1.1 m/s); receding relative to user -> downgraded to LOW
                        MeshBoxSummary("ped_receding", Vec3(-0.15f, 0.85f, -1.97f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        // Moved +0.22 m along left lane (x = -1.35 m); safe CPA clearance > 0.65 m -> downgraded to LOW
                        MeshBoxSummary("ped_lateral", Vec3(-1.35f, 0.85f, -1.73f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        )

        val byId = hazards.associateBy { it.id }
        val oncoming = byId.getValue("ped_oncoming")
        assertEquals(RiskLevel.CRITICAL, oncoming.risk)
        assertEquals("迎面行人", oncoming.label)
        assertTrue((oncoming.ttcSec ?: 99f) <= 1.2f)

        assertEquals(RiskLevel.LOW, byId.getValue("ped_receding").risk)
        assertEquals(RiskLevel.LOW, byId.getValue("ped_lateral").risk)
    }

    @Test
    fun persistsPhysicalObstaclesAcrossMultiFrameDropoutsAndBoundaryOscillationWithoutFlicker() {
        val engine = DefaultObstaclePerceptionEngine()
        val headPose = Pose(Vec3(0f, 1.6f, 0f))

        // Frame 1 (t = 1.0 s): bollard detected at clearance ~ 1.80 m (WARN)
        val s1 = Stamp(1L, 1_000_000_000L)
        val bollard = MeshBoxSummary("bollard_1", Vec3(0f, 0.5f, -2.25f), Vec3(0.30f, 1.0f, 0.30f), SemanticClass.CHAIR, "路桩")
        val h1 = engine.evaluate(SensorFrame(s1, headPose, meshSnapshot = MeshSnapshot(s1, listOf(bollard))))
        assertEquals(RiskLevel.WARN, h1.single().risk)

        // Frames 2..4 (t = 1.2..1.6 s): sensor momentarily misses the bollard (empty mesh boxes),
        // physical object must coast steadily without blinking off!
        for (step in 1..3) {
            val st = Stamp(1L + step, 1_000_000_000L + step * 200_000_000L)
            val coasted = engine.evaluate(SensorFrame(st, headPose, meshSnapshot = MeshSnapshot(st, emptyList())))
            assertEquals(1, coasted.size, "Marker blinked off at dropout step $step")
            assertEquals("bollard_1", coasted.single().id)
            assertEquals(RiskLevel.WARN, coasted.single().risk)
        }

        // Frame 5 (t = 1.8 s): bollard re-observed slightly past 2.00 m nominal cutoff (clearance ~ 2.18 m < 2.38 m hysteresis exit);
        // Schmitt-trigger hysteresis must hold WARN steady instead of flickering WARN -> LOW -> WARN!
        val s5 = Stamp(5L, 1_800_000_000L)
        val slightlyFarther = bollard.copy(center = Vec3(0f, 0.5f, -2.63f))
        val h5 = engine.evaluate(SensorFrame(s5, headPose, meshSnapshot = MeshSnapshot(s5, listOf(slightlyFarther))))
        assertEquals(RiskLevel.WARN, h5.single().risk)

        // Fail-Closed check: TrackingHealth.LOST must still clear persisted tracks in 0 ms
        val sLost = Stamp(6L, 2_000_000_000L)
        val lost = engine.evaluate(SensorFrame(sLost, headPose, meshSnapshot = MeshSnapshot(sLost, emptyList()), health = TrackingHealth.LOST))
        assertEquals(RiskLevel.UNKNOWN, lost.single().risk)
    }

    @Test
    fun obstacleSensitivityTierScalesWarnAndCriticalThresholdsImmediately() {
        val engine = DefaultObstaclePerceptionEngine()
        val headPose = Pose(Vec3(0f, 1.6f, 0f))
        // Clearance ~ 2.25 m (center at -2.75 m, half-depth 0.15 m + body radius 0.35 m -> 2.25 m)
        val target = MeshBoxSummary("post", Vec3(0f, 0.8f, -2.75f), Vec3(0.30f, 1.2f, 0.30f), SemanticClass.COLUMN)

        val s1 = Stamp(1L, 1_000_000_000L)
        val std = engine.evaluate(
            SensorFrame(s1, headPose, meshSnapshot = MeshSnapshot(s1, listOf(target))),
            emptyList(),
            ObstacleSensitivityTier.STANDARD,
        )
        assertEquals(RiskLevel.LOW, std.single().risk)

        val s2 = Stamp(2L, 1_100_000_000L)
        val early = engine.evaluate(
            SensorFrame(s2, headPose, meshSnapshot = MeshSnapshot(s2, listOf(target))),
            emptyList(),
            ObstacleSensitivityTier.OUTDOOR_EARLY,
        )
        assertEquals(RiskLevel.WARN, early.single().risk)

        // Switching down to INDOOR_COMPACT expires prior threat hold immediately
        val s3 = Stamp(3L, 1_200_000_000L)
        val compact = engine.evaluate(
            SensorFrame(s3, headPose, meshSnapshot = MeshSnapshot(s3, listOf(target))),
            emptyList(),
            ObstacleSensitivityTier.INDOOR_COMPACT,
        )
        assertEquals(RiskLevel.LOW, compact.single().risk)
    }

    @Test
    fun parallelLateralPasserbyStaysLowAcrossEntirePassIncludingAbeamWithoutFrameOneSeedBlink() {
        for (lateralX in listOf(-0.75f, -1.10f)) {
            val engine = DefaultObstaclePerceptionEngine()
            val userVel = Vec3(0f, 0f, -0.8f)
            // Walk passerby from z_rel = -3.5 m all the way past abeam (z_rel = 0) to z_rel = +1.0 m
            val dtSec = 0.20f
            val passerbyVz = 1.0f // walking +Z relative to world (1.8 m/s relative closing until abeam)
            var frameIdx = 0L
            for (step in 0..12) {
                val tSec = step * dtSec
                val userZ = -0.8f * tSec
                val pedZ = -3.50f + passerbyVz * tSec
                val stamp = Stamp(++frameIdx, 1_000_000_000L + (tSec * 1_000_000_000L).toLong())
                val hazards = engine.evaluate(
                    SensorFrame(
                        stamp = stamp,
                        headPose = Pose(Vec3(0f, 1.6f, userZ)),
                        velocityHint = userVel,
                        meshSnapshot = MeshSnapshot(
                            stamp = stamp,
                            boxes = listOf(
                                MeshBoxSummary(
                                    id = "parallel_ped",
                                    center = Vec3(lateralX, 0.85f, pedZ),
                                    size = Vec3(0.50f, 1.70f, 0.45f),
                                    semantic = SemanticClass.HUMAN,
                                    isDynamic = true,
                                ),
                            ),
                        ),
                    ),
                )
                for (h in hazards) {
                    assertEquals(
                        RiskLevel.LOW,
                        h.risk,
                        "Parallel passerby at x=$lateralX step=$step zRel=${pedZ - userZ} triggered false ${h.risk}",
                    )
                }
            }
        }
    }

    @Test
    fun recedingWalkerHasZeroWarnFlashOnSeedFrameAndCurvesAwayClearQuicklyWhileThreatsPromoteCritical() {
        val engine = DefaultObstaclePerceptionEngine()
        val userVel = Vec3(0f, 0f, -0.8f)

        // Frame 1: receding walker spawns inside WARN zone (z = -1.75 m), static chair in WARN zone (z = -1.75 m)
        val t1 = Stamp(1L, 1_000_000_000L)
        val h1 = engine.evaluate(
            SensorFrame(
                stamp = t1,
                headPose = Pose(Vec3(0f, 1.6f, 0f)),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = t1,
                    boxes = listOf(
                        MeshBoxSummary("ped_recede", Vec3(-0.15f, 0.85f, -1.75f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        MeshBoxSummary("static_chair", Vec3(0.55f, 0.45f, -1.75f), Vec3(0.50f, 0.90f, 0.50f), SemanticClass.CHAIR),
                        MeshBoxSummary("ped_diag_cutin", Vec3(-1.40f, 0.85f, -2.50f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        MeshBoxSummary("ped_headon", Vec3(0.05f, 0.85f, -2.40f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        ).associateBy { it.id }

        // Receding human seed frame 1 must be LOW (no 1-frame WARN blink); static obstacle must be instant WARN!
        assertEquals(RiskLevel.LOW, h1.getValue("ped_recede").risk)
        assertEquals(RiskLevel.WARN, h1.getValue("static_chair").risk)

        // Frames 2..4: advance receding, 45-deg cut-in, and head-on walkers
        for (step in 1..3) {
            val tSec = step * 0.20f
            val userZ = -0.8f * tSec
            val stamp = Stamp(1L + step, 1_000_000_000L + (tSec * 1_000_000_000L).toLong())
            val h = engine.evaluate(
                SensorFrame(
                    stamp = stamp,
                    headPose = Pose(Vec3(0f, 1.6f, userZ)),
                    velocityHint = userVel,
                    meshSnapshot = MeshSnapshot(
                        stamp = stamp,
                        boxes = listOf(
                            MeshBoxSummary("ped_recede", Vec3(-0.15f, 0.85f, -1.75f - 1.10f * tSec), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                            MeshBoxSummary("ped_diag_cutin", Vec3(-1.40f + 0.90f * tSec, 0.85f, -2.50f + 0.90f * tSec), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                            MeshBoxSummary("ped_headon", Vec3(0.05f, 0.85f, -2.40f + 1.30f * tSec), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                        ),
                    ),
                ),
            ).associateBy { it.id }

            assertEquals(RiskLevel.LOW, h.getValue("ped_recede").risk, "Receding walker must stay LOW on step $step")
            assertEquals(RiskLevel.CRITICAL, h.getValue("ped_diag_cutin").risk, "45-deg cut-in must be CRITICAL on step $step")
            assertEquals(RiskLevel.CRITICAL, h.getValue("ped_headon").risk, "Head-on walker must be CRITICAL on step $step")
        }

        // Now head-on walker curves away onto safe receding/lateral lane -> must immediately release to LOW without stuck hold
        val tCurve = Stamp(5L, 1_800_000_000L)
        val hCurve = engine.evaluate(
            SensorFrame(
                stamp = tCurve,
                headPose = Pose(Vec3(0f, 1.6f, -0.64f)),
                velocityHint = userVel,
                meshSnapshot = MeshSnapshot(
                    stamp = tCurve,
                    boxes = listOf(
                        MeshBoxSummary("ped_headon", Vec3(0.85f, 0.85f, -1.90f), Vec3(0.50f, 1.70f, 0.45f), SemanticClass.HUMAN, isDynamic = true),
                    ),
                ),
            ),
        ).associateBy { it.id }
        assertEquals(RiskLevel.LOW, hCurve.getValue("ped_headon").risk)
    }
}
