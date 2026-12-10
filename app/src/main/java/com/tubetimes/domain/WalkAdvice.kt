package com.tubetimes.domain

data class LatLon(val lat: Double, val lon: Double)

data class Advice(
    val distanceM: Double,
    val times: WalkTimes,
    /** One verdict per train, same order as the trains passed in. */
    val verdicts: List<Verdict>,
    /** Index of the first train that can be caught strolling or walking fast, or -1. */
    val firstCatchable: Int,
)

object WalkAdvice {
    fun evaluate(
        preset: Preset,
        trains: List<Train>,
        location: LatLon?,
        speeds: WalkSpeeds,
        serverNowMs: Long,
    ): Advice? {
        location ?: return null
        val distance = Walk.distanceMetres(location.lat, location.lon, preset.lat, preset.lon)
        val times = Walk.times(distance, preset.allowanceSeconds, speeds)
        val verdicts = trains.map { Walk.classify((it.expectedArrivalMs - serverNowMs) / 1000.0, times) }
        return Advice(distance, times, verdicts, Walk.firstCatchable(verdicts))
    }
}
