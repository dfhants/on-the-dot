package com.tubetimes.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

enum class Verdict(val label: String) {
    STROLL("Stroll"),
    WALK_FAST("Walk fast"),
    RUN_OR_WAIT("Run or wait for the next"),
    MISSED("Missed"),
}

/** Speeds in metres per second. */
data class WalkSpeeds(
    val normal: Double = 1.3,
    val fast: Double = 1.8,
    val run: Double = 2.5,
)

data class WalkTimes(val normalSeconds: Double, val fastSeconds: Double, val runSeconds: Double)

/**
 * Pure walk-time logic. Walking time = straight-line distance x [ROUTE_FACTOR] / speed + allowance.
 *
 * Classification of a train [secondsToTrain] away:
 * - Stroll:     secondsToTrain >= normal walking time
 * - Walk fast:  fast walking time <= secondsToTrain < normal walking time
 * - Run or wait for the next: running time <= secondsToTrain < fast walking time
 * - Missed:     secondsToTrain < running time (or the train is already due/gone)
 *
 * Arriving exactly on time counts as making it, so each boundary belongs to the better verdict.
 */
object Walk {
    const val ROUTE_FACTOR = 1.3
    private const val EARTH_RADIUS_M = 6_371_008.8

    fun times(distanceM: Double, allowanceSeconds: Int, speeds: WalkSpeeds): WalkTimes {
        require(distanceM >= 0) { "distance must be >= 0" }
        val route = distanceM * ROUTE_FACTOR
        return WalkTimes(
            normalSeconds = route / speeds.normal + allowanceSeconds,
            fastSeconds = route / speeds.fast + allowanceSeconds,
            runSeconds = route / speeds.run + allowanceSeconds,
        )
    }

    fun classify(secondsToTrain: Double, times: WalkTimes): Verdict = when {
        secondsToTrain <= 0 -> Verdict.MISSED
        secondsToTrain >= times.normalSeconds -> Verdict.STROLL
        secondsToTrain >= times.fastSeconds -> Verdict.WALK_FAST
        secondsToTrain >= times.runSeconds -> Verdict.RUN_OR_WAIT
        else -> Verdict.MISSED
    }

    /** Index of the first train that can be caught by strolling or walking fast, or -1. */
    fun firstCatchable(verdicts: List<Verdict>): Int =
        verdicts.indexOfFirst { it == Verdict.STROLL || it == Verdict.WALK_FAST }

    /** Great-circle distance in metres. */
    fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a))
    }
}
