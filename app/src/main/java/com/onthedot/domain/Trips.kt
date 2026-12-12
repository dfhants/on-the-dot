package com.onthedot.domain

object Trips {
    /** By distance to the From station. Keeps the order they were added for the same station, or with no location. */
    fun nearestFirst(trips: List<Preset>, location: LatLon?): List<Preset> =
        if (location == null) trips else trips.sortedBy { Walk.distanceMetres(location.lat, location.lon, it.lat, it.lon) }

    /** An end only counts as nearer if it is this much closer, so directions don't flicker when you are far from both. */
    private const val CLEARLY_NEARER = 0.8

    /**
     * [trip] starting from the end you are nearer. A direction you chose yourself stays until you are nearer the
     * other end. Left alone if the opposite trip is also in [saved], or there is no direct train back.
     */
    fun facingYou(network: Network, trip: Preset, saved: List<Preset>, location: LatLon): Preset {
        if (trip.filter != null) return trip
        val to = network.station(trip.destinationId) ?: return trip
        val fromMetres = Walk.distanceMetres(location.lat, location.lon, trip.lat, trip.lon)
        val toMetres = Walk.distanceMetres(location.lat, location.lon, to.lat, to.lon)
        val near = when {
            fromMetres < toMetres * CLEARLY_NEARER -> trip.stationId
            toMetres < fromMetres * CLEARLY_NEARER -> trip.destinationId
            else -> return trip
        }
        if (near == trip.nearEnd) return trip
        if (near == trip.stationId || trip.nearEnd == Preset.CHOSEN) return trip.copy(nearEnd = near)
        return flipped(network, trip, saved)?.copy(nearEnd = near) ?: trip
    }

    /** [trip] the other way round, on the same lines. Null if that is in [saved] too, or there is no direct train back. */
    fun flipped(network: Network, trip: Preset, saved: List<Preset>): Preset? {
        if (saved.any { it.stationId == trip.destinationId && it.destinationId == trip.stationId }) return null
        return of(network, saved, trip.destinationId, trip.stationId, trip.effectiveLineIds)
            ?.copy(allowanceSeconds = saved.firstOrNull { it.stationId == trip.destinationId }?.allowanceSeconds ?: trip.allowanceSeconds)
    }

    /**
     * The trip for the stations and [lines] picked when adding or editing a favourite. Lines with no
     * direct train are ignored, and none means all of them. Reuses a matching saved trip, so its
     * allowance carries over.
     */
    fun of(network: Network, saved: List<Preset>, fromId: String, toId: String, lines: List<String> = emptyList()): Preset? {
        val direct = network.directLines(fromId, toId)
        val chosen = direct.filter { it in lines }.ifEmpty { direct }
        if (chosen.isEmpty()) return null
        val id = "trip:$fromId:$toId"
        saved.firstOrNull { it.id == id || (it.stationId == fromId && it.destinationId == toId && it.filter == null) }
            ?.let { return it.copy(lineIds = chosen) }
        val from = network.station(fromId) ?: return null
        val to = network.station(toId) ?: return null
        val all = network.linesAt(fromId)
        return Preset(
            id = id,
            stationId = from.id,
            stationName = from.name,
            lat = from.lat,
            lon = from.lon,
            destinationId = to.id,
            destinationName = to.name,
            lineIds = chosen,
            stationLineIds = all,
            // The allowance belongs to the station, so copy it from any saved trip starting there.
            allowanceSeconds = saved.firstOrNull { it.stationId == fromId }?.allowanceSeconds ?: 90,
            nearEnd = Preset.CHOSEN,
        )
    }
}
