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
                // Raised sidewalk slabs (~0.15-0.24 m) are handled by detectDepthElevationStep so they don't merge with scooters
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
            // If an obstacle reaches the bottom border of the depth FOV (cMaxV >= h - 2), its legs/base
            // continue below the camera frustum down to the floor (e.g., a pedestrian closer than 2.1 m).
            val groundedMinY = if (cMinY <= 0.55f || cMaxV >= h - 2) 0.02f else cMinY
            val sizeY = (cMaxY - groundedMinY).coerceIn(0.30f, 1.95f)
            val sizeZ = (cMaxZ - cMinZ).coerceIn(0.24f, 2.20f)
            if (sizeY < 0.34f) continue

            // Reject long longitudinal wall/curb strips running along Z near corridor edges
            val centerX = (cMinX + cMaxX) * 0.5f
            if (abs(centerX - headX) > 1.85f && sizeZ > 1.35f) continue

            val (semantic, label, isDynamic) = classifyClusterGeometry(sizeX, sizeY, sizeZ, cMaxY)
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
        topY: Float,
    ): Triple<SemanticClass, String?, Boolean> = when {
        // Human silhouette (including pedestrians holding umbrellas or shopping bags up to ~1.18 m wide)
        topY >= 1.22f && sizeY >= 1.05f && sizeX in 0.22f..1.18f && sizeZ <= 0.98f && sizeY >= sizeX * 1.10f ->
            Triple(SemanticClass.HUMAN, null, true)
        // Thin tall pole / traffic light post / bollard
        sizeX <= 0.32f && sizeZ <= 0.36f && sizeY >= 1.15f ->
            Triple(SemanticClass.COLUMN, "路侧立柱", false)
        // Wide vehicle / construction barrier
        sizeX >= 1.20f || sizeZ >= 1.25f ->
            Triple(SemanticClass.OBSTACLE_GENERIC, "大型路障或车辆", false)
        // Waist-high sidewalk obstacle (parked e-scooter/bicycle, A-frame caution sign, bollard)
        else ->
            Triple(SemanticClass.OBSTACLE_GENERIC, "人行道障碍物", false)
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

    /**
     * Computes:
     * 1. [WalkableGroundOverlay]: perspective-projected safe walkable corridor carpet on the floor (`y ≈ 0.02 m`),
     *    narrowing smoothly around left/right obstacles and truncating safely before front obstacles, curb drops,
     *    or red traffic signals.
     * 2. [ElevationHazardMarker]s: curb drop-offs (`路沿高差`), steps, or stair transitions detected from vertical
     *    depth height jumps (`|ΔworldY| >= 9 cm`), stairway anchors, or sidewalk-to-crosswalk curb edges.
     */
    fun analyzeWalkwayAndElevation(
        depthFrame: DepthFrame?,
        meshSnapshot: MeshSnapshot?,
        headPose: Pose,
        hazards: List<Hazard>,
        detections: List<Salient2DDetection>,
    ): Pair<WalkableGroundOverlay, List<ElevationHazardMarker>> {
        val hfov = depthFrame?.hfovDeg ?: 66.0f
        val vfov = depthFrame?.vfovDeg ?: 51.85f
        val elevationList = ArrayList<ElevationHazardMarker>(3)

        // 1. Scan raw millimeter DepthFrame ground profile for curb drop-offs or steps (|ΔY| >= 0.09 m)
        if (depthFrame?.depthMillimeters != null) {
            detectDepthElevationStep(depthFrame, headPose)?.let { elevationList += it }
        }

        // 2. Check 3D MeshSnapshot for STAIRWAY or low curb/step anchors
        if (elevationList.isEmpty()) {
            val stairOrStep = meshSnapshot?.boxes.orEmpty()
                .filter {
                    it.semantic == SemanticClass.STAIRWAY ||
                        (!it.isPlanarSurfaceTarget && it.size.y in 0.09f..0.32f && it.center.y <= 0.35f)
                }
                .minByOrNull { SpatialMath.pointToAabbDistance(headPose.position, it) }
            if (stairOrStep != null) {
                val dist = SpatialMath.pointToAabbDistance(headPose.position, stairOrStep)
                if (dist in 0.65f..4.50f) {
                    val cm = (stairOrStep.size.y.coerceIn(0.10f, 0.35f) * 100f).toInt().coerceIn(10, 35)
                    val stepY = (stairOrStep.center.y - stairOrStep.size.y * 0.5f).coerceIn(-0.25f, 0.25f)
                    val zWorld = headPose.position.z - dist
                    val lp = projectWorldPoint(
                        Vec3(stairOrStep.center.x - 0.62f, stepY, zWorld),
                        headPose,
                        hfov,
                        vfov,
                    )
                    val rp = projectWorldPoint(
                        Vec3(stairOrStep.center.x + 0.62f, stepY, zWorld),
                        headPose,
                        hfov,
                        vfov,
                    )
                    if (lp != null && rp != null) {
                        val isStair = stairOrStep.semantic == SemanticClass.STAIRWAY
                        elevationList += ElevationHazardMarker(
                            id = "elev_${stairOrStep.id}",
                            leftPoint = lp,
                            rightPoint = rp,
                            distanceM = dist,
                            heightDeltaCm = cm,
                            isDropOff = !isStair,
                            labelZh = if (isStair) "台阶高差 ${cm}cm" else "路沿高差 ${cm}cm",
                        )
                    }
                }
            }
        }

        // 3. Crosswalk / Traffic-Light intersection curb transition when approaching street edge
        val zebra = detections.firstOrNull { it.category == VisualSignCategory.ZEBRA_CROSSING }
        val redSignal = detections.firstOrNull { it.category == VisualSignCategory.TRAFFIC_LIGHT_RED }
        if (elevationList.isEmpty() && (zebra != null || redSignal != null)) {
            val curbDist = (zebra?.estimatedDistanceM?.minus(0.35f) ?: redSignal?.estimatedDistanceM?.times(0.56f) ?: 2.85f)
                .coerceIn(1.55f, 3.65f)
            val elevV = (0.715f - (curbDist / 4.5f) * 0.115f).coerceIn(0.585f, 0.685f)
            elevationList += ElevationHazardMarker(
                id = "elev_curb_crosswalk",
                leftPoint = NormalizedPoint(0.28f, elevV),
                rightPoint = NormalizedPoint(0.72f, elevV),
                distanceM = curbDist,
                heightDeltaCm = 15,
                isDropOff = true,
                labelZh = "路沿高差 15cm",
            )
        }

        // Normalize any 3D-projected elevation marker onto the visible crosswalk/curb floor horizon
        val normalizedElevations = elevationList.map { em ->
            val targetV = (0.715f - (em.distanceM.coerceIn(0.8f, 4.4f) / 4.5f) * 0.115f).coerceIn(0.585f, 0.685f)
            val lU = min(em.leftPoint.u, em.rightPoint.u).coerceIn(0.24f, 0.44f)
            val rU = max(em.leftPoint.u, em.rightPoint.u).coerceIn(lU + 0.24f, 0.76f)
            em.copy(
                leftPoint = NormalizedPoint(lU, targetV),
                rightPoint = NormalizedPoint(rU, targetV),
            )
        }

        // 4. Compute unobstructed safe walkable ground corridor carpet in visible street perspective
        var maxSafeForwardM = 3.55f
        var stopForRedOrDrop = false

        // Truncate before any central-path obstacle (|azimuth| <= 23°)
        for (hz in hazards) {
            if (hz.risk == RiskLevel.UNKNOWN) continue
            if (abs(hz.azimuthDeg) <= 23f && hz.distanceM > 0.35f) {
                val stop = (hz.distanceM - 0.22f).coerceAtLeast(0.50f)
                if (stop < maxSafeForwardM) maxSafeForwardM = stop
            }
        }

        val nearestElev = normalizedElevations.minByOrNull { it.distanceM }
        if (nearestElev != null && nearestElev.distanceM - 0.14f < maxSafeForwardM) {
            maxSafeForwardM = (nearestElev.distanceM - 0.14f).coerceAtLeast(0.85f)
            stopForRedOrDrop = true
        }
        if (redSignal != null) {
            val redStop = ((redSignal.estimatedDistanceM ?: 5.0f) * 0.54f).coerceIn(1.50f, 3.20f)
            if (redStop < maxSafeForwardM) {
                maxSafeForwardM = redStop
                stopForRedOrDrop = true
            }
        }

        // Adaptively shift & narrow left / right corridor flanks around lateral obstacles
        var leftBoundU = 0.28f
        var rightBoundU = 0.72f
        for (hz in hazards) {
            if (hz.risk == RiskLevel.UNKNOWN || hz.distanceM > maxSafeForwardM + 0.85f) continue
            val roi = hz.imageRoi
            if (roi != null) {
                val cx = (roi.left + roi.right) * 0.5f
                if (cx < 0.48f && roi.right in 0.15f..0.52f) {
                    leftBoundU = max(leftBoundU, (roi.right + 0.025f).coerceAtMost(0.44f))
                } else if (cx >= 0.48f && roi.left in 0.44f..0.88f) {
                    rightBoundU = min(rightBoundU, (roi.left - 0.025f).coerceAtLeast(0.54f))
                }
            } else {
                val relX = hz.worldPosition.x - headPose.position.x
                if (relX < -0.10f) {
                    leftBoundU = max(leftBoundU, 0.34f)
                } else if (relX > 0.10f) {
                    rightBoundU = min(rightBoundU, 0.64f)
                }
            }
        }
        if (rightBoundU - leftBoundU < 0.16f) {
            val mid = ((leftBoundU + rightBoundU) * 0.5f).coerceIn(0.36f, 0.64f)
            leftBoundU = mid - 0.08f
            rightBoundU = mid + 0.08f
        }

        val centerU = (leftBoundU + rightBoundU) * 0.5f
        val nearHalfSpan = ((rightBoundU - leftBoundU) * 0.76f).coerceIn(0.18f, 0.34f)
        val farHalfSpan = (nearHalfSpan * 0.46f).coerceIn(0.08f, 0.16f)
        val midHalfSpan = (nearHalfSpan + farHalfSpan) * 0.5f

        // Start safe walkable carpet all the way from bottom edge (0.89 in 4:3 -> 1.00 in 16:9 CenterCrop)
        // so it flows continuously beneath the transparent Liquid Glass dock up to the curb elevation ramp!
        val nearV = 0.895f
        val rawFarV = (0.735f - (maxSafeForwardM.coerceIn(0.85f, 3.65f) / 3.65f) * 0.155f).coerceIn(0.565f, 0.695f)
        val farV = if (nearestElev != null) {
            max(rawFarV, (nearestElev.leftPoint.v + 0.014f).coerceAtMost(0.715f))
        } else {
            rawFarV
        }
        val midV = (nearV + farV) * 0.5f

        val poly = listOf(
            NormalizedPoint((centerU - nearHalfSpan).coerceIn(0.08f, 0.90f), nearV),
            NormalizedPoint((centerU - midHalfSpan).coerceIn(0.10f, 0.90f), midV),
            NormalizedPoint((centerU - farHalfSpan).coerceIn(0.12f, 0.88f), farV),
            NormalizedPoint((centerU + farHalfSpan).coerceIn(0.12f, 0.88f), farV),
            NormalizedPoint((centerU + midHalfSpan).coerceIn(0.10f, 0.90f), midV),
            NormalizedPoint((centerU + nearHalfSpan).coerceIn(0.08f, 0.92f), nearV),
        )
        val overlay = if (maxSafeForwardM >= 0.60f && nearV - farV >= 0.035f) {
            WalkableGroundOverlay(
                polygon = poly,
                safeClearanceM = maxSafeForwardM,
                isStopBeforeRedOrDrop = stopForRedOrDrop,
            )
        } else {
            WalkableGroundOverlay()
        }

        return overlay to normalizedElevations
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
        val tanHalfV = tan(depthFrame.vfovDeg * PI / 360.0).toFloat()
        val headY = headPose.position.y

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
            for (u in 1 until w - 2) {
                val z0 = zMap[row + u]
                val z1 = zMap[row + u + 1]
                if (z0 <= 0f || z1 <= 0f) continue
                val nearZ = min(z0, z1)
                if (nearZ > maxZ) continue
                val relJump = abs(z0 - z1) / nearZ
                if (relJump < 0.115f || abs(z0 - z1) < 0.18f) continue
                val lap0 = abs(invZ[row + u - 1] - 2f * invZ[row + u] + invZ[row + u + 1])
                val lap1 = abs(invZ[row + u] - 2f * invZ[row + u + 1] + invZ[row + u + 2])
                if (max(lap0, lap1) >= 0.042f) {
                    vEdgeMask[row + u] = true
                }
            }
        }

        // 2. Detect horizontal physical step/table/overhang boundaries (vertical depth jump v -> v+1)
        for (v in 1 until h - 2) {
            val r0 = v * w
            val r1 = (v + 1) * w
            val rm1 = (v - 1) * w
            val rp2 = (v + 2) * w
            for (u in 2 until w - 2) {
                val z0 = zMap[r0 + u]
                val z1 = zMap[r1 + u]
                if (z0 <= 0f || z1 <= 0f) continue
                val nearZ = min(z0, z1)
                if (nearZ > maxZ) continue
                val relJump = abs(z0 - z1) / nearZ
                if (relJump < 0.125f || abs(z0 - z1) < 0.19f) continue
                val lap0 = abs(invZ[rm1 + u] - 2f * invZ[r0 + u] + invZ[r1 + u])
                val lap1 = abs(invZ[r0 + u] - 2f * invZ[r1 + u] + invZ[rp2 + u])
                if (max(lap0, lap1) >= 0.045f) {
                    hEdgeMask[r0 + u] = true
                }
            }
        }

        val rawSegments = ArrayList<DepthEdgeSegment>(48)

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
                    val nz = min(zMap[idx], zMap[idx + 1])
                    if (nz > 0f && nz < minNearZ) minNearZ = nz
                    v++
                }
                val endV = v - 1
                if (endV - startV + 1 >= 3 && minNearZ.isFinite()) {
                    val normU = ((u + 1f) / w).coerceIn(0.02f, 0.98f)
                    val sV = (startV.toFloat() / h).coerceIn(0.06f, 0.94f)
                    val eV = ((endV + 1f) / h).coerceIn(sV + 0.02f, 0.96f)
                    val midNy = 1f - (sV + eV)
                    val estWorldY = headY + midNy * minNearZ * tanHalfV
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
                    val nz = min(zMap[row + u], zMap[(v + 1) * w + u])
                    if (nz > 0f && nz < minNearZ) minNearZ = nz
                    u++
                }
                val endU = u - 1
                if (endU - startU + 1 >= 3 && minNearZ.isFinite()) {
                    val normV = ((v + 1f) / h).coerceIn(0.06f, 0.94f)
                    val sU = (startU.toFloat() / w).coerceIn(0.02f, 0.96f)
                    val eU = ((endU + 1f) / w).coerceIn(sU + 0.02f, 0.98f)
                    val ny = 1f - 2f * normV
                    val estWorldY = headY + ny * minNearZ * tanHalfV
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

    private fun detectDepthElevationStep(
        depthFrame: DepthFrame,
        headPose: Pose,
    ): ElevationHazardMarker? {
        val samples = depthFrame.depthMillimeters ?: return null
        val w = depthFrame.width
        val h = depthFrame.height
        if (w < 16 || h < 16 || samples.size != w * h) return null

        val tanHalfH = tan(depthFrame.hfovDeg * PI / 360.0).toFloat()
        val tanHalfV = tan(depthFrame.vfovDeg * PI / 360.0).toFloat()
        val headY = headPose.position.y
        val rot = headPose.rotation

        val binCount = 14
        val minDist = 0.90f
        val binStep = 0.25f
        val sumY = FloatArray(binCount)
        val cntY = IntArray(binCount)

        val uStart = (w * 0.30f).toInt()
        val uEnd = (w * 0.70f).toInt()
        val vStart = (h * 0.52f).toInt()

        for (v in vStart until h) {
            val ny = 1f - 2f * (v + 0.5f) / h
            val rowOff = v * w
            for (u in uStart until uEnd) {
                val rawMm = samples[rowOff + u].toInt() and 0xFFFF
                if (rawMm == 0) continue
                val d = rawMm * 0.001f
                if (d !in minDist..4.35f) continue
                val nx = 2f * (u + 0.5f) / w - 1f
                val rel = SpatialMath.rotate(rot, Vec3(nx * d * tanHalfH, ny * d * tanHalfV, -d))
                val wy = headY + rel.y
                if (wy !in -0.42f..0.34f || abs(rel.x) > 0.75f) continue
                val fwd = -rel.z
                val bIdx = ((fwd - minDist) / binStep).toInt()
                if (bIdx in 0 until binCount) {
                    sumY[bIdx] += wy
                    cntY[bIdx] += 1
                }
            }
        }

        var prevValidBin = -1
        for (b in 0 until binCount) {
            if (cntY[b] < 3) continue
            if (prevValidBin >= 0 && b - prevValidBin <= 2) {
                val yPrev = sumY[prevValidBin] / cntY[prevValidBin]
                val yCurr = sumY[b] / cntY[b]
                val deltaM = yCurr - yPrev
                if (abs(deltaM) in 0.09f..0.42f) {
                    val stepDist = minDist + (b + 0.2f) * binStep
                    val cm = (abs(deltaM) * 100f).toInt().coerceIn(9, 42)
                    val isDrop = deltaM < 0f
                    val lp = projectWorldPoint(
                        Vec3(headPose.position.x - 0.65f, yPrev, headPose.position.z - stepDist),
                        headPose,
                        depthFrame.hfovDeg,
                        depthFrame.vfovDeg,
                    ) ?: return null
                    val rp = projectWorldPoint(
                        Vec3(headPose.position.x + 0.65f, yPrev, headPose.position.z - stepDist),
                        headPose,
                        depthFrame.hfovDeg,
                        depthFrame.vfovDeg,
                    ) ?: return null
                    return ElevationHazardMarker(
                        id = "elev_depth_$b",
                        leftPoint = lp,
                        rightPoint = rp,
                        distanceM = stepDist,
                        heightDeltaCm = cm,
                        isDropOff = isDrop,
                        labelZh = if (isDrop) "路沿下沉高差 ${cm}cm" else "台阶上升高差 ${cm}cm",
                    )
                }
            }
            prevValidBin = b
        }
        return null
    }

    private fun projectWorldPoint(
        worldPt: Vec3,
        headPose: Pose,
        hfovDeg: Float,
        vfovDeg: Float,
        clampViewport: Boolean = false,
    ): NormalizedPoint? {
        val tanHalfH = tan(hfovDeg * PI / 360.0).toFloat().coerceAtLeast(0.15f)
        val tanHalfV = tan(vfovDeg * PI / 360.0).toFloat().coerceAtLeast(0.15f)
        val invRot = Quat(-headPose.rotation.x, -headPose.rotation.y, -headPose.rotation.z, headPose.rotation.w)
        val rel = SpatialMath.subtract(worldPt, headPose.position)
        val cam = SpatialMath.rotate(invRot, rel)
        val fwd = -cam.z
        if (fwd <= 0.22f) return null
        val rawU = 0.5f + 0.5f * (cam.x / (fwd * tanHalfH))
        val rawV = 0.5f - 0.5f * (cam.y / (fwd * tanHalfV))
        if (!clampViewport && (rawU !in -0.15f..1.15f || rawV !in 0.05f..1.05f)) return null
        return NormalizedPoint(
            u = rawU.coerceIn(0.02f, 0.98f),
            v = rawV.coerceIn(0.12f, 0.99f),
        )
    }
}
