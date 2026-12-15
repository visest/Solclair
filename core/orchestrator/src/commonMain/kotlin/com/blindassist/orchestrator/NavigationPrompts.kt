package com.blindassist.orchestrator

import com.blindassist.contracts.ManeuverType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.NavigationTelemetry

/** One instance per guidance subscription. Distance updates within a milestone stay silent. */
internal class NavigationPrompts {
    private enum class Bucket { START, PRE_TURN, NOW, ARRIVED }
    private data class Milestone(val road: String?, val maneuver: ManeuverType, val bucket: Bucket)
    private var last: Milestone? = null
    private var paused = false

    fun next(telemetry: NavigationTelemetry): String? {
        if (telemetry.state == NavigationConnectionState.GPS_WEAK_PAUSED) {
            if (paused) return null
            paused = true
            return telemetry.state.labelZh
        }
        paused = false
        if (telemetry.state != NavigationConnectionState.AMAP_ROUTING &&
            telemetry.state != NavigationConnectionState.SIMULATED_ROUTING
        ) {
            last = null
            return null
        }

        val distance = telemetry.distanceToManeuverM
        val bucket = when {
            telemetry.maneuver == ManeuverType.ARRIVED -> Bucket.ARRIVED
            distance > 50 -> Bucket.START
            distance in 16..35 -> Bucket.PRE_TURN
            distance <= 15 -> Bucket.NOW
            else -> return null
        }
        val milestone = Milestone(telemetry.roadName, telemetry.maneuver, bucket)
        if (last == milestone) return null
        last = milestone

        telemetry.instructionText?.takeIf { it.isNotBlank() }?.let { return it }
        val maneuver = telemetry.maneuver.labelZh
        return when (bucket) {
            Bucket.ARRIVED -> maneuver
            Bucket.NOW -> "现在$maneuver"
            else -> "前方${distance}米，$maneuver"
        }
    }
}
