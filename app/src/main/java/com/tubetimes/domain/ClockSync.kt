package com.tubetimes.domain

/**
 * Estimates server time from the HTTP Date header, anchored to the monotonic elapsed-time clock
 * so that changes to the phone's wall clock between polls do not disturb the countdown.
 *
 * The Date header has one-second resolution and is truncated, so each response only says that
 * the server's time at some instant between sending and receiving lay in [date, date + 1s).
 * That gives an interval for the offset K (serverEpochMs = elapsedMs + K):
 *
 *     date - receivedElapsed  <=  K  <  date + 1000 - sentElapsed
 *
 * Intersecting the intervals from recent responses narrows K well below one second. If they stop
 * overlapping (for example the server clock stepped) the older samples are discarded.
 *
 * TfL's CDN stamps Date when it serves the response, even for cache hits (checked against live
 * data: Date matched the local clock to within a second while Age was 59s), so Date is a good
 * reference for "now" even when the body is cached.
 */
class ClockSync(private val maxSamples: Int = 20) {

    private data class Interval(val lo: Long, val hi: Long)

    private val samples = ArrayDeque<Interval>()

    @Synchronized
    fun addSample(sentElapsedMs: Long, receivedElapsedMs: Long, serverDateMs: Long) {
        require(receivedElapsedMs >= sentElapsedMs) { "received before sent" }
        samples.addLast(Interval(serverDateMs - receivedElapsedMs, serverDateMs + 1000 - sentElapsedMs))
        while (samples.size > maxSamples) samples.removeFirst()
        // Drop the oldest samples until the set is consistent again.
        while (samples.size > 1 && intersect() == null) samples.removeFirst()
    }

    private fun intersect(): Interval? {
        val lo = samples.maxOf { it.lo }
        val hi = samples.minOf { it.hi }
        return if (lo <= hi) Interval(lo, hi) else null
    }

    /** Offset K such that serverEpochMs = elapsedMs + K, or null before the first response. */
    @Synchronized
    fun offsetMs(): Long? {
        if (samples.isEmpty()) return null
        val i = intersect() ?: return null
        return (i.lo + i.hi) / 2
    }

    /** Uncertainty of [offsetMs] (half the interval width). */
    @Synchronized
    fun uncertaintyMs(): Long? {
        if (samples.isEmpty()) return null
        val i = intersect() ?: return null
        return (i.hi - i.lo) / 2
    }

    /** Server time now, or [fallbackWallMs] (the phone's own clock) before the first response. */
    fun serverNowMs(elapsedMs: Long, fallbackWallMs: Long): Long =
        offsetMs()?.let { elapsedMs + it } ?: fallbackWallMs

    /** How far the phone's wall clock is ahead of the server (positive = phone fast). */
    fun phoneDriftMs(elapsedMs: Long, wallMs: Long): Long? = offsetMs()?.let { wallMs - (elapsedMs + it) }

    @Synchronized
    fun reset() = samples.clear()
}
