package com.onthedot.domain

import com.onthedot.data.ArrivalDto
import java.time.Instant
import kotlin.math.abs

object ArrivalProcessor {

    /** Predictions for the same vehicle and platform within this window are one train. */
    const val DUPLICATE_WINDOW_MS = 60_000L

    /** A train TfL stops listing with less than this to go has most likely arrived, not been cancelled. */
    const val VANISHED_WINDOW_MS = 60_000L

    /** Two trains can't use one platform this close together, so the live one replaces the remembered one. */
    const val SAME_TRAIN_MS = 59_000L

    /** Further apart than this, the same vehicle on the same platform is on another trip. */
    private const val SAME_VISIT_MS = 600_000L

    /**
     * Filters, de-duplicates and sorts raw predictions.
     *
     * - drops ones more than [keepMs] past [nowServerMs]. Until then a train counts below zero, as it may be at the platform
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
        keepMs: Long = 15_000L,
        serves: (ArrivalDto) -> Serves = { Serves.YES },
    ): List<Train> {
        val wanted = lineIds.toSet()
        val candidates = raw.mapNotNull { dto ->
            val expected = parseInstantMs(dto.expectedArrival) ?: return@mapNotNull null
            if (nowServerMs != null && expected < nowServerMs - keepMs) return@mapNotNull null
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
                    destination = if (existing.destination == CHECK_TRAIN) destinationOf(dto) else existing.destination,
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

    /**
     * [live] plus the trains from [previous] that TfL has stopped listing just before or after they were due. It often
     * drops a train before its countdown reaches zero, and sometimes lists it again later. They stay for as long as
     * a listed train would: [keepMs] past their time. Left out if [raw] still has the vehicle at that platform, or any train
     * there within [SAME_TRAIN_MS].
     */
    fun keepVanished(
        previous: List<Train>,
        live: List<Train>,
        raw: List<ArrivalDto>,
        lineIds: Collection<String>,
        nowServerMs: Long,
        keepMs: Long,
    ): List<Train> {
        val listed = raw.mapNotNull { dto -> parseInstantMs(dto.expectedArrival)?.let { Triple(dto.platformName.orEmpty(), dto.vehicleId?.trim().orEmpty(), it) } }
        val kept = previous.filter { t ->
            val left = t.expectedArrivalMs - nowServerMs
            !t.scheduled && left < VANISHED_WINDOW_MS && left >= -keepMs && t.lineIds.any { it in lineIds } &&
                listed.none { (platform, vehicle, expected) ->
                    val apart = abs(expected - t.expectedArrivalMs)
                    platform == t.platformName &&
                        (apart <= SAME_TRAIN_MS || (apart <= SAME_VISIT_MS && t.key.startsWith("v:$vehicle|")))
                }
        }
        return (live + kept).sortedBy { it.expectedArrivalMs }
    }

    /** Newest prediction timestamp in the response, as server epoch millis. */
    fun newestTimestampMs(raw: List<ArrivalDto>): Long? =
        raw.mapNotNull { it.timestamp?.let(::parseInstantMs) }.maxOrNull()

    /** Shown when TfL doesn't know where a train is going. Short enough for a card. */
    const val CHECK_TRAIN = "Check train"

    /** What TfL calls it. */
    private const val TFL_CHECK = "Check front of train"

    private fun destinationOf(dto: ArrivalDto): String {
        val dest = dto.destinationName?.let(Lines::shortStationName)?.takeIf { it.isNotBlank() }
        val towards = dto.towards?.takeIf { it.isNotBlank() && !it.equals(TFL_CHECK, ignoreCase = true) }
        return dest ?: towards ?: CHECK_TRAIN
    }

    fun parseInstantMs(s: String): Long? = try {
        Instant.parse(s).toEpochMilli()
    } catch (e: Exception) {
        null
    }
}
