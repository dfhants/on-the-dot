package com.onthedot.domain

object Trips {
    /** By distance to the From station. Keeps the order they were added for the same station, or with no location. */
    fun nearestFirst(trips: List<Preset>, location: LatLon?): List<Preset> =
        if (location == null) trips else trips.sortedBy { Walk.distanceMetres(location.lat, location.lon, it.lat, it.lon) }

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
        )
    }
}
