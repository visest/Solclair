package com.blindassist.geometry

import com.blindassist.contracts.DepthFrame
import com.blindassist.contracts.MeshBoxSummary
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Roi
import com.blindassist.contracts.Salient2DDetection
import com.blindassist.contracts.SemanticClass
import com.blindassist.contracts.Vec3
import com.blindassist.contracts.VisualSignCategory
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
                if (worldY < 0.24f || worldY > 2.05f) continue
                if (abs(relWorld.x) > 2.25f) continue
                if (relWorld.x !in GRID_MIN_X..GRID_MAX_X || relWorld.z !in GRID_MIN_Z..GRID_MAX_Z) continue

                val col = ((relWorld.x - GRID_MIN_X) / CELL_SIZE_M).toInt().coerceIn(0, GRID_COLS - 1)
                val row = ((relWorld.z - GRID_MIN_Z) / CELL_SIZE_M).toInt().coerceIn(0, GRID_ROWS - 1)
                val idx = row * GRID_COLS + col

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

            rawClusterId += 1
            clusters += MeshBoxSummary(
                id = "depth_raw_$rawClusterId",
                center = Vec3(centerX, (groundedMinY + cMaxY) * 0.5f, (cMinZ + cMaxZ) * 0.5f),
                size = Vec3(sizeX, sizeY, sizeZ),
                semantic = semantic,
                label = label,
                isDynamic = isDynamic,
                imageRoi = roi,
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
}
