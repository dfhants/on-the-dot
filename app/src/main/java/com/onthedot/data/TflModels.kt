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

val TflJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
}

object TflParser {
    fun arrivals(body: String): List<ArrivalDto> = TflJson.decodeFromString(body)
    fun lineStatus(body: String): List<LineStatusDto> = TflJson.decodeFromString(body)
    fun search(body: String): SearchResponseDto = TflJson.decodeFromString(body)
    fun stopPoint(body: String): StopPointDto = TflJson.decodeFromString(body)
}
