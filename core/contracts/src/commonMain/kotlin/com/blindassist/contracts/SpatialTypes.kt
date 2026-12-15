package com.blindassist.contracts

/**
 * Right-handed world coordinates in meters (Stage convention: +X right, +Y up, -Z forward).
 */
data class Vec3(
    val x: Float,
    val y: Float,
    val z: Float,
) {
    companion object {
        val ZERO = Vec3(0f, 0f, 0f)
        val FORWARD = Vec3(0f, 0f, -1f)
        val UP = Vec3(0f, 1f, 0f)
    }
}

data class Quat(
    val x: Float,
    val y: Float,
    val z: Float,
    val w: Float,
) {
    companion object {
        val IDENTITY = Quat(0f, 0f, 0f, 1f)
    }
}

data class Pose(
    val position: Vec3,
    val rotation: Quat = Quat.IDENTITY,
) {
    companion object {
        val IDENTITY = Pose(Vec3.ZERO, Quat.IDENTITY)
    }
}

data class Ray(
    val origin: Vec3,
    val direction: Vec3,
)

/**
 * Normalized image Region-of-Interest in [0f, 1f], top-left origin.
 */
data class Roi(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    init {
        require(left in 0f..1f && right in 0f..1f && left <= right) {
            "Invalid horizontal ROI bounds: [$left, $right]"
        }
        require(top in 0f..1f && bottom in 0f..1f && top <= bottom) {
            "Invalid vertical ROI bounds: [$top, $bottom]"
        }
    }

    companion object {
        val FULL = Roi(0f, 0f, 1f, 1f)
    }
}

/**
 * Normalized 2D viewport coordinate in [0f, 1f] (top-left origin), used for full-silhouette outer contours.
 */
data class NormalizedPoint(
    val u: Float,
    val v: Float,
)

/**
 * Unified monotonic timestamp and spatial coordinate epoch.
 * [worldEpoch] increments whenever SLAM relocalizes or recenter resets the origin.
 */
data class Stamp(
    val frameId: Long,
    val timeNs: Long,
    val worldEpoch: Long = 0L,
)

enum class TrackingHealth {
    TRACKING,
    LIMITED,
    LOST,
}

enum class RiskLevel(val severity: Int) {
    LOW(1),
    UNKNOWN(2),
    WARN(3),
    CRITICAL(4),
}

enum class RecognitionTask {
    OBSTACLE_DETECT,
    OBJECT_IDENTIFY,
    TEXT_OCR,
}

enum class PrivacyPolicy {
    LOCAL_SECURE_ONLY,
    LOCAL_READBACK_ONLY,
    CLOUD_ALLOWED,
}

enum class FrameAccessDomain {
    SECURE_ONLY,
    READBACK_ALLOWED,
}

/**
 * Controlled token referencing a platform-owned camera/sensor image frame without exposing raw pixels
 * or platform handles across feature boundaries.
 */
data class FrameRef(
    val id: String,
    val stamp: Stamp,
    val width: Int,
    val height: Int,
    val accessDomain: FrameAccessDomain = FrameAccessDomain.SECURE_ONLY,
    val hintObjectId: String? = null,
)

enum class SemanticClass(val displayNameZh: String) {
    UNKNOWN("障碍物"),
    FLOOR("地面"),
    CEILING("天花板"),
    WALL("墙面"),
    DOOR("门"),
    WINDOW("窗户"),
    TABLE("桌子"),
    SOFA("沙发"),
    CHAIR("椅子"),
    HUMAN("行人"),
    COLUMN("柱子"),
    CABINET("柜子"),
    BED("床"),
    PLANT("绿植"),
    SCREEN("屏幕"),
    STAIRWAY("楼梯"),
    OBSTACLE_GENERIC("前方障碍"),
}

/**
 * Lightweight immutable bounding representation of a scanned 3D spatial mesh anchor.
 * All coordinates are in Stage world space (meters).
 */
data class MeshBoxSummary(
    val id: String,
    val center: Vec3,
    val size: Vec3,
    val semantic: SemanticClass = SemanticClass.UNKNOWN,
    val label: String? = null,
    val hasReadableText: Boolean = false,
    val isDynamic: Boolean = false,
    val isPlanarSurfaceTarget: Boolean = false,
    /** Optional projection supplied by a calibrated sensor or the simulator. */
    val imageRoi: Roi? = null,
    /** Optional closed outer silhouette polygon in normalized [0, 1] viewport coordinates completely enclosing the object. */
    val contourPolygon: List<NormalizedPoint> = emptyList(),
)

data class MeshSnapshot(
    val stamp: Stamp,
    val boxes: List<MeshBoxSummary>,
)

data class DepthFrame(
    val stamp: Stamp,
    val width: Int,
    val height: Int,
    val minRangeM: Float,
    val maxRangeM: Float,
    /**
     * Optional row-major unsigned 16-bit depth samples in millimeters (`0` = invalid / sky / specular dropout).
     * Pure Kotlin [ShortArray] (`sample.toInt() and 0xFFFF`); length must equal `width * height` when non-null.
     */
    val depthMillimeters: ShortArray? = null,
    val hfovDeg: Float = 66f,
    val vfovDeg: Float = 52f,
) {
    init {
        if (depthMillimeters != null) {
            require(width > 0 && height > 0 && depthMillimeters.size == width * height) {
                "Expected depthMillimeters size ${width * height}, got ${depthMillimeters.size}"
            }
        }
    }

    override fun toString(): String =
        "DepthFrame(stamp=$stamp, ${width}x$height, range=${minRangeM}..${maxRangeM}m, samples=${depthMillimeters != null})"
}

data class PlatformCapabilities(
    val platformName: String,
    val hasSpatialMesh: Boolean,
    val hasRawDepth: Boolean,
    val hasHandTracking: Boolean,
    val hasCameraReadback: Boolean,
    val hasSpatialAudio: Boolean,
)
