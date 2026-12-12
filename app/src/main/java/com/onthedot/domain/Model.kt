package com.onthedot.domain

import kotlinx.serialization.Serializable

/** Restricts a preset to one direction ("Northbound") or one exact platform name. */
@Serializable
data class PlatformFilter(val kind: Kind, val value: String) {
    enum class Kind { DIRECTION, PLATFORM }

    fun matches(platformName: String): Boolean = when (kind) {
        Kind.DIRECTION -> directionOf(platformName).equals(value, ignoreCase = true)
        Kind.PLATFORM -> platformName.equals(value, ignoreCase = true)
    }

    /** Short label for the notification, e.g. "northbound" or "platform 2". */
    fun label(): String = when (kind) {
        Kind.DIRECTION -> value.lowercase()
        Kind.PLATFORM -> platformOf(value).lowercase()
    }

    companion object {
        /** "Northbound - Platform 2" -> "Northbound". Platforms without a direction return "". */
        fun directionOf(platformName: String): String =
            if (platformName.contains(" - ")) platformName.substringBefore(" - ").trim() else ""

        /** "Northbound - Platform 2" -> "Platform 2". */
        fun platformOf(platformName: String): String =
            if (platformName.contains(" - ")) platformName.substringAfter(" - ").trim() else platformName.trim()
    }
}

@Serializable
data class Preset(
    val id: String,
    val stationId: String,
    val stationName: String,
    val lat: Double,
    val lon: Double,
    val destinationId: String,
    val destinationName: String,
    /** Lines to show. Empty means every line at the station. */
    val lineIds: List<String>,
    /** Every tube line serving the station, from /StopPoint/{id}. */
    val stationLineIds: List<String> = lineIds,
    val filter: PlatformFilter? = null,
    /** Time for gates, escalators and reaching the platform. */
    val allowanceSeconds: Int = 90,
    /**
     * The end you were nearer when the direction was last settled. [CHOSEN] if you picked the direction yourself since
     * then, and null if it has never been settled. See [Trips.facingYou].
     */
    val nearEnd: String? = null,
) {
    companion object {
        const val CHOSEN = ""
    }

    val effectiveLineIds: List<String> get() = lineIds.ifEmpty { stationLineIds }
}

/** One processed prediction. [lineIds] has more than one entry when TfL lists the same train under two lines. */
data class Train(
    val key: String,
    val lineIds: List<String>,
    val platformName: String,
    val destination: String,
    val towards: String?,
    val currentLocation: String?,
    /** Server-clock epoch millis. */
    val expectedArrivalMs: Long,
    /** False if TfL doesn't say enough to tell whether the train calls at the chosen destination. */
    val certain: Boolean = true,
    /** From the timetable, as TfL has no live prediction yet. See [Timetabled]. */
    val scheduled: Boolean = false,
)

data class LineStatus(
    val lineId: String,
    val lineName: String,
    val severity: Int,
    val description: String,
    val reason: String?,
) {
    val isGoodService: Boolean get() = severity == GOOD_SERVICE || severity == NO_ISSUES

    /** Severe delays, or some or all of the line not running. Everything else is a lesser problem. */
    val isSevere: Boolean get() = severity in SEVERE

    /** "Severe Delays" -> "Severe", "Service Closed" -> "Closed". */
    val shortDescription: String get() = description.removeSuffix(" Delays").removePrefix("Service ")

    companion object {
        const val GOOD_SERVICE = 10
        const val NO_ISSUES = 18

        /**
         * Closed, Suspended, Part Suspended, Planned Closure, Part Closure, Severe Delays, Bus
         * Service, Part Closed, Not Running, Service Closed.
         */
        private val SEVERE = setOf(1, 2, 3, 4, 5, 6, 8, 11, 16, 20)

        /**
         * TfL severities are not ordered above 10 (e.g. 20 = Service Closed, 18 = No Issues), so:
         * anything below 10 beats anything above, lower is worse below 10, and good service loses.
         */
        fun worst(severities: List<Int>): Int? {
            if (severities.isEmpty()) return null
            val bad = severities.filter { it != GOOD_SERVICE && it != NO_ISSUES }
            if (bad.isEmpty()) return severities.first()
            return bad.minBy { if (it < GOOD_SERVICE) it else it + 100 }
        }
    }
}

data class Station(
    val id: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val lineIds: List<String>,
)
