package com.tubetimes.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object Format {
    private val london: ZoneId = ZoneId.of("Europe/London")
    private val hhmmss: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(london)
    private val hhmm: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm").withZone(london)

    /** In-app countdown: "Due" at or below zero, otherwise "m:ss". */
    fun appCountdown(secondsLeft: Long): String {
        if (secondsLeft <= 0) return "Due"
        return "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
    }

    /** Notification minutes: "Due" under 60 seconds, otherwise whole minutes (rounded down). */
    fun notificationMinutes(secondsLeft: Long): String =
        if (secondsLeft < 60) "Due" else (secondsLeft / 60).toString()

    /** "2, 6, 9 min", "Due, 6, 9 min" or "Due". */
    fun minutesList(secondsLeft: List<Long>): String {
        if (secondsLeft.isEmpty()) return "No trains"
        val parts = secondsLeft.map(::notificationMinutes)
        val joined = parts.joinToString(", ")
        return if (parts.last() == "Due") joined else "$joined min"
    }

    /** Duration such as "1:05" or "12:30" for walking times. */
    fun duration(seconds: Double): String {
        val s = seconds.toLong().coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun distance(metres: Double): String =
        if (metres < 1000) "${metres.toInt()} m" else "%.1f km".format(metres / 1000)

    fun clockTime(epochMs: Long): String = hhmmss.format(Instant.ofEpochMilli(epochMs))
    fun clockTimeShort(epochMs: Long): String = hhmm.format(Instant.ofEpochMilli(epochMs))

    /** "Northern", "Northern & Victoria", "Circle, H&C & Metropolitan" style label. */
    fun linesLabel(lineIds: List<String>): String {
        val names = lineIds.map(Lines::name)
        return when (names.size) {
            0 -> "All lines"
            1 -> names[0]
            else -> names.dropLast(1).joinToString(", ") + " & " + names.last()
        }
    }

    /**
     * Notification title, e.g. "Stockwell, Northern northbound: 2, 6, 9 min".
     * Any line not on Good Service is appended, e.g. " · Northern: Minor Delays".
     */
    fun notificationText(
        preset: Preset,
        secondsLeft: List<Long>,
        statuses: List<LineStatus>,
    ): String {
        val head = buildString {
            append(Lines.shortStationName(preset.stationName))
            append(", ")
            append(linesLabel(preset.effectiveLineIds))
            preset.filter?.let { append(' ').append(it.label()) }
            append(": ")
            append(minutesList(secondsLeft))
        }
        val disrupted = statuses.filter { !it.isGoodService && it.lineId in preset.effectiveLineIds }
        if (disrupted.isEmpty()) return head
        val status = disrupted.joinToString("; ") { "${it.lineName}: ${it.description}" }
        return "$head · $status"
    }

    /** The walk verdict line for the notification, e.g. "Walk fast for the 6 min train". */
    fun verdictText(verdict: Verdict, secondsLeft: Long): String {
        val train = if (secondsLeft < 60) "the train that's due" else "the ${secondsLeft / 60} min train"
        return when (verdict) {
            Verdict.STROLL -> "Stroll: you'll make $train"
            Verdict.WALK_FAST -> "Walk fast for $train"
            Verdict.RUN_OR_WAIT -> "Run for $train or wait for the next"
            Verdict.MISSED -> "You'll miss $train"
        }
    }
}
