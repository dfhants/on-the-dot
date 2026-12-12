package com.onthedot.domain

data class LatLon(val lat: Double, val lon: Double)

object WalkAdvice {
    /** Closer than this you are at the station, where the allowance for reaching the platform no longer holds. */
    const val AT_STATION_M = 100.0

    /** One verdict per train, or null without a location or once you are at the station. */
    fun evaluate(
        preset: Preset,
        trains: List<Train>,
        location: LatLon?,
        speeds: WalkSpeeds,
        serverNowMs: Long,
    ): List<Verdict>? {
        location ?: return null
        val distance = Walk.distanceMetres(location.lat, location.lon, preset.lat, preset.lon)
        if (distance < AT_STATION_M) return null
        val times = Walk.times(distance, preset.allowanceSeconds, speeds)
        return trains.map { Walk.classify((it.expectedArrivalMs - serverNowMs) / 1000.0, times) }
    }
}
