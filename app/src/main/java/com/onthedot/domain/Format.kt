package com.onthedot.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Format {
    private val london: ZoneId = ZoneId.of("Europe/London")
    private val hhmmss: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(london)
    private val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(london)

    /** Countdown to a train, "3:48", then "-0:05" once its expected time has passed. */
    fun countdown(secondsLeft: Long): String {
        val s = Math.abs(secondsLeft)
        return "%s%d:%02d".format(if (secondsLeft < 0) "-" else "", s / 60, s % 60)
    }

    /** Whole minutes, "3 min", for when the screen is off and seconds would freeze. */
    fun coarseCountdown(secondsLeft: Long): String =
        if (secondsLeft < 60) "<1 min" else "${secondsLeft / 60} min"

    /** Duration such as "1:05" or "12:30" for walking times. */
    fun duration(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun distance(metres: Double): String =
        if (metres < 1000) "${metres.toInt()} m" else "%.1f km".format(metres / 1000)

    fun clockTime(epochMs: Long): String = hhmmss.format(Instant.ofEpochMilli(epochMs))
    fun clockTimeShort(epochMs: Long): String = hhmm.format(Instant.ofEpochMilli(epochMs))

    /** Leaves out "(Dist&Picc Line)" and the like. */
    fun stationName(name: String): String = Lines.shortStationName(name).substringBefore(" (")

    /** "Stockwell → Moorgate", plus any platform filter. */
    fun tripLabel(p: Preset): String = buildString {
        append(stationName(p.stationName)).append(" → ").append(stationName(p.destinationName))
        p.filter?.let { append(" · ").append(it.label()) }
    }
}
