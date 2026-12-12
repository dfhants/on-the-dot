package com.onthedot.domain

import com.onthedot.data.ArrivalDto
import java.time.Instant
import kotlin.math.abs

object ArrivalProcessor {

    /** Predictions for the same vehicle and platform within this window are one train. */
    const val DUPLICATE_WINDOW_MS = 60_000L

    /** A train stays listed, counting below zero, for this long after its expected time (it may be at the platform). */
    const val EXPIRED_GRACE_MS = 15_000L

    /**
     * Filters, de-duplicates and sorts raw predictions.
     *
     * - drops predictions with negative timeToStation, and ones more than [EXPIRED_GRACE_MS] past [nowServerMs]
     * - keeps only [lineIds] (empty = all) and the optional [filter]
     * - drops trains that don't call at the chosen destination ([serves], see [Network.matcher])
     * - merges duplicates: TfL sometimes lists one train under two lines (e.g. Metropolitan and
     *   Hammersmith & City at Barbican) with the same vehicle and platform a second apart
     * - sorts by expectedArrival
     */
    fun process(
        raw: List<ArrivalDto>,
        lineIds: Collection<String>,
        filter: PlatformFilter?,
        nowServerMs: Long? = null,
        serves: (ArrivalDto) -> Serves = { Serves.YES },
    ): List<Train> {
        val wanted = lineIds.toSet()
        val candidates = raw.mapNotNull { dto ->
            if (dto.timeToStation < 0) return@mapNotNull null
            val expected = parseInstantMs(dto.expectedArrival) ?: return@mapNotNull null
            if (nowServerMs != null && expected < nowServerMs - EXPIRED_GRACE_MS) return@mapNotNull null
            if (wanted.isNotEmpty() && dto.lineId !in wanted) return@mapNotNull null
            val platform = dto.platformName.orEmpty()
            if (filter != null && !filter.matches(platform)) return@mapNotNull null
            val calls = serves(dto)
            if (calls == Serves.NO) return@mapNotNull null
            Triple(dto, expected, calls == Serves.YES)
        }.sortedBy { it.second }

        val merged = mutableListOf<Train>()
        for ((dto, expected, certain) in candidates) {
            val vehicle = dto.vehicleId?.trim().orEmpty()
            val hasVehicle = vehicle.isNotEmpty() && vehicle.any { it != '0' }
            val platform = dto.platformName.orEmpty()
            val dupIndex = merged.indexOfFirst { t ->
                t.platformName == platform && if (hasVehicle) {
                    t.key.startsWith("v:$vehicle|") && abs(t.expectedArrivalMs - expected) <= DUPLICATE_WINDOW_MS
                } else {
                    t.expectedArrivalMs == expected && dto.lineId in t.lineIds
                }
            }
            if (dupIndex >= 0) {
                val existing = merged[dupIndex]
                merged[dupIndex] = existing.copy(
                    lineIds = (existing.lineIds + dto.lineId).distinct(),
                    destination = if (existing.destination == CHECK_FRONT) destinationOf(dto) else existing.destination,
                    towards = existing.towards ?: dto.towards,
                    certain = existing.certain || certain,
                )
                continue
            }
            merged += Train(
                key = if (hasVehicle) "v:$vehicle|$platform|$expected" else "p:${dto.lineId}|$platform|$expected",
                lineIds = listOf(dto.lineId),
                platformName = platform,
                destination = destinationOf(dto),
                towards = dto.towards,
                currentLocation = dto.currentLocation,
                expectedArrivalMs = expected,
                certain = certain,
            )
        }
        return merged.sortedWith(compareBy({ it.expectedArrivalMs }, { it.lineIds.first() }))
    }

    /** Newest prediction timestamp in the response, as server epoch millis. */
    fun newestTimestampMs(raw: List<ArrivalDto>): Long? =
        raw.mapNotNull { it.timestamp?.let(::parseInstantMs) }.maxOrNull()

    const val CHECK_FRONT = "Check front of train"

    private fun destinationOf(dto: ArrivalDto): String {
        val dest = dto.destinationName?.let(Lines::shortStationName)?.takeIf { it.isNotBlank() }
        val towards = dto.towards?.takeIf { it.isNotBlank() && !it.equals(CHECK_FRONT, ignoreCase = true) }
        return dest ?: towards ?: CHECK_FRONT
    }

    fun parseInstantMs(s: String): Long? = try {
        Instant.parse(s).toEpochMilli()
    } catch (e: Exception) {
        null
    }
}
