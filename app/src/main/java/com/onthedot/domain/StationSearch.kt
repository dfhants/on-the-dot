package com.onthedot.domain

/** Station suggestions for the From and To fields. */
object StationSearch {
    enum class Why { NEAR, RECENT, NAME }
    data class Match(val station: NetworkStation, val why: Why)

    const val NEAR_M = 1609.344 // 1 mile
    const val MAX = 5

    /** Before typing, this many nearby stations always leave room for recent ones. */
    private const val MAX_NEAR_BEFORE_TYPING = 3

    /**
     * Up to [MAX] stations whose name contains [query]: those within a mile of [location], nearest
     * first, then [recent] ones, latest first, then the rest A-Z, with names that start with the query
     * ahead of names that only contain it. With no query, only nearby and recent stations.
     */
    fun suggest(stations: List<NetworkStation>, query: String, location: LatLon?, recent: List<String>): List<Match> {
        val q = plain(query)
        val found = stations.filter { plain(it.name).contains(q) }
        val near = if (location == null) emptyList() else {
            found.map { it to Walk.distanceMetres(location.lat, location.lon, it.lat, it.lon) }
                .filter { it.second < NEAR_M }.sortedBy { it.second }.map { it.first }
        }
        val known = recent.mapNotNull { id -> found.firstOrNull { it.id == id } }
        if (q.isEmpty()) {
            val others = known - near.take(MAX_NEAR_BEFORE_TYPING).toSet()
            val room = (MAX - others.size).coerceAtLeast(MAX_NEAR_BEFORE_TYPING)
            return label(near.take(room), known, emptyList())
        }
        return label(near, known, found.sortedWith(compareBy({ !plain(it.name).startsWith(q) }, { it.name })))
    }

    private fun label(near: List<NetworkStation>, recent: List<NetworkStation>, rest: List<NetworkStation>): List<Match> =
        (near.map { Match(it, Why.NEAR) } + recent.map { Match(it, Why.RECENT) } + rest.map { Match(it, Why.NAME) })
            .distinctBy { it.station.id }.take(MAX)

    /** Ignores case, apostrophes and full stops. */
    private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == ' ' }.trim()
}
