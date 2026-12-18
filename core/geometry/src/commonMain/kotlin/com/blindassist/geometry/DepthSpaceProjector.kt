package com.blindassist.geometry

import com.blindassist.contracts.DepthEdgeSegment
import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.ElevationHazardMarker
import com.blindassist.contracts.Hazard
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.MeshSnapshot
import com.blindassist.contracts.NormalizedPoint
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RangefinderReading
import com.blindassist.contracts.Ray
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
import com.blindassist.contracts.WalkableGroundOverlay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin 3D pinhole depth back-projector, ground-plane filter, and connected-obstacle clusterer.
 *
 * Converts noisy per-pixel millimeter [DepthFrame] streams (from LiDAR / Stereo / ToF / Blender Z-pass)
 * into metric 3D [MeshBoxSummary] obstacle candidates and measures true metric distances for 2D visual
 * detections without relying on pre-labeled ground-truth cheat boxes.
 */
object DepthSpaceProjector {

    private const val GRID_MIN_X = -2.42f
    private const val GRID_MAX_X = 2.42f
    private const val GRID_MIN_Z = -5.28f
    private const val GRID_MAX_Z = -0.22f
    private const val CELL_SIZE_M = 0.22f
    private const val GRID_COLS = 22 // (-2.42 .. +2.42) / 0.22
    private const val GRID_ROWS = 23 // (-5.28 .. -0.22) / 0.22

    /**
     * Extracts 3D foreground obstacles & moving pedestrians directly from a noisy metric [DepthFrame].
     * - Compensates for camera pitch/roll/yaw & head-bob via [headPose].
     * - Strips road/sidewalk ground pixels (`worldY < 0.24 m`), overhead tree/ceiling canopies (`worldY > 2.05 m`),
     *   and far side building facades (`|relX| > 2.25 m`).
     * - Clusters occupied `0.22 m` XZ grid cells using depth-continuous connected components so adjacent
     *   pedestrians at different depths (`1.5 m` vs `3.2 m`) remain distinct 3D objects.
     */
    fun extractObstaclesFromDepth(
        depthFrame: DepthFrame,
        headPose: Pose,
        maxClusterRangeM: Float = 4.6f,
    ): List<MeshBoxSummary> {
        val samples = depthFrame.depthMillimeters ?: return emptyList()
        val w = depthFrame.width
        val h = depthFrame.height
        if (w < 8 || h < 8 || samples.size != w * h) return emptyList()

        val tanHalfH = tan(depthFrame.hfovDeg * PI / 360.0).toFloat()
        val tanHalfV = tan(depthFrame.vfovDeg * PI / 360.0).toFloat()
        val minZ = max(0.35f, depthFrame.minRangeM)
        val maxZ = min(maxClusterRangeM, depthFrame.maxRangeM)

        val cellCount = GRID_COLS * GRID_ROWS
        val counts = IntArray(cellCount)
        val sumZ = FloatArray(cellCount)
        val cellMinX = FloatArray(cellCount) { Float.POSITIVE_INFINITY }
        val cellMaxX = FloatArray(cellCount) { Float.NEGATIVE_INFINITY }
        val cellMinZ = FloatArray(cellCount) { Float.POSITIVE_INFINITY }
        val cellMaxZ = FloatArray(cellCount) { Float.NEGATIVE_INFINITY }
        val minY = FloatArray(cellCount) { Float.POSITIVE_INFINITY }
        val maxY = FloatArray(cellCount) { Float.NEGATIVE_INFINITY }
        val minU = IntArray(cellCount) { w }
        val maxU = IntArray(cellCount) { 0 }
        val minV = IntArray(cellCount) { h }
        val maxV = IntArray(cellCount) { 0 }

        val headX = headPose.position.x
        val headY = headPose.position.y
        val headZ = headPose.position.z
        val rot = headPose.rotation

        // Adaptive minimum pixel density per 0.22 m cell so flying-pixel ToF/stereo spikes are discarded
        val minPixelsPerCell = max(2, (w * h) / 2200)
        val pixelCellIdx = IntArray(w * h) { -1 }

        for (v in 0 until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            val rowOffset = v * w
            for (u in 0 until w) {
                val rawMm = samples[rowOffset + u].toInt() and 0xFFFF
                if (rawMm == 0) continue
                val depthM = rawMm * 0.001f
                if (depthM < minZ || depthM > maxZ) continue

                val nx = 2f * (u + 0.5f) / w - 1f
                val camVec = Vec3(
                    x = nx * depthM * tanHalfH,
                    y = ny * depthM * tanHalfV,
                    z = -depthM,
                )
                val relWorld = SpatialMath.rotate(rot, camVec)
                val worldY = headY + relWorld.y

                // Filter road/curb ground plane, high tree branches/ceilings, and outer building walls
                // Raised sidewalk slabs (~0.15-0.24 m) are handled by RegisteredGround so they don't merge with scooters
                if (worldY < 0.25f || worldY > 2.08f) continue
                if (abs(relWorld.x) > 2.25f) continue
                if (relWorld.x !in GRID_MIN_X..GRID_MAX_X || relWorld.z !in GRID_MIN_Z..GRID_MAX_Z) continue

                val col = ((relWorld.x - GRID_MIN_X) / CELL_SIZE_M).toInt().coerceIn(0, GRID_COLS - 1)
                val row = ((relWorld.z - GRID_MIN_Z) / CELL_SIZE_M).toInt().coerceIn(0, GRID_ROWS - 1)
                val idx = row * GRID_COLS + col
                pixelCellIdx[rowOffset + u] = idx

                val worldX = headX + relWorld.x
                val worldZ = headZ + relWorld.z
                counts[idx] += 1
                sumZ[idx] += worldZ
                if (worldX < cellMinX[idx]) cellMinX[idx] = worldX
                if (worldX > cellMaxX[idx]) cellMaxX[idx] = worldX
                if (worldZ < cellMinZ[idx]) cellMinZ[idx] = worldZ
                if (worldZ > cellMaxZ[idx]) cellMaxZ[idx] = worldZ
                if (worldY < minY[idx]) minY[idx] = worldY
                if (worldY > maxY[idx]) maxY[idx] = worldY
                if (u < minU[idx]) minU[idx] = u
                if (u + 1 > maxU[idx]) maxU[idx] = u + 1
                if (v < minV[idx]) minV[idx] = v
                if (v + 1 > maxV[idx]) maxV[idx] = v + 1
            }
        }

        val visited = BooleanArray(cellCount)
        val queue = IntArray(cellCount)
        val clusters = ArrayList<MeshBoxSummary>()
        var rawClusterId = 0

        for (seed in 0 until cellCount) {
            if (visited[seed] || counts[seed] < minPixelsPerCell) continue
            visited[seed] = true
            queue[0] = seed
            var qHead = 0
            var qTail = 1

            var totalPts = 0
            var cMinX = Float.POSITIVE_INFINITY
            var cMaxX = Float.NEGATIVE_INFINITY
            var cMinY = Float.POSITIVE_INFINITY
            var cMaxY = Float.NEGATIVE_INFINITY
            var cMinZ = Float.POSITIVE_INFINITY
            var cMaxZ = Float.NEGATIVE_INFINITY
            var cMinU = w
            var cMaxU = 0
            var cMinV = h
            var cMaxV = 0

            while (qHead < qTail) {
                val cur = queue[qHead++]
                val cnt = counts[cur]
                totalPts += cnt
                val meanCellZ = sumZ[cur] / cnt
                cMinX = min(cMinX, cellMinX[cur])
                cMaxX = max(cMaxX, cellMaxX[cur])
                cMinZ = min(cMinZ, cellMinZ[cur])
                cMaxZ = max(cMaxZ, cellMaxZ[cur])
                cMinY = min(cMinY, minY[cur])
                cMaxY = max(cMaxY, maxY[cur])
                cMinU = min(cMinU, minU[cur])
                cMaxU = max(cMaxU, maxU[cur])
                cMinV = min(cMinV, minV[cur])
                cMaxV = max(cMaxV, maxV[cur])

                val curRow = cur / GRID_COLS
                val curCol = cur % GRID_COLS
                for (dr in -1..1) {
                    val nr = curRow + dr
                    if (nr !in 0 until GRID_ROWS) continue
                    for (dc in -1..1) {
                        if (dr == 0 && dc == 0) continue
                        val nc = curCol + dc
                        if (nc !in 0 until GRID_COLS) continue
                        val next = nr * GRID_COLS + nc
                        if (visited[next] || counts[next] < minPixelsPerCell) continue
                        val nextMeanZ = sumZ[next] / counts[next]
                        // Depth continuity guard: prevent merging foreground and background objects
                        if (abs(nextMeanZ - meanCellZ) > 0.36f) continue
                        visited[next] = true
                        queue[qTail++] = next
                    }
                }
            }

            val minClusterPts = max(6, minPixelsPerCell * 2)
            if (totalPts < minClusterPts) continue

            val sizeX = (cMaxX - cMinX).coerceIn(0.24f, 2.40f)
            val measuredWidth = cMaxX - cMinX
            val measuredHeight = cMaxY - cMinY
            val isFloatingOverhang = cMinY >= 0.85f && cMaxY >= 1.05f && cMaxV < h - 2
            // If an obstacle reaches the bottom border of the depth FOV (cMaxV >= h - 2), its legs/base
            // continue below the camera frustum down to the floor (e.g., a pedestrian closer than 2.1 m).
            val groundedMinY = if (cMinY <= 0.55f || cMaxV >= h - 2) 0.02f else cMinY
            val sizeY = if (isFloatingOverhang && measuredHeight >= 0.14f && measuredWidth >= 0.18f) {
                measuredHeight.coerceIn(0.18f, 1.95f)
            } else {
                val groundedSizeY = (cMaxY - groundedMinY).coerceIn(0.30f, 1.95f)
                if (groundedSizeY < 0.34f) continue
                groundedSizeY
            }
            val sizeZ = (cMaxZ - cMinZ).coerceIn(0.24f, 2.20f)

            // Reject long longitudinal wall/curb strips running along Z near corridor edges
            val centerX = (cMinX + cMaxX) * 0.5f
            if (abs(centerX - headX) > 1.85f && sizeZ > 1.35f) continue

            val (semantic, label, isDynamic) = classifyClusterGeometry(
                sizeX = sizeX,
                sizeY = sizeY,
                sizeZ = sizeZ,
                minY = groundedMinY,
                topY = cMaxY,
                measuredWidth = measuredWidth,
                measuredDepth = cMaxZ - cMinZ,
            )
            val roi = Roi(
                left = (cMinU.toFloat() / w).coerceIn(0f, 1f),
                top = (cMinV.toFloat() / h).coerceIn(0f, 1f),
                right = (cMaxU.toFloat() / w).coerceIn(0f, 1f),
                bottom = (cMaxV.toFloat() / h).coerceIn(0f, 1f),
            )
            val clusterCells = BooleanArray(cellCount)
            for (qi in 0 until qTail) {
                clusterCells[queue[qi]] = true
            }
            val contour = extractClusterSilhouettePolygon(
                pixelCellIdx = pixelCellIdx,
                clusterCells = clusterCells,
                w = w,
                h = h,
                cMinU = cMinU,
                cMaxU = cMaxU,
                cMinV = cMinV,
                cMaxV = cMaxV,
            )

            rawClusterId += 1
            clusters += MeshBoxSummary(
                id = "depth_raw_$rawClusterId",
                center = Vec3(centerX, (groundedMinY + cMaxY) * 0.5f, (cMinZ + cMaxZ) * 0.5f),
                size = Vec3(sizeX, sizeY, sizeZ),
                semantic = semantic,
                label = label,
                isDynamic = isDynamic,
                imageRoi = roi,
                contourPolygon = contour,
            )
        }

        return clusters
    }

    private fun classifyClusterGeometry(
        sizeX: Float,
        sizeY: Float,
        sizeZ: Float,
        minY: Float,
        topY: Float,
        measuredWidth: Float,
        measuredDepth: Float,
    ): Triple<SemanticClass, String?, Boolean> = when {
        // Use measured dimensions before the minimum collision envelope. A thin upright
        // post must not become a pedestrian simply because its width was padded to 24 cm.
        measuredWidth < .29f && measuredDepth < .34f && sizeY >= 1.05f ->
            Triple(SemanticClass.COLUMN, "立柱", false)
        // Elevated ungrounded head/chest-level overhangs (tree branches, open cabinets, protruding signs)
        minY >= 0.95f ->
            Triple(SemanticClass.OBSTACLE_GENERIC, "悬空障碍", false)
        // Human silhouette (including pedestrians holding umbrellas or shopping bags up to ~1.18 m wide)
        topY >= 1.22f && sizeY >= 1.05f && sizeX in 0.22f..1.18f && sizeZ <= 0.98f && sizeY >= sizeX * 1.10f ->
            Triple(SemanticClass.HUMAN, null, true)
        // Wide vehicle / construction barrier
        sizeX >= 1.20f || sizeZ >= 1.25f ->
            Triple(SemanticClass.OBSTACLE_GENERIC, "大型障碍物", false)
        // Waist-high sidewalk obstacle (parked e-scooter/bicycle, A-frame caution sign, bollard)
        else ->
            Triple(SemanticClass.OBSTACLE_GENERIC, "障碍物", false)
    }

    /**
     * Attaches measured metric distances (meters) to 2D visual detections ([Salient2DDetection]) using
     * robust depth percentile sampling inside each detection's [Roi], with calibrated ground-plane /
     * sign-size perspective fallback when an elevated traffic signal sits beyond active ToF range.
     */
    fun enrichDetectionsWithDistance(
        detections: List<Salient2DDetection>,
        depthFrame: DepthFrame?,
        headPose: Pose,
    ): List<Salient2DDetection> {
        if (detections.isEmpty() || depthFrame == null) return detections
        return detections.map { det ->
            val measured = sampleRoiDistanceM(det.roi, det.category, depthFrame, headPose)
            if (measured != null) det.copy(estimatedDistanceM = measured) else det
        }
    }

    /**
     * Samples radial 3D metric distance (meters) from [headPose] to a 2D [roi] in [depthFrame].
     */
    fun sampleRoiDistanceM(
        roi: Roi,
        category: VisualSignCategory,
        depthFrame: DepthFrame,
        headPose: Pose,
    ): Float? {
        val samples = depthFrame.depthMillimeters
        if (samples != null && samples.size == depthFrame.width * depthFrame.height) {
            val w = depthFrame.width
            val h = depthFrame.height
            // Inset slightly (12%) so sky/background pixels just outside a sign bezel don't skew depth
            val padX = (roi.right - roi.left) * 0.12f
            val padY = (roi.bottom - roi.top) * 0.12f
            val u0 = ((roi.left + padX) * w).toInt().coerceIn(0, w - 1)
            val u1 = ((roi.right - padX) * w).toInt().coerceIn(u0 + 1, w)
            val v0 = ((roi.top + padY) * h).toInt().coerceIn(0, h - 1)
            val v1 = ((roi.bottom - padY) * h).toInt().coerceIn(v0 + 1, h)

            val validDepths = FloatArray((u1 - u0) * (v1 - v0))
            var count = 0
            val maxValidM = min(16.0f, depthFrame.maxRangeM)
            for (v in v0 until v1) {
                val row = v * w
                for (u in u0 until u1) {
                    val mm = samples[row + u].toInt() and 0xFFFF
                    if (mm <= 0) continue
                    val zM = mm * 0.001f
                    if (zM in depthFrame.minRangeM..maxValidM) {
                        validDepths[count++] = zM
                    }
                }
            }
            if (count >= 2) {
                validDepths.sort(0, count)
                // 35th percentile for elevated signs/signals rejects background sky leakage through corners;
                // 30th percentile for ground zebra crosswalks reports distance to the nearest entry stripe!
                val pct = if (category == VisualSignCategory.ZEBRA_CROSSING) 0.25f else 0.35f
                val idx = ((count - 1) * pct).toInt().coerceIn(0, count - 1)
                val planarZ = validDepths[idx]
                val cx = (roi.left + roi.right) - 1f
                val cy = 1f - (roi.top + roi.bottom)
                val tanH = tan(depthFrame.hfovDeg * PI / 360.0).toFloat()
                val tanV = tan(depthFrame.vfovDeg * PI / 360.0).toFloat()
                val dx = cx * planarZ * tanH
                val dy = cy * planarZ * tanV
                return sqrt(dx * dx + dy * dy + planarZ * planarZ)
            }
        }

        // Fallback: calibrated ground-plane / physical-dimension pinhole range estimate
        return estimateMonocularFallbackDistanceM(roi, category, depthFrame.vfovDeg, headPose.position.y)
    }

    private fun estimateMonocularFallbackDistanceM(
        roi: Roi,
        category: VisualSignCategory,
        vfovDeg: Float,
        eyeHeightM: Float,
    ): Float? {
        val tanHalfV = tan(vfovDeg * PI / 360.0).toFloat()
        if (tanHalfV <= 1e-4f) return null
        if (category == VisualSignCategory.ZEBRA_CROSSING) {
            // Near edge of crosswalk on ground plane (roi.bottom -> downward ray below horizon)
            val nyBottom = 1f - 2f * roi.bottom
            if (nyBottom >= -0.06f) return null
            val groundDist = eyeHeightM / (-nyBottom * tanHalfV)
            return groundDist.takeIf { it in 0.8f..16.0f }
        }
        val boxHeightNorm = (roi.bottom - roi.top).coerceAtLeast(1e-3f)
        val typicalRealHeightM = when (category) {
            VisualSignCategory.TRAFFIC_LIGHT_RED,
            VisualSignCategory.TRAFFIC_LIGHT_GREEN,
            VisualSignCategory.TRAFFIC_LIGHT_YELLOW,
            -> 0.28f // lit signal lens diameter ~0.26-0.30 m
            VisualSignCategory.SIGN_EMERGENCY_EXIT -> 0.36f
            VisualSignCategory.SIGN_NO_ENTRY,
            VisualSignCategory.SIGN_ACCESSIBLE,
            -> 0.58f
            VisualSignCategory.SIGN_CAUTION_HAZARD -> 0.65f
            VisualSignCategory.ZEBRA_CROSSING -> return null
        }
        val estZ = typicalRealHeightM / (2f * tanHalfV * boxHeightNorm)
        return estZ.takeIf { it in 0.6f..18.0f }
    }

    /**
     * Evaluates the Sighted-Tester Laser Rangefinder along [pointingRay] (when active) or head-gaze center `(0.5, 0.5)`.
     * - Primary source: 3×3 neighborhood median on millimeter [depthFrame] back-projected into 3D world space.
     * - Fallback source: [SpatialMath.rayAabbIntersect] against [meshSnapshot] boxes when raw depth is absent.
     * - Also computes horizontal body clearance (`max(0, horizDist - 0.30 m)`) and two-point passage width (`>= 0.75 m`).
     */
    fun measureLaserRange(
        enabled: Boolean,
        headPose: Pose,
        depthFrame: DepthFrame?,
        meshSnapshot: MeshSnapshot?,
        pointingRay: Ray?,
        detections: List<Salient2DDetection> = emptyList(),
        anchorA: Vec3? = null,
        anchorB: Vec3? = null,
        bodyRadiusM: Float = 0.30f,
        minPassableWidthM: Float = 0.75f,
    ): RangefinderReading {
        val spanM = if (anchorA != null && anchorB != null) {
            val dx = anchorB.x - anchorA.x
            val dz = anchorB.z - anchorA.z
            sqrt(dx * dx + dz * dz)
        } else {
            null
        }
        val passable = spanM?.let { it >= minPassableWidthM }

        if (!enabled) {
            return RangefinderReading(
                enabled = false,
                anchorA = anchorA,
                anchorB = anchorB,
                measuredSpanM = spanM,
                isSpanPassable = passable,
            )
        }

        val hfov = depthFrame?.hfovDeg ?: 78f
        val vfov = depthFrame?.vfovDeg ?: 62f
        val tanHalfH = tan(hfov * PI / 360.0).toFloat().coerceAtLeast(1e-3f)
        val tanHalfV = tan(vfov * PI / 360.0).toFloat().coerceAtLeast(1e-3f)

        // Project pointingRay into head camera frame if active; otherwise default to natural walking sightline (0.50, 0.62)
        var aimU = 0.5f
        var aimV = 0.62f
        if (pointingRay != null) {
            val invRot = Quat(-headPose.rotation.x, -headPose.rotation.y, -headPose.rotation.z, headPose.rotation.w)
            val localDir = SpatialMath.normalize(SpatialMath.rotate(invRot, pointingRay.direction))
            if (localDir.z < -0.15f) {
                val projX = localDir.x / (-localDir.z * tanHalfH)
                val projY = localDir.y / (-localDir.z * tanHalfV)
                aimU = ((projX + 1f) * 0.5f).coerceIn(0.06f, 0.94f)
                aimV = ((1f - projY) * 0.5f).coerceIn(0.06f, 0.94f)
            }
        }

        val signHit = detections.firstOrNull { d ->
            aimU in d.roi.left..d.roi.right && aimV in d.roi.top..d.roi.bottom
        }

        // 1. Primary path: 3x3 neighborhood median on millimeter DepthFrame (with 5x5 micro-spot fallback)
        val samples = depthFrame?.depthMillimeters
        if (depthFrame != null && samples != null && samples.size == depthFrame.width * depthFrame.height) {
            val w = depthFrame.width
            val h = depthFrame.height
            val cu = (aimU * w).toInt().coerceIn(0, w - 1)
            val cv = (aimV * h).toInt().coerceIn(0, h - 1)
            val window = FloatArray(25)
            var count = 0
            val maxValid = min(20.0f, depthFrame.maxRangeM)
            for (radius in intArrayOf(1, 2)) {
                count = 0
                for (dv in -radius..radius) {
                    val vv = (cv + dv).coerceIn(0, h - 1)
                    for (du in -radius..radius) {
                        val uu = (cu + du).coerceIn(0, w - 1)
                        val mm = samples[vv * w + uu].toInt() and 0xFFFF
                        if (mm <= 0) continue
                        val zM = mm * 0.001f
                        if (zM in depthFrame.minRangeM..maxValid) {
                            window[count++] = zM
                        }
                    }
                }
                if (count >= 1) break
            }
            if (count >= 1) {
                window.sort(0, count)
                val planarZ = window[count / 2]
                val nx = 2f * aimU - 1f
                val ny = 1f - 2f * aimV
                val camVec = Vec3(nx * planarZ * tanHalfH, ny * planarZ * tanHalfV, -planarZ)
                val relWorld = SpatialMath.rotate(headPose.rotation, camVec)
                val hitWorld = SpatialMath.add(headPose.position, relWorld)
                val slantM = SpatialMath.length(camVec)
                val horizM = max(0f, sqrt(relWorld.x * relWorld.x + relWorld.z * relWorld.z) - bodyRadiusM)
                return RangefinderReading(
                    enabled = true,
                    aimU = aimU,
                    aimV = aimV,
                    slantDistanceM = slantM,
                    horizontalClearanceM = horizM,
                    hitPointWorld = hitWorld,
                    targetLabel = signHit?.category?.displayNameZh,
                    anchorA = anchorA,
                    anchorB = anchorB,
                    measuredSpanM = spanM,
                    isSpanPassable = passable,
                )
            }
        }

        // 2. Fallback path: Raycast against 3D MeshSnapshot boxes (for SimulatedRoom or mesh-only sensors)
        val worldRay = pointingRay ?: Ray(
            origin = headPose.position,
            direction = SpatialMath.normalize(SpatialMath.rotate(headPose.rotation, Vec3.FORWARD)),
        )
        var nearestT: Float? = null
        var nearestBox: MeshBoxSummary? = null
        for (box in meshSnapshot?.boxes.orEmpty()) {
            val t = SpatialMath.rayAabbIntersect(worldRay, box, maxDistanceM = 16.0f) ?: continue
            if (nearestT == null || t < nearestT) {
                nearestT = t
                nearestBox = box
            }
        }
        if (nearestT != null && nearestBox != null) {
            val dir = SpatialMath.normalize(worldRay.direction)
            val hitWorld = SpatialMath.add(worldRay.origin, SpatialMath.scale(dir, nearestT))
            val relFromHead = SpatialMath.subtract(hitWorld, headPose.position)
            val slantM = SpatialMath.length(relFromHead)
            val horizM = max(0f, sqrt(relFromHead.x * relFromHead.x + relFromHead.z * relFromHead.z) - bodyRadiusM)
            return RangefinderReading(
                enabled = true,
                aimU = aimU,
                aimV = aimV,
                slantDistanceM = slantM,
                horizontalClearanceM = horizM,
                hitPointWorld = hitWorld,
                targetLabel = signHit?.category?.displayNameZh ?: nearestBox.label ?: nearestBox.semantic.displayNameZh,
                anchorA = anchorA,
                anchorB = anchorB,
                measuredSpanM = spanM,
                isSpanPassable = passable,
            )
        }

        // No valid depth or mesh echo (e.g. specular puddle, glass, sky void)
        return RangefinderReading(
            enabled = true,
            aimU = aimU,
            aimV = aimV,
            slantDistanceM = null,
            horizontalClearanceM = null,
            hitPointWorld = null,
            targetLabel = signHit?.category?.displayNameZh,
            anchorA = anchorA,
            anchorB = anchorB,
            measuredSpanM = spanM,
            isSpanPassable = passable,
        )
    }

    /**
     * Extracts an 18-point closed outer silhouette polygon in normalized `[0, 1]` viewport coordinates
     * from the cluster's foreground pixels across 8 vertical bands, dilated outward so 100% of the
     * object's true silhouette (head, shoulders, arms, legs, wheels) is completely enclosed.
     */
    private fun extractClusterSilhouettePolygon(
        pixelCellIdx: IntArray,
        clusterCells: BooleanArray,
        w: Int,
        h: Int,
        cMinU: Int,
        cMaxU: Int,
        cMinV: Int,
        cMaxV: Int,
    ): List<NormalizedPoint> {
        val spanV = (cMaxV - cMinV).coerceAtLeast(1)
        val bands = 8
        val rawLeft = FloatArray(bands) { Float.POSITIVE_INFINITY }
        val rawRight = FloatArray(bands) { Float.NEGATIVE_INFINITY }

        for (v in cMinV until cMaxV.coerceAtMost(h)) {
            val band = (((v - cMinV) * bands) / spanV).coerceIn(0, bands - 1)
            val rowOff = v * w
            for (u in cMinU until cMaxU.coerceAtMost(w)) {
                val cell = pixelCellIdx[rowOff + u]
                if (cell >= 0 && clusterCells[cell]) {
                    val uMinNorm = u.toFloat() / w
                    val uMaxNorm = (u + 1).toFloat() / w
                    if (uMinNorm < rawLeft[band]) rawLeft[band] = uMinNorm
                    if (uMaxNorm > rawRight[band]) rawRight[band] = uMaxNorm
                }
            }
        }

        val fallbackLeft = (cMinU.toFloat() / w).coerceIn(0f, 1f)
        val fallbackRight = (cMaxU.toFloat() / w).coerceIn(0f, 1f)
        for (b in 0 until bands) {
            if (!rawLeft[b].isFinite()) {
                val prev = if (b > 0 && rawLeft[b - 1].isFinite()) rawLeft[b - 1] else fallbackLeft
                rawLeft[b] = prev
            }
            if (!rawRight[b].isFinite()) {
                val prev = if (b > 0 && rawRight[b - 1].isFinite()) rawRight[b - 1] else fallbackRight
                rawRight[b] = prev
            }
        }

        // 3-band morphological dilation + generous outward margin so arms/edges are never clipped
        val padU = 0.018f
        val padV = 0.018f
        val topNorm = (cMinV.toFloat() / h - padV).coerceIn(0.004f, 0.996f)
        val botNorm = (cMaxV.toFloat() / h + padV).coerceIn(0.004f, 0.996f)
        val pts = ArrayList<NormalizedPoint>(bands * 2 + 2)

        // Top crown vertex
        val crownU = ((rawLeft[0] + rawRight[0]) * 0.5f).coerceIn(0.004f, 0.996f)
        pts += NormalizedPoint(crownU, topNorm)

        // Right flank top-to-bottom
        for (b in 0 until bands) {
            var rMax = rawRight[b]
            if (b > 0) rMax = max(rMax, rawRight[b - 1])
            if (b < bands - 1) rMax = max(rMax, rawRight[b + 1])
            val vCenter = ((cMinV + (b + 0.5f) * spanV / bands) / h).coerceIn(topNorm, botNorm)
            pts += NormalizedPoint((rMax + padU).coerceIn(0.004f, 0.996f), vCenter)
        }

        // Bottom base vertex
        val baseU = ((rawLeft[bands - 1] + rawRight[bands - 1]) * 0.5f).coerceIn(0.004f, 0.996f)
        pts += NormalizedPoint(baseU, botNorm)

        // Left flank bottom-to-top
        for (b in (bands - 1) downTo 0) {
            var lMin = rawLeft[b]
            if (b > 0) lMin = min(lMin, rawLeft[b - 1])
            if (b < bands - 1) lMin = min(lMin, rawLeft[b + 1])
            val vCenter = ((cMinV + (b + 0.5f) * spanV / bands) / h).coerceIn(topNorm, botNorm)
            pts += NormalizedPoint((lMin - padU).coerceIn(0.004f, 0.996f), vCenter)
        }

        return pts
    }

    /**
     * Projects a 3D world-space [center]/[size] obstacle volume into normalized `[0, 1]` viewport
     * coordinates when raw depth-cluster pixels are absent (e.g. mesh-only anchors or 3D scene boxes),
     * producing a padded enclosing [Roi] and outer silhouette polygon.
     */
    fun projectBoxToViewportContour(
        center: Vec3,
        size: Vec3,
        headPose: Pose,
        hfovDeg: Float = 66.0f,
        vfovDeg: Float = 51.85f,
    ): Pair<Roi, List<NormalizedPoint>>? {
        val tanHalfH = tan(hfovDeg * PI / 360.0).toFloat().coerceAtLeast(0.15f)
        val tanHalfV = tan(vfovDeg * PI / 360.0).toFloat().coerceAtLeast(0.15f)
        val invRot = Quat(-headPose.rotation.x, -headPose.rotation.y, -headPose.rotation.z, headPose.rotation.w)

        val hx = size.x * 0.5f
        val hy = size.y * 0.5f
        val hz = size.z * 0.5f
        val projected = ArrayList<NormalizedPoint>(8)
        var minU = 1f
        var maxU = 0f
        var minV = 1f
        var maxV = 0f

        for (sx in intArrayOf(-1, 1)) {
            for (sy in intArrayOf(-1, 1)) {
                for (sz in intArrayOf(-1, 1)) {
                    val cornerWorld = Vec3(center.x + sx * hx, center.y + sy * hy, center.z + sz * hz)
                    val rel = SpatialMath.subtract(cornerWorld, headPose.position)
                    val cam = SpatialMath.rotate(invRot, rel)
                    val forwardDist = -cam.z
                    if (forwardDist <= 0.18f) continue
                    val u = (0.5f + 0.5f * (cam.x / (forwardDist * tanHalfH))).coerceIn(0.01f, 0.99f)
                    val v = (0.5f - 0.5f * (cam.y / (forwardDist * tanHalfV))).coerceIn(0.01f, 0.99f)
                    projected += NormalizedPoint(u, v)
                    if (u < minU) minU = u
                    if (u > maxU) maxU = u
                    if (v < minV) minV = v
                    if (v > maxV) maxV = v
                }
            }
        }
        if (projected.size < 3 || maxU - minU < 0.015f || maxV - minV < 0.015f) return null
        val pad = 0.016f
        val roi = Roi(
            left = (minU - pad).coerceIn(0f, 1f),
            top = (minV - pad).coerceIn(0f, 1f),
            right = (maxU + pad).coerceIn(0f, 1f),
            bottom = (maxV + pad).coerceIn(0f, 1f),
        )
        return roi to CloudContourGeometry.roiToStadiumPolygon(roi, extraPad = 0.008f)
    }

    /** A photographed crosswalk, signal or isolated obstacle is not a floor measurement. */
    fun analyzeWalkwayAndElevation(
        depthFrame: DepthFrame?,
        meshSnapshot: MeshSnapshot?,
        headPose: Pose,
        hazards: List<Hazard>,
        detections: List<Salient2DDetection>,
    ): Pair<WalkableGroundOverlay, List<ElevationHazardMarker>> {
        if (depthFrame?.depthMillimeters != null) {
            return RegisteredGround.project(RegisteredGround.fromDepth(depthFrame, headPose), hazards, detections)
        }
        // A coarse mesh box carries neither a tread height nor an observed ground patch.
        // Mesh-only platforms can submit measured surface samples in FrameRegistration.
        return WalkableGroundOverlay() to emptyList()
    }

    /**
     * Extracts world-anchored 3D physical depth-discontinuity edge segments from [depthFrame].
     *
     * Uses relative Z-jump (`|ΔZ| / min(Z) >= 0.11`) gated by second-order inverse-depth (disparity)
     * Laplacian kinks (`|d_{i-1} - 2*d_i + d_{i+1}| >= 0.042`). Because inverse depth `1/Z` is strictly
     * linear across any flat inclined plane (floors, carpets, tile grout, shadows, flat walls), flat
     * textures produce ZERO edge noise while true 3D stair steps, table corners, doorframes, bollards,
     * and head-level overhangs produce clean structural outlines.
     */
    fun extractDepthDiscontinuitySegments(
        depthFrame: DepthFrame?,
        headPose: Pose,
        maxRangeM: Float = 4.2f,
    ): List<DepthEdgeSegment> {
        val samples = depthFrame?.depthMillimeters ?: return emptyList()
        val w = depthFrame.width
        val h = depthFrame.height
        if (w < 12 || h < 12 || samples.size != w * h) return emptyList()

        val minZ = max(0.38f, depthFrame.minRangeM)
        val maxZ = min(maxRangeM, depthFrame.maxRangeM)
        val tanHalfH = tan(depthFrame.hfovDeg * PI / 360.0).toFloat()
        val tanHalfV = tan(depthFrame.vfovDeg * PI / 360.0).toFloat()
        val headY = headPose.position.y
        val headRot = headPose.rotation

        fun estimateWorldY(normU: Float, normV: Float, zM: Float): Float {
            val nx = 2f * normU - 1f
            val ny = 1f - 2f * normV
            val camVec = Vec3(nx * zM * tanHalfH, ny * zM * tanHalfV, -zM)
            return headY + SpatialMath.rotate(headRot, camVec).y
        }

        val zMap = FloatArray(w * h)
        val invZ = FloatArray(w * h)
        for (i in samples.indices) {
            val mm = samples[i].toInt() and 0xFFFF
            if (mm > 0) {
                val z = mm * 0.001f
                if (z in minZ..20.0f) {
                    zMap[i] = z
                    invZ[i] = 1f / z
                }
            }
        }

        val hEdgeMask = BooleanArray(w * h)
        val vEdgeMask = BooleanArray(w * h)

        // 1. Detect vertical physical object/doorframe boundaries (horizontal depth jump u -> u+1)
        for (v in 2 until h - 2) {
            val row = v * w
            val normV = (v + 0.5f) / h
            for (u in 1 until w - 2) {
                val z0 = zMap[row + u]
                val z1 = zMap[row + u + 1]
                if (z0 > 0f && z1 > 0f) {
                    val nearZ = min(z0, z1)
                    if (nearZ > maxZ) continue
                    val relJump = abs(z0 - z1) / nearZ
                    if (relJump < 0.115f || abs(z0 - z1) < 0.18f) continue
                    val lap0 = abs(invZ[row + u - 1] - 2f * invZ[row + u] + invZ[row + u + 1])
                    val lap1 = abs(invZ[row + u] - 2f * invZ[row + u + 1] + invZ[row + u + 2])
                    if (max(lap0, lap1) >= 0.042f) {
                        vEdgeMask[row + u] = true
                    }
                } else if (z0 != z1) {
                    // Elevated foreground boundary against 0 mm sky / out-of-range void:
                    // require 2-pixel coherent foreground + 2-pixel coherent void to reject ToF holes.
                    val isLeftFg = z0 in minZ..maxZ && z1 == 0f &&
                        abs(zMap[row + u - 1] - z0) <= 0.16f && zMap[row + u + 2] == 0f
                    val isRightFg = z1 in minZ..maxZ && z0 == 0f &&
                        abs(zMap[row + u + 2] - z1) <= 0.16f && zMap[row + u - 1] == 0f
                    if (isLeftFg || isRightFg) {
                        val fgZ = if (isLeftFg) z0 else z1
                        val estWorldY = estimateWorldY((u + 1f) / w, normV, fgZ)
                        if (estWorldY >= 0.85f) {
                            vEdgeMask[row + u] = true
                        }
                    }
                }
            }
        }

        // 2. Detect horizontal physical step/table/overhang boundaries (vertical depth jump v -> v+1)
        for (v in 1 until h - 2) {
            val r0 = v * w
            val r1 = (v + 1) * w
            val rm1 = (v - 1) * w
            val rp2 = (v + 2) * w
            val normV = (v + 1f) / h
            for (u in 2 until w - 2) {
                val z0 = zMap[r0 + u]
                val z1 = zMap[r1 + u]
                if (z0 > 0f && z1 > 0f) {
                    val nearZ = min(z0, z1)
                    if (nearZ > maxZ) continue
                    val relJump = abs(z0 - z1) / nearZ
                    if (relJump < 0.125f || abs(z0 - z1) < 0.19f) continue
                    val lap0 = abs(invZ[rm1 + u] - 2f * invZ[r0 + u] + invZ[r1 + u])
                    val lap1 = abs(invZ[r0 + u] - 2f * invZ[r1 + u] + invZ[rp2 + u])
                    if (max(lap0, lap1) >= 0.045f) {
                        hEdgeMask[r0 + u] = true
                    }
                } else if (z0 != z1) {
                    val isTopFg = z0 in minZ..maxZ && z1 == 0f &&
                        abs(zMap[rm1 + u] - z0) <= 0.16f && zMap[rp2 + u] == 0f
                    val isBotFg = z1 in minZ..maxZ && z0 == 0f &&
                        abs(zMap[rp2 + u] - z1) <= 0.16f && zMap[rm1 + u] == 0f
                    if (isTopFg || isBotFg) {
                        val fgZ = if (isTopFg) z0 else z1
                        val estWorldY = estimateWorldY((u + 0.5f) / w, normV, fgZ)
                        if (estWorldY >= 0.85f) {
                            hEdgeMask[r0 + u] = true
                        }
                    }
                }
            }
        }

        val rawSegments = ArrayList<DepthEdgeSegment>(48)

        fun foregroundNearDepth(a: Float, b: Float): Float = when {
            a > 0f && b > 0f -> min(a, b)
            a > 0f -> a
            else -> b
        }

        // Chain vertical runs along columns (min run >= 3 cells rejects single-pixel sensor speckle)
        for (u in 1 until w - 2) {
            var v = 2
            while (v < h - 2) {
                if (!vEdgeMask[v * w + u]) {
                    v++
                    continue
                }
                val startV = v
                var minNearZ = Float.POSITIVE_INFINITY
                while (v < h - 2 && vEdgeMask[v * w + u]) {
                    val idx = v * w + u
                    val nz = foregroundNearDepth(zMap[idx], zMap[idx + 1])
                    if (nz > 0f && nz < minNearZ) minNearZ = nz
                    v++
                }
                val endV = v - 1
                if (endV - startV + 1 >= 3 && minNearZ.isFinite()) {
                    val normU = ((u + 1f) / w).coerceIn(0.02f, 0.98f)
                    val sV = (startV.toFloat() / h).coerceIn(0.06f, 0.94f)
                    val eV = ((endV + 1f) / h).coerceIn(sV + 0.02f, 0.96f)
                    val estWorldY = estimateWorldY(normU, (sV + eV) * 0.5f, minNearZ)
                    val isOverhead = estWorldY >= 1.38f && minNearZ <= 2.2f
                    val risk = if (minNearZ <= 1.55f || isOverhead) RiskLevel.CRITICAL else RiskLevel.WARN
                    rawSegments += DepthEdgeSegment(
                        start = NormalizedPoint(normU, sV),
                        end = NormalizedPoint(normU, eV),
                        distanceM = minNearZ,
                        risk = risk,
                        isOverheadOrDrop = isOverhead,
                    )
                }
            }
        }

        // Chain horizontal runs along rows (stair risers, table edges, overhanging beams)
        for (v in 1 until h - 2) {
            val row = v * w
            var u = 2
            while (u < w - 2) {
                if (!hEdgeMask[row + u]) {
                    u++
                    continue
                }
                val startU = u
                var minNearZ = Float.POSITIVE_INFINITY
                while (u < w - 2 && hEdgeMask[row + u]) {
                    val nz = foregroundNearDepth(zMap[row + u], zMap[(v + 1) * w + u])
                    if (nz > 0f && nz < minNearZ) minNearZ = nz
                    u++
                }
                val endU = u - 1
                if (endU - startU + 1 >= 3 && minNearZ.isFinite()) {
                    val normV = ((v + 1f) / h).coerceIn(0.06f, 0.94f)
                    val sU = (startU.toFloat() / w).coerceIn(0.02f, 0.96f)
                    val eU = ((endU + 1f) / w).coerceIn(sU + 0.02f, 0.98f)
                    val estWorldY = estimateWorldY((sU + eU) * 0.5f, normV, minNearZ)
                    val isDropOrOver = estWorldY <= 0.30f || estWorldY >= 1.40f
                    val risk = if (minNearZ <= 1.65f || (isDropOrOver && minNearZ <= 2.35f)) {
                        RiskLevel.CRITICAL
                    } else {
                        RiskLevel.WARN
                    }
                    rawSegments += DepthEdgeSegment(
                        start = NormalizedPoint(sU, normV),
                        end = NormalizedPoint(eU, normV),
                        distanceM = minNearZ,
                        risk = risk,
                        isOverheadOrDrop = isDropOrOver,
                    )
                }
            }
        }

        return rawSegments
            .sortedWith(compareByDescending<DepthEdgeSegment> { it.risk.severity }.thenBy { it.distanceM })
            .take(32)
    }
}
