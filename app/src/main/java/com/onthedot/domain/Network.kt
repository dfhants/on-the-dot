package com.onthedot.domain

import com.onthedot.data.ArrivalDto
import com.onthedot.data.TflJson
import kotlinx.serialization.Serializable

@Serializable
data class NetworkStation(val id: String, val name: String, val lat: Double, val lon: Double)

/** One regular service pattern: its stops in travel order for [direction] ("outbound" or "inbound"). */
@Serializable
data class Route(
    val line: String,
    val direction: String,
    val stops: List<String>,
    /** Set where TfL runs two ways between the same ends, e.g. "Bank" or "Charing Cross". */
    val via: String? = null,
) {
    /** True if a train on this route calls at [to] after [from], no later than the final call at [end]. */
    fun serves(from: String, to: String, end: String = stops.last()): Boolean {
        // The last occurrence of the end stop: Circle line trains pass Edgware Road, then end there.
        val endAt = stops.lastIndexOf(end)
        val start = stops.indexOf(from)
        if (start < 0 || start >= endAt) return false
        return (start + 1..endAt).any { stops[it] == to }
    }
}

enum class Serves { YES, NO, UNKNOWN }

/** Every tube station and regular route, bundled as assets/network.json (scripts/update_network.py). */
@Serializable
data class Network(val stations: List<NetworkStation>, val routes: List<Route>) {
    private val byId by lazy { stations.associateBy { it.id } }

    fun station(id: String): NetworkStation? = byId[id]

    fun linesAt(id: String): List<String> = routes.filter { id in it.stops }.map { it.line }.distinct()

    /** Lines with a direct train from [from] to [to]. */
    fun directLines(from: String, to: String): List<String> =
        routes.filter { it.serves(from, to) }.map { it.line }.distinct()

    /** Stations reachable from [from] without changing, in name order. */
    fun destinationsFrom(from: String): List<NetworkStation> {
        val ids = routes.flatMap { r ->
            val i = r.stops.indexOf(from)
            if (i < 0) emptyList() else r.stops.drop(i + 1)
        }.toSet() - from
        return stations.filter { it.id in ids }
    }



    /** Decides which trains in one arrivals response for [from] call at [to]. */
    fun matcher(from: String, to: String, raw: List<ArrivalDto>): (ArrivalDto) -> Serves {
        // Some predictions have no direction; borrow it from other trains on the same platform.
        val platformDirection = raw.groupBy { it.lineId to it.platformName }
            .mapValues { (_, v) -> v.mapNotNull { it.direction?.ifBlank { null } }.distinct().singleOrNull() }
        return { dto ->
            val direction = dto.direction?.ifBlank { null } ?: platformDirection[dto.lineId to dto.platformName]
            serves(from, to, dto, direction)
        }
    }

    private fun serves(from: String, to: String, dto: ArrivalDto, direction: String?): Serves {
        val end = dto.destinationNaptanId?.ifBlank { null }
        if (end == from) return Serves.NO
        val here = routes.filter { it.line == dto.lineId && from in it.stops && (direction == null || it.direction == direction) }
        val onWay = if (end == null) emptyList() else here.filter { it.serves(from, end, end) }
        if (end == null || onWay.isEmpty()) {
            // "Check front of train", or an end stop that isn't on a regular route.
            return if (here.any { it.serves(from, to) }) Serves.UNKNOWN else Serves.NO
        }
        val via = viaOf(dto.towards)
        val candidates = onWay.filter { via != null && it.via.equals(via, ignoreCase = true) }.ifEmpty { onWay }
        val results = candidates.map { it.serves(from, to, end) }
        return when {
            results.all { it } -> Serves.YES
            results.none { it } -> Serves.NO
            else -> Serves.UNKNOWN
        }
    }

    companion object {
        fun parse(json: String): Network = TflJson.decodeFromString(serializer(), json)

        /** "Edgware via CX" -> "Charing Cross". */
        private fun viaOf(towards: String?): String? {
            val via = towards?.substringAfter(" via ", "")?.trim()?.ifBlank { null } ?: return null
            return if (via.equals("CX", ignoreCase = true)) "Charing Cross" else via
        }
    }
}
