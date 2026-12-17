package com.blindassist.contracts

/**
 * Pinhole of an upright, unmirrored image. Focal lengths and principal point are
 * normalized by width and height respectively. Pose is at exposure, in Stage meters.
 * An approximate optical axis may guide a crop, never a distance measurement.
 */
data class ImageProjection(
    val pose: Pose,
    val fx: Float,
    val fy: Float,
    val cx: Float,
    val cy: Float,
    val approximate: Boolean = false,
) {
    init {
        require(fx.isFinite() && fy.isFinite() && fx > 0f && fy > 0f)
        require(cx.isFinite() && cy.isFinite())
    }
}

data class SurfaceHit(val anchorId: String, val point: Vec3)

/** A frame-bound immutable triangle snapshot. The implementation never queries a live platform provider. */
fun interface SurfaceQuery {
    fun nearest(ray: Ray): SurfaceHit?
}

/** Three measured floor points across the walking corridor, ordered away from the wearer. */
data class GroundSlice(val left: Vec3, val center: Vec3, val right: Vec3)

/**
 * Null registration denotes legacy inputs with preprojected mesh ROIs.
 * A tested ray with no hit must not fall back to the volume of a hollow mesh.
 */
data class FrameRegistration(
    val camera: ImageProjection?,
    val raycastPerformed: Boolean = false,
    val surfaceHit: SurfaceHit? = null,
    val viewport: ImageProjection? = null,
    val ground: List<GroundSlice> = emptyList(),
    val rangeHit: SurfaceHit? = null,
    val surfaces: SurfaceQuery? = null,
    /** The authorized camera is still producing frames, but motion prevents a new bearing. */
    val cameraAwaitingPose: Boolean = false,
)

/** Text is verbatim, including decimal points, signs and leading zeroes. */
data class TextLineObservation(
    val text: String,
    val roi: Roi,
    val confidence: Float? = null,
) {
    override fun toString() = "TextLineObservation(length=${text.length}, roi=$roi)"
}

/** Local-only OCR. Coordinates refer to the exact supplied image. No cloud or disk fallback. */
fun interface TextLocatorPort {
    suspend fun locate(frame: CapturedImageFrame): List<TextLineObservation>
}
