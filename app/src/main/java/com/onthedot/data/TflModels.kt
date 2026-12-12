package com.onthedot.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Wire models for the TfL Unified API. Only the fields the app uses are declared. */

@Serializable
data class ArrivalDto(
    val id: String? = null,
    val vehicleId: String? = null,
    val naptanId: String? = null,
    val lineId: String,
    val lineName: String? = null,
    val platformName: String? = null,
    val direction: String? = null,
    val destinationNaptanId: String? = null,
    val destinationName: String? = null,
    val towards: String? = null,
    val currentLocation: String? = null,
    val timeToStation: Int = 0,
    val expectedArrival: String,
    val timestamp: String? = null,
)

@Serializable
data class LineStatusDto(
    val id: String,
    val name: String = id,
    val lineStatuses: List<StatusDto> = emptyList(),
)

@Serializable
data class StatusDto(
    val statusSeverity: Int = 10,
    val statusSeverityDescription: String = "",
    val reason: String? = null,
)

@Serializable
data class SearchResponseDto(
    val total: Int = 0,
    val matches: List<SearchMatchDto> = emptyList(),
)

@Serializable
data class SearchMatchDto(
    val id: String,
    val name: String,
    val lat: Double? = null,
    val lon: Double? = null,
    val modes: List<String> = emptyList(),
)

@Serializable
data class StopPointDto(
    val id: String? = null,
    val naptanId: String? = null,
    val commonName: String,
    val lat: Double,
    val lon: Double,
    val lineModeGroups: List<LineModeGroupDto> = emptyList(),
)

@Serializable
data class LineModeGroupDto(
    val modeName: String,
    val lineIdentifier: List<String> = emptyList(),
)

@Serializable
data class TimetableResponseDto(val timetable: TimetableDto? = null)

@Serializable
data class TimetableDto(val routes: List<TimetableRouteDto> = emptyList())

@Serializable
data class TimetableRouteDto(
    val stationIntervals: List<StationIntervalDto> = emptyList(),
    val schedules: List<ScheduleDto> = emptyList(),
)

/** The stops after this one, for the trains with this [id] as their intervalId. */
@Serializable
data class StationIntervalDto(val id: String, val intervals: List<IntervalDto> = emptyList())

@Serializable
data class IntervalDto(val stopId: String)

/** [name] says which days, e.g. "Monday - Thursday" or "Saturday (also Good Friday)". */
@Serializable
data class ScheduleDto(val name: String, val knownJourneys: List<JourneyDto> = emptyList())

/** [hour] runs past 23 for trains after midnight, which belong to the day before. */
@Serializable
data class JourneyDto(val hour: String, val minute: String, val intervalId: Int = 0)

val TflJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

object TflParser {
    fun arrivals(body: String): List<ArrivalDto> = TflJson.decodeFromString(body)
    fun lineStatus(body: String): List<LineStatusDto> = TflJson.decodeFromString(body)
    fun timetable(body: String): TimetableResponseDto = TflJson.decodeFromString(body)
    fun search(body: String): SearchResponseDto = TflJson.decodeFromString(body)
    fun stopPoint(body: String): StopPointDto = TflJson.decodeFromString(body)
}
