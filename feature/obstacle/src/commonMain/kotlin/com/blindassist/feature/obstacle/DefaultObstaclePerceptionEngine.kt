package com.blindassist.feature.obstacle

import com.blindassist.contracts.Hazard
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.ObstaclePerceptionEngine
import com.blindassist.contracts.ObstacleSensitivityTier
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.SensorFrame
import com.blindassist.contracts.TrackedObject
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.geometry.DepthSpaceProjector
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure-Kotlin real-time obstacle & dynamic crowd perception engine hardened against marker flicker.
 *
 * Anti-flicker & High-Recall ("宁可错杀不可放过") guarantees:
 * 1. **Temporal Coasting (Object Persistence)**: Physical obstacles cannot vanish in a single frame.
 *    Unmatched 3D depth tracks coast kinematically for up to `1.35 s` (`DEPTH_COAST_NS`) and confirmed
 *    mesh hazards coast for up to `1.20 s` (`MESH_COAST_NS`) across transient sensor/occlusion dropouts.
 * 2. **Schmitt-Trigger Risk Hysteresis + Sticky Threat Latch**:
 *    - Upgrades (`LOW -> WARN -> CRITICAL`) take effect in `0 ms`.
 *    - Confirmed `WARN`/`CRITICAL` threats latch for `1.40 s` (`THREAT_HOLD_NS`) and require spatial
 *      retreat margins (`+0.22 m` for `CRITICAL`, `+0.38 m` for `WARN`) before downgrading, eliminating
 *      boundary blink while still disambiguating receding/safe-lateral crowd passersby.
 * 3. **Fail-Closed Safety**: `TrackingHealth.LOST` or `worldEpoch` changes clear all state immediately (`0 ms`).
 */
class DefaultObstaclePerceptionEngine(
    private val criticalDistanceM: Float = 0.90f,
    private val warnDistanceM: Float = 2.00f,
    private val maxDetectionRangeM: Float = 4.50f,
    private val criticalTtcSec: Float = 1.2f,
    private val warnTtcSec: Float = 2.6f,
    private val forwardHalfFovDeg: Float = 80f,
) : ObstaclePerceptionEngine {

    companion object {
        private const val DEPTH_COAST_NS = 1_350_000_000L
        private const val DEPTH_PRUNE_NS = 1_650_000_000L
        private const val MESH_COAST_NS = 1_200_000_000L
        private const val MOTION_PRUNE_NS = 2_000_000_000L
        private const val THREAT_HOLD_NS = 1_400_000_000L
        private const val CRITICAL_EXIT_MARGIN_M = 0.22f
        private const val WARN_EXIT_MARGIN_M = 0.38f
        private const val MAX_COAST_SHIFT_M = 0.36f
    }

    private data class TrackedMotion(
        val lastBox: MeshBoxSummary,
        val lastCenter: Vec3,
        val velocity: Vec3,
        val lastTimeNs: Long,
        val lastObservedNs: Long,
        val sampleCount: Int,
        val latchedRisk: RiskLevel = RiskLevel.LOW,
        val riskHoldUntilNs: Long = 0L,
    )

    private data class PersistentDepthTrack(
        val id: String,
        val center: Vec3,
        val size: Vec3,
        val velocity: Vec3,
        val semantic: SemanticClass,
        val label: String?,
        val imageRoi: Roi?,
        val contourPolygon: List<NormalizedPoint>,
        val lastSeenNs: Long,
        val hits: Int,
    )

    private var trackedEpoch: Long = Long.MIN_VALUE
    private var lastSensitivity: ObstacleSensitivityTier = ObstacleSensitivityTier.STANDARD
    private var nextDepthTrackSeq: Long = 1L
    private val motionByBoxId = LinkedHashMap<String, TrackedMotion>()
    private val depthTracks = ArrayList<PersistentDepthTrack>()

    override fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject>,
    ): List<Hazard> = evaluate(frame, semanticCache, ObstacleSensitivityTier.STANDARD)

    override fun evaluate(
        frame: SensorFrame,
        semanticCache: List<TrackedObject>,
        sensitivity: ObstacleSensitivityTier,
    ): List<Hazard> {
        val activeCriticalM = if (sensitivity == ObstacleSensitivityTier.STANDARD) {
            criticalDistanceM
        } else {
            criticalDistanceM * (sensitivity.criticalDistanceM / ObstacleSensitivityTier.STANDARD.criticalDistanceM)
        }
        val activeWarnM = if (sensitivity == ObstacleSensitivityTier.STANDARD) {
            warnDistanceM
        } else {
            warnDistanceM * (sensitivity.warnDistanceM / ObstacleSensitivityTier.STANDARD.warnDistanceM)
        }
        val activeMaxRangeM = if (sensitivity == ObstacleSensitivityTier.STANDARD) {
            maxDetectionRangeM
        } else {
            maxDetectionRangeM * (sensitivity.maxDetectionRangeM / ObstacleSensitivityTier.STANDARD.maxDetectionRangeM)
        }
        if (sensitivity != lastSensitivity) {
            lastSensitivity = sensitivity
            for ((id, trk) in motionByBoxId) {
                motionByBoxId[id] = trk.copy(latchedRisk = RiskLevel.LOW, riskHoldUntilNs = 0L)
            }
        }
        val mesh = frame.meshSnapshot
        val depth = frame.depthFrame?.takeIf { it.depthMillimeters != null }
        if (frame.health == TrackingHealth.LOST || (mesh == null && depth == null)) {
            motionByBoxId.clear()
            depthTracks.clear()
            return listOf(
                Hazard(
                    id = "tracking_unknown",
                    stamp = frame.stamp,
                    worldPosition = SpatialMath.add(
                        frame.headPose.position,
                        SpatialMath.forwardHorizontal(frame.headPose.rotation),
                    ),
                    size = Vec3(0.5f, 0.5f, 0.5f),
                    distanceM = 0f,
                    azimuthDeg = 0f,
                    ttcSec = null,
                    semantic = SemanticClass.UNKNOWN,
                    label = if (frame.health == TrackingHealth.LOST) "追踪丢失，请谨慎行进" else "环境未扫描",
                    confidence = 1f,
                    risk = RiskLevel.UNKNOWN,
                ),
            )
        }

        if (frame.stamp.worldEpoch != trackedEpoch) {
            motionByBoxId.clear()
            depthTracks.clear()
            trackedEpoch = frame.stamp.worldEpoch
        }
        val nowNs = frame.stamp.timeNs
        pruneStaleTracks(nowNs)

        val observedMeshBoxes = mesh?.boxes.orEmpty()
        val observedIds = HashSet<String>(observedMeshBoxes.size + 8)
        observedMeshBoxes.forEach { observedIds += it.id }

        // Registered spatial meshes are complete anchor snapshots. A removed anchor has
        // been explicitly invalidated, while an unregistered per-frame feed can drop detections.
        if (mesh != null && frame.registration != null) {
            motionByBoxId.keys.removeAll { it !in observedIds && !it.startsWith("depth_trk_") }
        }
        val meshWithCoasted = if (mesh != null && frame.registration == null) {
            coastMissingConfirmedMeshBoxes(observedMeshBoxes, observedIds, nowNs)
        } else {
            observedMeshBoxes
        }

        val combinedBoxes = if (depth != null) {
            val rawClusters = DepthSpaceProjector.extractObstaclesFromDepth(
                depthFrame = depth,
                headPose = frame.headPose,
                maxClusterRangeM = activeMaxRangeM + 0.45f,
            )
            val (trackedDepthBoxes, directlyMatchedDepthIds) = associateAndCoastDepthClusters(rawClusters, nowNs)
            observedIds.addAll(directlyMatchedDepthIds)
            mergeMeshAndDepthBoxes(meshWithCoasted, trackedDepthBoxes)
        } else {
            meshWithCoasted
        }

        val travelDir = resolveTravelDirection(frame)
        val validSemantic = semanticCache.filter { it.stamp.worldEpoch == frame.stamp.worldEpoch }

        return combinedBoxes
            .asSequence()
            .filterNot { it.isPlanarSurfaceTarget }
            .filter { it.semantic != SemanticClass.FLOOR && it.semantic != SemanticClass.CEILING }
            .mapNotNull { box ->
                val isDirectlyObserved = box.id in observedIds
                val motion = updateBoxMotion(box, nowNs, isDirectlyObserved)
                val clearanceM = SpatialMath.bodyClearanceDistanceM(frame.headPose.position, box)
                if (clearanceM > activeMaxRangeM + WARN_EXIT_MARGIN_M) return@mapNotNull null

                val azimuth = SpatialMath.horizontalAzimuthDeg(
                    forwardDir = travelDir,
                    fromPos = frame.headPose.position,
                    targetPos = box.center,
                )
                val fovAllowance = if (motion.latchedRisk.severity >= RiskLevel.WARN.severity) {
                    forwardHalfFovDeg + 14f
                } else {
                    forwardHalfFovDeg
                }
                if (abs(azimuth) > fovAllowance && clearanceM > activeCriticalM + CRITICAL_EXIT_MARGIN_M) {
                    return@mapNotNull null
                }
                if (clearanceM > activeMaxRangeM && motion.latchedRisk.severity < RiskLevel.WARN.severity) {
                    return@mapNotNull null
                }

                val matchedSemantic = validSemantic.minByOrNull {
                    SpatialMath.distance(it.worldPosition, box.center)
                }?.takeIf { SpatialMath.distance(it.worldPosition, box.center) < 0.75f }

                val effectiveSemantic = matchedSemantic?.semantic ?: box.semantic
                val obsSpeed = SpatialMath.length(Vec3(motion.velocity.x, 0f, motion.velocity.z))
                val isMovingAgent = motion.sampleCount >= 2 &&
                    (box.isDynamic || effectiveSemantic == SemanticClass.HUMAN) &&
                    obsSpeed >= 0.22f

                val approach = SpatialMath.evaluateDynamicApproach(
                    userPos = frame.headPose.position,
                    userVelocity = frame.velocityHint,
                    obstaclePos = box.center,
                    obstacleVelocity = if (isMovingAgent) motion.velocity else null,
                    clearanceDistanceM = clearanceM,
                    combinedRadiusM = 0.30f + maxOf(box.size.x, box.size.z) * 0.5f,
                )
                val ttc = if (isMovingAgent) {
                    approach.effectiveTtcSec
                } else {
                    SpatialMath.estimateTtcSec(
                        userPos = frame.headPose.position,
                        velocity = frame.velocityHint,
                        obstaclePos = box.center,
                        clearanceDistanceM = clearanceM,
                    )
                }

                val isHumanOrDynamic = box.isDynamic || effectiveSemantic == SemanticClass.HUMAN
                val unconfirmedDynamicSeed = isHumanOrDynamic && motion.sampleCount == 1
                val personalContactEnvelope = clearanceM <= 0.12f || (clearanceM <= 0.22f && abs(azimuth) <= 45f)

                // Suppress false WARN/CRITICAL alarms on pedestrians walking safely away or on a parallel lane
                val safePassingPedestrian = isMovingAgent &&
                    !personalContactEnvelope &&
                    (
                        (approach.closingSpeedMps <= 0.08f && (clearanceM > 0.32f || abs(azimuth) > 50f)) ||
                            (approach.cpaClearanceM >= 0.16f && (clearanceM > 0.32f || abs(azimuth) > 48f))
                        )

                val isStairHazard = effectiveSemantic == SemanticClass.STAIRWAY && clearanceM <= activeWarnM
                val rawRisk = when {
                    safePassingPedestrian -> RiskLevel.LOW
                    clearanceM <= activeCriticalM -> RiskLevel.CRITICAL
                    unconfirmedDynamicSeed -> RiskLevel.LOW
                    ttc != null && ttc <= criticalTtcSec && (!isMovingAgent || approach.cpaClearanceM <= 0.48f) -> RiskLevel.CRITICAL
                    isStairHazard -> RiskLevel.CRITICAL
                    clearanceM <= activeWarnM -> RiskLevel.WARN
                    ttc != null && ttc <= warnTtcSec -> RiskLevel.WARN
                    else -> RiskLevel.LOW
                }

                val effectiveRisk = applyFailSafeRiskHysteresis(
                    box = box,
                    effectiveSemantic = effectiveSemantic,
                    motion = motion,
                    rawRisk = rawRisk,
                    safePassingPedestrian = safePassingPedestrian,
                    clearanceM = clearanceM,
                    ttc = ttc,
                    nowNs = nowNs,
                    activeCriticalM = activeCriticalM,
                    activeWarnM = activeWarnM,
                )

                val baseLabel = matchedSemantic?.label ?: box.label ?: effectiveSemantic.displayNameZh
                val effectiveLabel = if (isMovingAgent && effectiveSemantic == SemanticClass.HUMAN &&
                    (box.label == null || box.label == SemanticClass.HUMAN.displayNameZh)
                ) {
                    classifyPedestrianMotionLabel(
                        travelDir = travelDir,
                        obsVel = motion.velocity,
                        safePassing = safePassingPedestrian && effectiveRisk == RiskLevel.LOW,
                    )
                } else {
                    baseLabel
                }

                val projectedFallback = if (box.contourPolygon.isEmpty()) {
                    DepthSpaceProjector.projectBoxToViewportContour(
                        center = box.center,
                        size = box.size,
                        headPose = frame.headPose,
                        hfovDeg = depth?.hfovDeg ?: 66.0f,
                        vfovDeg = depth?.vfovDeg ?: 51.85f,
                    )
                } else {
                    null
                }
                val finalRoi = box.imageRoi ?: projectedFallback?.first
                val finalContour = if (box.contourPolygon.isNotEmpty()) {
                    box.contourPolygon
                } else {
                    projectedFallback?.second.orEmpty()
                }

                Hazard(
                    id = box.id,
                    stamp = frame.stamp,
                    worldPosition = box.center,
                    size = box.size,
                    distanceM = clearanceM,
                    azimuthDeg = azimuth,
                    ttcSec = ttc,
                    semantic = effectiveSemantic,
                    label = effectiveLabel,
                    confidence = matchedSemantic?.confidence ?: if (isDirectlyObserved) {
                        if (box.semantic != SemanticClass.UNKNOWN) 0.88f else 0.75f
                    } else {
                        0.72f
                    },
                    risk = effectiveRisk,
                    imageRoi = finalRoi,
                    contourPolygon = finalContour,
                    velocity = if (isMovingAgent) Vec3(motion.velocity.x, 0f, motion.velocity.z) else null,
                    closingSpeedMps = approach.closingSpeedMps.takeIf { it.isFinite() }?.coerceAtLeast(0f),
                )
            }
            .sortedWith(compareByDescending<Hazard> { it.risk.severity }.thenBy { it.distanceM })
            .toList()
    }

    private fun applyFailSafeRiskHysteresis(
        box: MeshBoxSummary,
        effectiveSemantic: SemanticClass,
        motion: TrackedMotion,
        rawRisk: RiskLevel,
        safePassingPedestrian: Boolean,
        clearanceM: Float,
        ttc: Float?,
        nowNs: Long,
        activeCriticalM: Float,
        activeWarnM: Float,
    ): RiskLevel {
        val prevRisk = motion.latchedRisk
        val prevHold = motion.riskHoldUntilNs
        val isHumanOrDynamic = box.isDynamic || effectiveSemantic == SemanticClass.HUMAN
        val unconfirmedDynamicSeed = isHumanOrDynamic && motion.sampleCount < 2

        val chosenRisk: RiskLevel
        var nextHold = prevHold

        if (rawRisk.severity > prevRisk.severity) {
            // 0 ms instant promotion ("不可放过")
            chosenRisk = rawRisk
            if (!unconfirmedDynamicSeed && rawRisk.severity >= RiskLevel.WARN.severity) {
                nextHold = nowNs + THREAT_HOLD_NS
            }
        } else if (rawRisk == prevRisk) {
            chosenRisk = rawRisk
            if (!unconfirmedDynamicSeed && rawRisk.severity >= RiskLevel.WARN.severity) {
                nextHold = nowNs + THREAT_HOLD_NS
            }
        } else {
            // Candidate downgrade (rawRisk < prevRisk):
            // Immediate release when a pedestrian curves into a safe passing/receding lane, or on frame-2 velocity disambiguation.
            if (safePassingPedestrian && rawRisk == RiskLevel.LOW) {
                chosenRisk = RiskLevel.LOW
            } else if (isHumanOrDynamic && motion.sampleCount == 2 && prevHold == 0L) {
                chosenRisk = rawRisk
            } else {
                val holdActive = nowNs < prevHold
                chosenRisk = when (prevRisk) {
                    RiskLevel.CRITICAL -> {
                        val stayCritical = clearanceM <= activeCriticalM + CRITICAL_EXIT_MARGIN_M ||
                            (ttc != null && ttc <= criticalTtcSec + 0.45f) ||
                            (holdActive && clearanceM <= activeCriticalM + 0.35f)
                        if (stayCritical) {
                            RiskLevel.CRITICAL
                        } else if (holdActive || clearanceM <= activeWarnM + WARN_EXIT_MARGIN_M) {
                            // Step down gracefully through WARN rather than blinking straight to LOW
                            RiskLevel.WARN
                        } else {
                            rawRisk
                        }
                    }
                    RiskLevel.WARN -> {
                        val stayWarn = (holdActive && clearanceM <= activeWarnM + 0.65f) ||
                            clearanceM <= activeWarnM + WARN_EXIT_MARGIN_M ||
                            (ttc != null && ttc <= warnTtcSec + 0.55f)
                        if (stayWarn) RiskLevel.WARN else rawRisk
                    }
                    else -> rawRisk
                }
            }
        }

        motionByBoxId[box.id] = motion.copy(
            latchedRisk = chosenRisk,
            riskHoldUntilNs = if (chosenRisk.severity >= RiskLevel.WARN.severity) nextHold else 0L,
        )
        return chosenRisk
    }

    private fun coastMissingConfirmedMeshBoxes(
        observedBoxes: List<MeshBoxSummary>,
        observedIds: Set<String>,
        nowNs: Long,
    ): List<MeshBoxSummary> {
        if (motionByBoxId.isEmpty()) return observedBoxes
        var extras: MutableList<MeshBoxSummary>? = null
        for ((id, trk) in motionByBoxId) {
            if (id in observedIds || id.startsWith("depth_trk_")) continue
            if (trk.latchedRisk.severity < RiskLevel.WARN.severity) continue
            val missedNs = nowNs - trk.lastObservedNs
            if (missedNs !in 1..MESH_COAST_NS) continue
            val dtTotalSec = (missedNs / 1_000_000_000f).coerceIn(0f, 1.2f)
            val coastOffset = clampHorizontalShift(
                Vec3(trk.velocity.x * dtTotalSec, 0f, trk.velocity.z * dtTotalSec),
                MAX_COAST_SHIFT_M,
            )
            val coastedCenter = SpatialMath.add(trk.lastBox.center, coastOffset)
            val overlapWithObserved = observedBoxes.any { obs ->
                hypot(obs.center.x - coastedCenter.x, obs.center.z - coastedCenter.z) < 0.45f
            }
            if (!overlapWithObserved) {
                if (extras == null) extras = ArrayList(4)
                extras.add(trk.lastBox.copy(center = coastedCenter))
            }
        }
        return if (extras == null) observedBoxes else observedBoxes + extras
    }

    private fun updateBoxMotion(
        box: MeshBoxSummary,
        nowNs: Long,
        directlyObserved: Boolean,
    ): TrackedMotion {
        val prev = motionByBoxId[box.id]
        if (prev == null) {
            val init = TrackedMotion(
                lastBox = box,
                lastCenter = box.center,
                velocity = Vec3.ZERO,
                lastTimeNs = nowNs,
                lastObservedNs = nowNs,
                sampleCount = 1,
            )
            if (motionByBoxId.size >= 72) {
                motionByBoxId.keys.firstOrNull()?.let { motionByBoxId.remove(it) }
            }
            motionByBoxId[box.id] = init
            return init
        }
        if (!directlyObserved) {
            val coasted = prev.copy(lastTimeNs = nowNs)
            motionByBoxId[box.id] = coasted
            return coasted
        }
        val dtSec = (nowNs - prev.lastObservedNs) / 1_000_000_000f
        if (dtSec !in 0.015f..1.35f) {
            val reset = TrackedMotion(
                lastBox = box,
                lastCenter = box.center,
                velocity = Vec3.ZERO,
                lastTimeNs = nowNs,
                lastObservedNs = nowNs,
                sampleCount = 1,
                latchedRisk = prev.latchedRisk,
                riskHoldUntilNs = prev.riskHoldUntilNs,
            )
            motionByBoxId[box.id] = reset
            return reset
        }
        val rawVel = Vec3(
            x = (box.center.x - prev.lastCenter.x) / dtSec,
            y = (box.center.y - prev.lastCenter.y) / dtSec,
            z = (box.center.z - prev.lastCenter.z) / dtSec,
        )
        if (SpatialMath.length(rawVel) > 8.0f) {
            val reset = TrackedMotion(
                lastBox = box,
                lastCenter = box.center,
                velocity = Vec3.ZERO,
                lastTimeNs = nowNs,
                lastObservedNs = nowNs,
                sampleCount = 1,
                latchedRisk = prev.latchedRisk,
                riskHoldUntilNs = prev.riskHoldUntilNs,
            )
            motionByBoxId[box.id] = reset
            return reset
        }
        val smoothed = if (prev.sampleCount == 1) {
            rawVel
        } else {
            Vec3(
                x = prev.velocity.x * 0.50f + rawVel.x * 0.50f,
                y = prev.velocity.y * 0.50f + rawVel.y * 0.50f,
                z = prev.velocity.z * 0.50f + rawVel.z * 0.50f,
            )
        }
        val next = TrackedMotion(
            lastBox = box,
            lastCenter = box.center,
            velocity = smoothed,
            lastTimeNs = nowNs,
            lastObservedNs = nowNs,
            sampleCount = (prev.sampleCount + 1).coerceAtMost(32),
            latchedRisk = prev.latchedRisk,
            riskHoldUntilNs = prev.riskHoldUntilNs,
        )
        motionByBoxId[box.id] = next
        return next
    }

    private fun pruneStaleTracks(nowNs: Long) {
        if (motionByBoxId.isNotEmpty()) {
            val iter = motionByBoxId.entries.iterator()
            while (iter.hasNext()) {
                val entry = iter.next()
                if (nowNs - entry.value.lastObservedNs > MOTION_PRUNE_NS) {
                    iter.remove()
                }
            }
        }
        if (depthTracks.isNotEmpty()) {
            depthTracks.removeAll { nowNs - it.lastSeenNs > DEPTH_PRUNE_NS }
        }
    }

    /**
     * Associates per-frame 3D depth clusters with persistent track IDs AND kinematically coasts
     * unmatched tracks across up to `1.35 s` of transient dropouts so real-world obstacles never blink.
     */
    private fun associateAndCoastDepthClusters(
        clusters: List<MeshBoxSummary>,
        nowNs: Long,
    ): Pair<List<MeshBoxSummary>, Set<String>> {
        val directlyMatchedIds = HashSet<String>()
        val result = ArrayList<MeshBoxSummary>(clusters.size + depthTracks.size)

        for (cluster in clusters) {
            var bestIdx = -1
            var bestDist = Float.POSITIVE_INFINITY
            for (i in depthTracks.indices) {
                val trk = depthTracks[i]
                // A new or updated track is already occupied in this exposure.
                if (trk.id in directlyMatchedIds) continue
                val person = trk.semantic == SemanticClass.HUMAN || cluster.semantic == SemanticClass.HUMAN
                val broad = maxOf(trk.size.x, cluster.size.x) >= 1.20f ||
                    maxOf(trk.size.z, cluster.size.z) >= 1.25f
                if (person && broad) continue
                val dtSec = ((nowNs - trk.lastSeenNs) / 1_000_000_000f).coerceIn(0.05f, 1.35f)
                val predX = trk.center.x + (trk.velocity.x * dtSec).coerceIn(-0.45f, 0.45f)
                val predZ = trk.center.z + (trk.velocity.z * dtSec).coerceIn(-0.45f, 0.45f)
                val gateM = (0.62f + 1.95f * dtSec).coerceAtMost(1.18f)
                val dist = minOf(
                    hypot(cluster.center.x - predX, cluster.center.z - predZ),
                    hypot(cluster.center.x - trk.center.x, cluster.center.z - trk.center.z),
                )
                if (dist <= gateM && dist < bestDist) {
                    bestDist = dist
                    bestIdx = i
                }
            }

            if (bestIdx >= 0) {
                val prev = depthTracks[bestIdx]
                val dtSec = ((nowNs - prev.lastSeenNs) / 1_000_000_000f).coerceIn(0.04f, 1.35f)
                // Stronger spatial damping (0.45 prev + 0.55 new) prevents bounding-box edge shimmer
                val smoothedCenter = Vec3(
                    x = prev.center.x * 0.45f + cluster.center.x * 0.55f,
                    y = prev.center.y * 0.48f + cluster.center.y * 0.52f,
                    z = prev.center.z * 0.45f + cluster.center.z * 0.55f,
                )
                val smoothedSize = Vec3(
                    x = prev.size.x * 0.58f + cluster.size.x * 0.42f,
                    y = prev.size.y * 0.58f + cluster.size.y * 0.42f,
                    z = prev.size.z * 0.58f + cluster.size.z * 0.42f,
                )
                val instVel = Vec3(
                    x = ((smoothedCenter.x - prev.center.x) / dtSec).coerceIn(-3.5f, 3.5f),
                    y = 0f,
                    z = ((smoothedCenter.z - prev.center.z) / dtSec).coerceIn(-3.5f, 3.5f),
                )
                val trkVel = if (prev.hits <= 1) {
                    instVel
                } else {
                    Vec3(
                        x = prev.velocity.x * 0.55f + instVel.x * 0.45f,
                        y = 0f,
                        z = prev.velocity.z * 0.55f + instVel.z * 0.45f,
                    )
                }
                val stableSemantic = if (prev.semantic == SemanticClass.HUMAN && cluster.size.y >= 0.78f) {
                    SemanticClass.HUMAN
                } else {
                    cluster.semantic
                }
                val stableLabel = if (stableSemantic == SemanticClass.HUMAN) "行人" else cluster.label ?: prev.label
                val smoothedRoi = smoothBoundingRoi(prev.imageRoi, cluster.imageRoi)
                val smoothedContour = smoothContourVertices(prev.contourPolygon, cluster.contourPolygon)
                val updated = PersistentDepthTrack(
                    id = prev.id,
                    center = smoothedCenter,
                    size = smoothedSize,
                    velocity = trkVel,
                    semantic = stableSemantic,
                    label = stableLabel,
                    imageRoi = smoothedRoi,
                    contourPolygon = smoothedContour,
                    lastSeenNs = nowNs,
                    hits = (prev.hits + 1).coerceAtMost(64),
                )
                depthTracks[bestIdx] = updated
                directlyMatchedIds += updated.id
                result += cluster.copy(
                    id = updated.id,
                    center = smoothedCenter,
                    size = smoothedSize,
                    semantic = stableSemantic,
                    label = stableLabel,
                    isDynamic = cluster.isDynamic || stableSemantic == SemanticClass.HUMAN,
                    imageRoi = smoothedRoi,
                    contourPolygon = smoothedContour,
                )
            } else {
                val newId = "depth_trk_${nextDepthTrackSeq++}"
                if (depthTracks.size >= 56) {
                    depthTracks.removeAt(0)
                }
                depthTracks += PersistentDepthTrack(
                    id = newId,
                    center = cluster.center,
                    size = cluster.size,
                    velocity = Vec3.ZERO,
                    semantic = cluster.semantic,
                    label = cluster.label,
                    imageRoi = cluster.imageRoi,
                    contourPolygon = cluster.contourPolygon,
                    lastSeenNs = nowNs,
                    hits = 1,
                )
                directlyMatchedIds += newId
                result += cluster.copy(id = newId)
            }
        }

        // Coast unmatched existing physical obstacles across up to 1.35 s of sensor dropouts
        for (i in depthTracks.indices) {
            val trk = depthTracks[i]
            if (trk.id in directlyMatchedIds) continue
            val missedNs = nowNs - trk.lastSeenNs
            if (missedNs !in 1..DEPTH_COAST_NS) continue
            val dtSec = (missedNs / 1_000_000_000f).coerceIn(0f, 1.35f)
            val shift = clampHorizontalShift(
                Vec3(trk.velocity.x * dtSec, 0f, trk.velocity.z * dtSec),
                MAX_COAST_SHIFT_M,
            )
            val coastedCenter = SpatialMath.add(trk.center, shift)
            result += MeshBoxSummary(
                id = trk.id,
                center = coastedCenter,
                size = trk.size,
                semantic = trk.semantic,
                label = trk.label,
                isDynamic = trk.semantic == SemanticClass.HUMAN,
                imageRoi = trk.imageRoi,
                contourPolygon = trk.contourPolygon,
            )
        }

        return result to directlyMatchedIds
    }

    private fun clampHorizontalShift(offset: Vec3, maxShiftM: Float): Vec3 {
        val len = hypot(offset.x, offset.z)
        if (len <= maxShiftM || len < 1e-5f) return offset
        val scale = maxShiftM / len
        return Vec3(offset.x * scale, 0f, offset.z * scale)
    }

    private fun mergeMeshAndDepthBoxes(
        meshBoxes: List<MeshBoxSummary>,
        depthBoxes: List<MeshBoxSummary>,
    ): List<MeshBoxSummary> {
        if (meshBoxes.isEmpty()) return depthBoxes
        if (depthBoxes.isEmpty()) return meshBoxes
        val nonPlanarMesh = meshBoxes.filter {
            !it.isPlanarSurfaceTarget && it.semantic != SemanticClass.FLOOR && it.semantic != SemanticClass.CEILING
        }
        val uniqueDepth = depthBoxes.filter { dBox ->
            nonPlanarMesh.none { mBox ->
                hypot(dBox.center.x - mBox.center.x, mBox.center.z - mBox.center.z) < 0.48f
            }
        }
        return meshBoxes + uniqueDepth
    }

    private fun classifyPedestrianMotionLabel(
        travelDir: Vec3,
        obsVel: Vec3,
        safePassing: Boolean,
    ): String {
        if (safePassing) return "同向或侧方行人"
        val obsDir = SpatialMath.normalize(Vec3(obsVel.x, 0f, obsVel.z))
        val align = SpatialMath.dot(travelDir, obsDir)
        return when {
            align < -0.55f -> "迎面行人"
            abs(align) <= 0.55f -> "横向穿行行人"
            else -> "前方行人"
        }
    }

    private fun smoothBoundingRoi(
        prev: Roi?,
        curr: Roi?,
    ): Roi? {
        if (curr == null) return prev
        if (prev == null) return curr
        val left = (prev.left * 0.46f + curr.left * 0.54f).coerceIn(0f, 1f)
        val top = (prev.top * 0.46f + curr.top * 0.54f).coerceIn(0f, 1f)
        val right = (prev.right * 0.46f + curr.right * 0.54f).coerceIn(left, 1f)
        val bottom = (prev.bottom * 0.46f + curr.bottom * 0.54f).coerceIn(top, 1f)
        return Roi(left, top, right, bottom)
    }

    private fun smoothContourVertices(
        prev: List<NormalizedPoint>,
        curr: List<NormalizedPoint>,
    ): List<NormalizedPoint> {
        if (curr.isEmpty()) return prev
        if (prev.size != curr.size) return curr
        return List(curr.size) { idx ->
            NormalizedPoint(
                u = prev[idx].u * 0.46f + curr[idx].u * 0.54f,
                v = prev[idx].v * 0.46f + curr[idx].v * 0.54f,
            )
        }
    }

    private fun resolveTravelDirection(frame: SensorFrame): Vec3 {
        val vel = frame.velocityHint
        if (vel != null) {
            val horiz = Vec3(vel.x, 0f, vel.z)
            if (SpatialMath.length(horiz) > 0.25f) {
                return SpatialMath.normalize(horiz)
            }
        }
        return SpatialMath.forwardHorizontal(frame.headPose.rotation)
    }
}
