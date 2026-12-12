package com.onthedot.live

import android.view.View
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import com.onthedot.R
import com.onthedot.domain.Format
import com.onthedot.domain.Lines
import com.onthedot.domain.Train
import com.onthedot.domain.Verdict

/**
 * The live notification helps you pick which train to aim for. It shows the next four, all equal,
 * because the next one usually isn't the one to aim for. With location on, each has the pace it
 * needs, as a coloured icon: green for a stroll, amber for walking fast, red for running, and a grey
 * cross if even running isn't enough. The pace is a rough estimate that people learn to adjust for, so
 * no train is ever hidden. A small clock marks times that come from the timetable. A bar in the line's colour stands beside each.
 * Compared between ticks, so it is only re-posted when something visible changes: every second while
 * the screen is on, once a minute while it is off.
 *
 * Not an Android live update: those put the countdown in the status bar, but don't allow the line
 * colours next to the times.
 */
data class LiveNotificationText(val trip: String, val trains: List<Next>, val problem: Problem?, val dark: Boolean) {
    data class Next(val lineId: String, val due: String, val pace: Verdict?, val scheduled: Boolean = false, val overdue: Boolean = false)
    data class Problem(val text: String, val severe: Boolean)

    // The app's own colours for each theme.
    private val red get() = (if (dark) 0xFFF87171 else 0xFFB91C1C).toInt()
    private val amber get() = (if (dark) 0xFFFBBF24 else 0xFFB45309).toInt()
    private val green get() = (if (dark) 0xFF4ADE80 else 0xFF15803D).toInt()
    private val grey get() = (if (dark) 0xFFA8A3AD else 0xFF79747E).toInt()
    private val plain get() = (if (dark) 0xFFE6E1E5 else 0xFF1C1B1F).toInt()

    /** Plain versions, for watches and screen readers. */
    val title: String get() = if (trains.isEmpty()) "No trains" else trains.joinToString("   ") { it.due }
    val detail: String? get() = problem?.text

    fun views(packageName: String) = RemoteViews(packageName, R.layout.notification_trains).apply {
        CELLS.forEachIndexed { i, cell ->
            val train = trains.getOrNull(i)
            // Missing trains keep their column, unless there are none and the first cell says so.
            setViewVisibility(
                cell.group,
                if (train != null || i == 0) View.VISIBLE else if (trains.isEmpty()) View.GONE else View.INVISIBLE,
            )
            setViewVisibility(cell.bar, if (train != null) View.VISIBLE else View.GONE)
            setTextViewText(cell.time, train?.due ?: title)
            // A problem means the times can't be trusted, so neither can the pace.
            val pace = train?.pace?.takeIf { problem == null }
            setTextColor(cell.time, if (train?.overdue == true) red else plain)
            setViewVisibility(cell.clock, if (train?.scheduled == true) View.VISIBLE else View.GONE)
            setInt(cell.clock, "setColorFilter", grey)
            setViewVisibility(cell.pace, if (pace != null) View.VISIBLE else View.GONE)
            if (train != null) setInt(cell.bar, "setColorFilter", barColour(train.lineId))
            if (pace != null) {
                setImageViewResource(cell.pace, paceIcon(pace))
                setInt(cell.pace, "setColorFilter", paceColour(pace))
                setContentDescription(cell.pace, paceName(pace))
            }
        }
        setViewVisibility(R.id.problem, if (problem != null) View.VISIBLE else View.GONE)
        if (problem != null) {
            setTextViewText(R.id.problem, problem.text)
            setTextColor(R.id.problem, if (problem.severe) red else amber)
        }
    }

    /** The Northern line's black can't be seen on a dark notification, so it turns white there. */
    private fun barColour(lineId: String): Int =
        if (dark && lineId == "northern") 0xFFFFFFFF.toInt() else Lines.colour(lineId).toInt()

    private fun paceColour(pace: Verdict): Int = when (pace) {
        Verdict.STROLL -> green
        Verdict.WALK_FAST -> amber
        Verdict.RUN -> red
        Verdict.TOO_LATE -> grey
    }

    private fun paceName(pace: Verdict): String = when (pace) {
        Verdict.STROLL -> "Stroll"
        Verdict.WALK_FAST -> "Walk fast"
        Verdict.RUN -> "Run"
        Verdict.TOO_LATE -> "Too late"
    }

    @DrawableRes
    private fun paceIcon(pace: Verdict): Int = when (pace) {
        Verdict.STROLL -> R.drawable.ic_stroll
        Verdict.WALK_FAST -> R.drawable.ic_walk_fast
        Verdict.RUN -> R.drawable.ic_run
        Verdict.TOO_LATE -> R.drawable.ic_too_late
    }

    companion object {
        private class Cell(val group: Int, val bar: Int, val time: Int, val clock: Int, val pace: Int)

        private val CELLS = listOf(
            Cell(R.id.train0, R.id.bar0, R.id.time0, R.id.clock0, R.id.pace0),
            Cell(R.id.train1, R.id.bar1, R.id.time1, R.id.clock1, R.id.pace1),
            Cell(R.id.train2, R.id.bar2, R.id.time2, R.id.clock2, R.id.pace2),
            Cell(R.id.train3, R.id.bar3, R.id.time3, R.id.clock3, R.id.pace3),
        )

        /** [paces] has one verdict per train, if known. [seconds] false shows whole minutes. */
        fun of(
            trip: String,
            trains: List<Train>,
            serverNowMs: Long,
            paces: List<Verdict>?,
            problem: Problem?,
            dark: Boolean,
            seconds: Boolean,
        ) = LiveNotificationText(
            trip = trip,
            trains = trains.take(CELLS.size).mapIndexed { i, t ->
                val left = Math.floorDiv(t.expectedArrivalMs - serverNowMs, 1000L)
                Next(t.lineIds.first(), if (seconds) Format.countdown(left) else Format.coarseCountdown(left), paces?.get(i), t.scheduled, left < 0)
            },
            problem = problem,
            dark = dark,
        )
    }
}
