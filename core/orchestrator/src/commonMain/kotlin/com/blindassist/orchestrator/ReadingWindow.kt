package com.blindassist.orchestrator

import com.blindassist.contracts.*
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.SceneSurfaces
import com.blindassist.geometry.SpatialMath
import com.blindassist.geometry.VisualFrameProcessor
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A single short-lived enlargement. [sourceRoi] is in the upright sensor image.
 * [panelRoi] is present only when we have a Stage-to-display projection.
 * A null transcript means render the original enlarged pixels only.
 */
data class ReadingWindow(
    val sourceRoi: Roi,
    val enlargedPixels: CapturedImageFrame,
    val transcript: String?,
    val panelRoi: Roi? = null,
    val surface: SurfaceHit? = null,
    val approximate: Boolean = false,
) {
    override fun toString() = "ReadingWindow(sourceRoi=$sourceRoi, confirmed=${transcript != null})"
}

internal data class TextScan(
    val stamp: Stamp,
    val pose: Pose,
    val lines: List<TextLineObservation>,
) {
    fun confirms(line: TextLineObservation, sample: SceneSample): Boolean {
        val other = sample.image?.stamp ?: return false
        return other.worldEpoch == stamp.worldEpoch && abs(other.timeNs - stamp.timeNs) in 1L..1_650_000_000L &&
            ImageSpace.near(pose, sample.frame.headPose) && lines.any { line.sameAs(it) }
    }
}

internal fun TextLineObservation.sameAs(other: TextLineObservation): Boolean {
    if (text != other.text) return false
    val a = ImageSpace.center(roi)
    val b = ImageSpace.center(other.roi)
    return abs(a.u - b.u) <= .038f && abs(a.v - b.v) <= .030f &&
        abs((roi.right - roi.left) - (other.roi.right - other.roi.left)) <= .08f
}

/** Carries the camera viewing rays through small pose changes between OCR and composition. */
internal class ReadingAnchor(
    val window: ReadingWindow,
    private val source: SceneSample,
    val owner: Long?,
    val untilNs: Long,
    val line: TextLineObservation,
    val directed: Boolean = true,
) {
    // Keep only the target binding during a mismatch. The stale window cannot reappear
    // while the next exposure is being checked.
    var hidden = false
        private set

    fun hide() { hidden = true }

    private val projection = source.frame.registration?.camera
    private val depth = projection?.let { camera ->
        val point = window.surface?.point ?: return@let null
        (-ImageSpace.local(camera.pose, point).z).takeIf { it in .18f..8f }
    }

    fun place(now: SceneSample): ReadingWindow? {
        if (now.image == null || now.stamp.worldEpoch != source.stamp.worldEpoch || now.stamp.timeNs > untilNs ||
            !ImageSpace.near(source.frame.headPose, now.frame.headPose, if (depth == null) .065f else .16f, .9975f)
        ) return null
        if (owner != null && now.point?.requestId != owner) return null
        if (source.frame.registration == null) return window
        val display = now.frame.registration?.viewport ?: return null
        val hit = window.surface
        if (hit != null && now.frame.meshSnapshot?.boxes?.any { it.id == hit.anchorId } != true) return null
        val box = reproject(display) ?: return null
        return window.copy(panelRoi = box, approximate = projection?.approximate != false || depth == null)
    }

    fun expectedRoi(now: SceneSample): Roi? = if (projection == null) window.sourceRoi
        else now.frame.registration?.camera?.let(::reproject)

    private fun reproject(display: ImageProjection): Roi? {
        val camera = projection ?: return null
        fun placeAt(u: Float, v: Float): NormalizedPoint? {
            val p = NormalizedPoint(u, v)
            // With no measured depth, use only a bearing. Never fabricate a range or a world hit.
            val world = if (depth != null) ImageSpace.pointOnPlane(camera, p, depth)
                else SpatialMath.add(display.pose.position, ImageSpace.ray(camera, p).direction)
            return ImageSpace.project(display, world)
        }
        val r = window.sourceRoi
        val a = placeAt(r.left, r.top) ?: return null
        val b = placeAt(r.right, r.bottom) ?: return null
        return ImageSpace.clipped(minOf(a.u, b.u), minOf(a.v, b.v), maxOf(a.u, b.u), maxOf(a.v, b.v))
    }
}

/** Single-line selection and local pixel processing. No UI, network or speech dependencies. */
internal class LocalReader(
    private val locator: TextLocatorPort,
    private val dispatcher: CoroutineDispatcher,
) {
    suspend fun scan(sample: SceneSample, region: Roi = Roi.FULL): TextScan? {
        val image = sample.image ?: return null
        return withContext(dispatcher) {
            val full = region == Roi.FULL
            val bounds = if (full) region else VisualFrameProcessor.sampledRoi(image, region)
            val input = if (full) image else VisualFrameProcessor.cropRoi(image, bounds)
            val lines = try {
                withTimeoutOrNull(1_600L) { locator.locate(input) } ?: return@withContext null
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                return@withContext null
            }
            val useful = lines.asSequence().filter { line ->
                val r = line.roi
                line.text.isNotBlank() && line.text.length <= 100 && line.text.any { it.isLetterOrDigit() } &&
                    line.text.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' } &&
                    line.confidence?.let { it in .60f..1f } != false &&
                    (r.right - r.left) * input.width >= 5f && (r.bottom - r.top) * input.height >= 6f
            }.map { if (full) it else it.copy(roi = ImageSpace.fromCrop(bounds, it.roi)) }
                .take(64).toList()
            TextScan(image.stamp, sample.frame.headPose, useful)
        }
    }

    /** Unprompted reading favors short central signs. Ties between similar candidates are silent. */
    fun ambient(scan: TextScan, previous: TextScan?, sample: SceneSample): TextLineObservation? {
        if (previous == null) return null
        val region = Roi(.20f, .16f, .80f, .82f)
        return select(scan.lines.filter {
            it.text.length <= 20 && (it.text.length >= 2 || it.text.first().isDigit()) &&
                it.roi.right - it.roi.left < .53f && it.roi.bottom - it.roi.top < .18f &&
                ImageSpace.contains(region, ImageSpace.center(it.roi)) && previous.confirms(it, sample)
        }, null, null)
    }

    fun select(
        lines: List<TextLineObservation>,
        focus: PointingTarget?,
        q: SceneQuestion?,
    ): TextLineObservation? {
        val aim = focus?.imagePoint ?: ImageSpace.center(focus?.roi ?: Roi.FULL)
        val candidates = lines.filter {
            val center = ImageSpace.center(it.roi)
            (q?.kind != SceneQuestion.Kind.NUMBER || it.text.any(Char::isDigit)) &&
                (q == null || q.side.accepts(center.u)) &&
                (focus == null || focus.hasImageProjection && (
                    ImageSpace.contains(focus.roi, center) ||
                        focus.imagePoint?.let { p -> ImageSpace.contains(it.roi, p) } == true
                    ))
        }
        if (q?.ordinal != null) return candidates.sortedWith(
            compareBy<TextLineObservation> { q.order(ImageSpace.center(it.roi).u) }.thenBy { it.roi.top },
        ).getOrNull(q.ordinal - 1)
        if (candidates.size <= 1) return candidates.singleOrNull()
        if (focus?.source == PointingSource.NONE && q?.side != null && q.side != SceneSide.ANY) return null
        fun score(line: TextLineObservation): Float {
            val r = line.roi
            val dx = max(0f, max(r.left - aim.u, aim.u - r.right))
            val dy = max(0f, max(r.top - aim.v, aim.v - r.bottom))
            return dx + dy * .95f
        }
        val sorted = candidates.sortedBy(::score)
        return sorted[0].takeIf { score(sorted[1]) - score(it) >= .022f }
    }

    suspend fun enlarge(
        sample: SceneSample, line: TextLineObservation, confirmed: Boolean,
    ): ReadingWindow? = withContext(dispatcher) {
        val image = sample.image ?: return@withContext null
        val r = line.roi
        val h = r.bottom - r.top
        val bounds = ImageSpace.padded(r, (.3f * h * image.height / image.width).coerceIn(.006f, .04f), .24f * h)
        val pixels = VisualFrameProcessor.readableCrop(image, bounds)
        val quality = VisualFrameProcessor.assessQuality(pixels)
        if (!quality.isUsable && quality.sharpnessScore < 1.6f) return@withContext null
        val registration = sample.frame.registration
        val camera = registration?.camera
        val surfaces = registration?.surfaces
        val surface = if (camera != null && surfaces != null) SceneSurfaces.locateLine(surfaces, camera, r) else null
        ReadingWindow(
            sourceRoi = r, surface = surface,
            enlargedPixels = pixels,
            transcript = line.text.takeIf { confirmed && it.length <= 20 },
        )
    }
}
