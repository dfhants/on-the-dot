package com.onthedot.domain

import com.onthedot.data.TimetableResponseDto
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Every train leaving one station on one line in one direction, by the day its service starts on. */
class Timetable(private val days: Map<DayOfWeek, List<Departure>>) {
    /** [minutes] after midnight, past 24 hours for the early morning after. [stops] are the ones still to come. */
    data class Departure(val minutes: Int, val stops: List<String>)

    /** Departures calling at [to] in a time range, as epoch millis, soonest first. */
    fun between(to: String, fromMs: Long, untilMs: Long): List<Pair<Long, Departure>> {
        val today = Instant.ofEpochMilli(fromMs).atZone(LONDON).toLocalDate()
        return listOf(today.minusDays(1), today, today.plusDays(1)).flatMap { date ->
            val start = midnightMs(date)
            days[date.dayOfWeek].orEmpty().filter { to in it.stops }.map { start + it.minutes * 60_000L to it }
        }.filter { it.first in fromMs..untilMs }.distinctBy { it.first }.sortedBy { it.first }
    }

    companion object {
        private val LONDON: ZoneId = ZoneId.of("Europe/London")

        /** Counted back from noon, as timetables are, so it holds when the clocks change. */
        private fun midnightMs(date: LocalDate): Long =
            date.atTime(LocalTime.NOON).atZone(LONDON).toInstant().toEpochMilli() - 12 * 3_600_000L

        fun of(dto: TimetableResponseDto): Timetable {
            val days = mutableMapOf<DayOfWeek, MutableList<Departure>>()
            dto.timetable?.routes.orEmpty().forEach { route ->
                val stops = route.stationIntervals.associate { i -> i.id to i.intervals.map { it.stopId } }
                route.schedules.forEach { schedule ->
                    val departures = schedule.knownJourneys.mapNotNull { j ->
                        val hour = j.hour.toIntOrNull() ?: return@mapNotNull null
                        val minute = j.minute.toIntOrNull() ?: return@mapNotNull null
                        Departure(hour * 60 + minute, stops[j.intervalId.toString()] ?: return@mapNotNull null)
                    }
                    daysOf(schedule.name).forEach { days.getOrPut(it) { mutableListOf() } += departures }
                }
            }
            return Timetable(days)
        }

        /** "Monday - Thursday", "Saturday (also Good Friday)", "Saturdays and Public Holidays", "Mondays". */
        fun daysOf(name: String): Set<DayOfWeek> {
            val main = name.substringBefore("(").lowercase()
            val named = DayOfWeek.entries.filter { it.name.lowercase() in main }
            val range = named.size == 2 && (" - " in main || " to " in main)
            return if (range) DayOfWeek.entries.filter { it in named[0]..named[1] }.toSet() else named.toSet()
        }
    }
}

/**
 * Fills in for live predictions near the start of a line, from the timetable. TfL only predicts a train once
 * it is about to leave its first station, so the live notice a few stops along is just the minutes it takes to get
 * there, and none at all at the first station.
 */
object Timetabled {
    /** Stops after the first one that still count as near the start. Further along, live notice is long enough. */
    const val NEAR_START_STOPS = 3

    /** How far ahead to look, further if that isn't [FILL] trains. Live predictions also reach about this far. */
    private const val AHEAD_MS = 30 * 60_000L
    private const val MAX_AHEAD_MS = 60 * 60_000L

    /** As many as the live notification shows. */
    private const val FILL = 4

    /**
     * Timetabled trains to [to] after [lastLiveMs], the last one TfL predicts on this line in this direction. Trains
     * can't overtake, so ones due before that have either run or been cancelled.
     */
    fun after(
        lastLiveMs: Long?,
        timetable: Timetable,
        lineId: String,
        to: String,
        nowServerMs: Long,
        keepMs: Long,
        stationName: (String) -> String?,
    ): List<Train> {
        val start = maxOf(nowServerMs - keepMs, (lastLiveMs ?: Long.MIN_VALUE / 2) + ArrivalProcessor.SAME_TRAIN_MS + 1)
        return timetable.between(to, start, nowServerMs + MAX_AHEAD_MS)
            .filterIndexed { i, (at, _) -> i < FILL || at <= nowServerMs + AHEAD_MS }
            .map { (at, departure) ->
                Train(
                    key = "s:$lineId|$at",
                    lineIds = listOf(lineId),
                    platformName = "",
                    destination = departure.stops.last().let { stationName(it) ?: "" }.let(Lines::shortStationName),
                    towards = null,
                    currentLocation = null,
                    expectedArrivalMs = at,
                    scheduled = true,
                )
            }
    }

    /**
     * What to show right now: every train until [keepMs] after its time, wherever it came from. Timetabled trains
     * go while their line has severe delays or isn't running, as they can't be relied on then.
     */
    fun shown(trains: List<Train>, statuses: Collection<LineStatus>, nowServerMs: Long, keepMs: Long): List<Train> {
        val unreliable = statuses.filter { it.isSevere }.map { it.lineId }
        return trains.filter { t ->
            t.expectedArrivalMs - nowServerMs >= -keepMs && !(t.scheduled && t.lineIds.any { it in unreliable })
        }
    }
}
