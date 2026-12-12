package com.onthedot

import com.onthedot.domain.Format
import com.onthedot.domain.LineStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun countdownShowsSecondsAndGoesNegative() {
        assertEquals("-0:03", Format.countdown(-3))
        assertEquals("-1:05", Format.countdown(-65))
        assertEquals("0:00", Format.countdown(0))
        assertEquals("0:01", Format.countdown(1))
        assertEquals("0:59", Format.countdown(59))
        assertEquals("1:00", Format.countdown(60))
        assertEquals("12:05", Format.countdown(725))
    }

    @Test
    fun coarseCountdownIsWholeMinutes() {
        assertEquals("<1 min", Format.coarseCountdown(59))
        assertEquals("1 min", Format.coarseCountdown(119))
        assertEquals("2 min", Format.coarseCountdown(120))
    }

    @Test
    fun tripLabel() {
        assertEquals("Stockwell → Moorgate", Format.tripLabel(SampleTrips.stockwell))
        val long = SampleTrips.stockwell.copy(destinationName = "Hammersmith (Dist&Picc Line)")
        assertEquals("Stockwell → Hammersmith", Format.tripLabel(long))
    }

    @Test
    fun clockTimeIs24HourLondon() {
        // 18:09:12 UTC in December is 18:09:12 in London; 13:05 UTC in July is 14:05 BST.
        assertEquals("18:09:12", Format.clockTime(java.time.Instant.parse("2026-12-10T18:09:12Z").toEpochMilli()))
        assertEquals("14:05", Format.clockTimeShort(java.time.Instant.parse("2026-07-01T13:05:00Z").toEpochMilli()))
    }
}

class LineStatusTest {
    @Test
    fun shortLabelAndSeverity() {
        fun status(severity: Int, text: String) = LineStatus("victoria", "Victoria", severity, text, null)
        val severe = status(6, "Severe Delays")
        assertEquals("Severe" to true, severe.shortDescription to severe.isSevere)
        val minor = status(9, "Minor Delays")
        assertEquals("Minor" to false, minor.shortDescription to minor.isSevere)
        val closed = status(20, "Service Closed")
        assertEquals("Closed" to true, closed.shortDescription to closed.isSevere)
        val part = status(3, "Part Suspended")
        assertEquals("Part Suspended" to true, part.shortDescription to part.isSevere)
    }

    @Test
    fun worstSeverity() {
        assertEquals(null, LineStatus.worst(emptyList()))
        assertEquals(10, LineStatus.worst(listOf(10)))
        assertEquals(9, LineStatus.worst(listOf(10, 9)))
        assertEquals(6, LineStatus.worst(listOf(9, 6, 20)))
        assertEquals(20, LineStatus.worst(listOf(10, 20)))
        assertEquals(18, LineStatus.worst(listOf(18, 10)))
    }
}
