package com.blindassist.orchestrator

import com.blindassist.contracts.*
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.SpatialMath
import kotlin.math.abs

enum class SceneSide(val label: String, val area: Roi) {
    ANY("", Roi.FULL),
    LEFT("左侧", Roi(0f, 0f, .45f, 1f)),
    CENTER("正前方", Roi(.32f, 0f, .68f, 1f)),
    RIGHT("右侧", Roi(.55f, 0f, 1f, 1f));

    fun accepts(x: Float) = x in area.left..area.right

    companion object {
        fun at(x: Float) = when {
            x < .40f -> LEFT
            x > .60f -> RIGHT
            else -> CENTER
        }
    }
}

data class SceneQuestion(
    val kind: Kind,
    val side: SceneSide = SceneSide.ANY,
    val requiresPoint: Boolean = false,
    val ordinal: Int? = null,
    val fromRight: Boolean = false,
) {
    enum class Kind { OBJECT, TEXT, NUMBER, SIGNAL, DISTANCE }
    val readsText get() = kind == Kind.TEXT || kind == Kind.NUMBER
    internal fun order(x: Float) = if (fromRight) -x else x
}

/** One coherent exposure/pose snapshot retained for the duration of a PTT utterance. */
internal data class SceneSample(
    val frame: SensorFrame,
    val point: PointingTarget?,
    val signs: List<Salient2DDetection>,
    val hazards: List<Hazard>,
    val steps: List<ElevationHazardMarker>,
) {
    val image get() = frame.capturedImage
    val stamp get() = frame.stamp
    fun freshSigns() = signs.filter {
        it.confidence >= .70f && it.stamp.worldEpoch == stamp.worldEpoch &&
            stamp.timeNs - it.stamp.timeNs in 0L..700_000_000L
    }

    fun usefulHazards() = hazards.filter {
        it.confidence >= .55f && it.risk != RiskLevel.UNKNOWN && it.distanceM.isFinite() &&
            it.semantic !in listOf(SemanticClass.FLOOR, SemanticClass.CEILING) && abs(it.azimuthDeg) < 75f
    }

    /** Use a physical point when available. Never resolve a contradictory gesture on another side. */
    fun focus(q: SceneQuestion, id: Long): PointingTarget? {
        val gesture = point?.takeIf { it.isLocked }
        if (gesture != null) {
            val x = gesture.imagePoint?.u ?: if (gesture.hasImageProjection) ImageSpace.center(gesture.roi).u else null
            if (q.side != SceneSide.ANY && (x == null || !q.side.accepts(x))) return null
            return gesture.copy(requestId = id, requestTextOcr = q.readsText)
        }
        if (q.requiresPoint || point != null && q.side == SceneSide.ANY && !point.isLocked) return null
        val matches = usefulHazards().filter { q.side.accepts(it.horizontalPosition()) }
        val item = when {
            q.readsText || q.kind == SceneQuestion.Kind.SIGNAL -> null
            q.ordinal != null -> matches.sortedBy { q.order(it.horizontalPosition()) }.getOrNull(q.ordinal - 1) ?: return null
            matches.size == 1 && (q.side != SceneSide.ANY || abs(matches.single().azimuthDeg) < 18f) -> matches.single()
            q.side != SceneSide.ANY && matches.size > 1 -> return null
            else -> null
        }
        val area = item?.imageRoi ?: when {
            q.side != SceneSide.ANY -> q.side.area
            q.readsText || q.kind == SceneQuestion.Kind.SIGNAL -> Roi.FULL
            else -> Roi(.30f, .25f, .70f, .75f)
        }
        return PointingTarget(
            requestId = id, stamp = stamp, targetId = item?.id ?: "voice-region",
            targetLabelHint = item?.label ?: item?.semantic?.displayNameZh, worldHitPoint = item?.worldPosition,
            roi = area, dwellMs = 0L, isLocked = true, hasReadableTextHint = q.readsText,
            requestTextOcr = q.readsText, confidence = item?.confidence ?: .7f, source = PointingSource.NONE,
            imagePoint = item?.imageRoi?.let(ImageSpace::center),
            hasImageProjection = item == null || item.imageRoi != null,
        )
    }

    fun signal(q: SceneQuestion, focus: PointingTarget): String? {
        val observed = freshSigns().filter {
            val p = ImageSpace.center(it.roi)
            it.category.isTrafficSignal && q.side.accepts(p.u) &&
                focus.hasImageProjection && ImageSpace.contains(focus.roi, p)
        }.sortedBy { q.order(ImageSpace.center(it.roi).u) }
        val sign = if (q.ordinal != null) observed.getOrNull(q.ordinal - 1) else observed.singleOrNull()
        return sign?.let { "${SceneSide.at(ImageSpace.center(it.roi).u).label}${it.category.lightColor()}" }
    }

    fun find(category: TargetSearchCategory, side: SceneSide): String? {
        val signs = freshSigns().filter {
            category.matchesSign(it.category) && side.accepts(ImageSpace.center(it.roi).u)
        }
        if (signs.isNotEmpty()) {
            if (signs.size > 1 && category == TargetSearchCategory.TRAFFIC_SIGNAL) return null
            val sign = signs.maxBy { it.confidence }
            val direction = SceneSide.at(ImageSpace.center(sign.roi).u).label
            val name = if (sign.category.isTrafficSignal) sign.category.lightColor() else sign.category.displayNameZh
            val range = sign.estimatedDistanceM?.takeIf { it.isFinite() && it in .4f..18f }
            return "$direction，$name" + (range?.let { "，" + formatTerseDistanceZh(it) } ?: "")
        }
        if (category.matchesElevationMarker()) {
            steps.filter { side.accepts((it.leftPoint.u + it.rightPoint.u) / 2) }
                .minByOrNull { it.distanceM }?.let {
                    return "${SceneSide.at((it.leftPoint.u + it.rightPoint.u) / 2).label}，${it.labelZh}，${formatTerseDistanceZh(it.distanceM)}"
                }
        }
        if (category == TargetSearchCategory.TRAFFIC_SIGNAL) return null
        val item = usefulHazards().filter {
            category.matchesHazard(it.semantic, it.label) && side.accepts(it.horizontalPosition())
        }.minByOrNull { it.distanceM } ?: return null
        return "${SpatialMath.describeDirectionZh(item.azimuthDeg)}，${item.label ?: item.semantic.displayNameZh}，${formatTerseDistanceZh(item.distanceM)}"
    }

    private fun Hazard.horizontalPosition() = imageRoi?.let { ImageSpace.center(it).u }
        ?: (.5f + azimuthDeg / 100f).coerceIn(0f, 1f)

    private fun VisualSignCategory.lightColor() = when (this) {
        VisualSignCategory.TRAFFIC_LIGHT_RED -> "红灯"
        VisualSignCategory.TRAFFIC_LIGHT_YELLOW -> "黄灯"
        VisualSignCategory.TRAFFIC_LIGHT_GREEN -> "绿灯"
        else -> displayNameZh
    }
}
