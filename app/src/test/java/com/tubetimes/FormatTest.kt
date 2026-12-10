package com.tubetimes

import com.tubetimes.domain.Format
import com.tubetimes.domain.LineStatus
import com.tubetimes.domain.PlatformFilter
import com.tubetimes.domain.Seeds
import com.tubetimes.domain.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    @Test
    fun appCountdownShowsMinutesAndSeconds() {
        assertEquals("Due", Format.appCountdown(0))
        assertEquals("Due", Format.appCountdown(-3))
        assertEquals("0:01", Format.appCountdown(1))
        assertEquals("0:59", Format.appCountdown(59))
        assertEquals("1:00", Format.appCountdown(60))
        assertEquals("12:05", Format.appCountdown(725))
    }

    @Test
    fun notificationUsesWholeMinutesAndDueUnderSixty() {
        assertEquals("Due", Format.notificationMinutes(0))
        assertEquals("Due", Format.notificationMinutes(59))
        assertEquals("1", Format.notificationMinutes(60))
        assertEquals("1", Format.notificationMinutes(119))
        assertEquals("2", Format.notificationMinutes(120))
    }

    @Test
    fun notificationTextMatchesSpecExample() {
        val preset = Seeds.stockwell.copy(
            lineIds = listOf("northern"),
            filter = PlatformFilter(PlatformFilter.Kind.DIRECTION, "Northbound"),
        )
        val good = LineStatus("northern", "Northern", 10, "Good Service", null)
        assertEquals(
            "Stockwell, Northern northbound: 2, 6, 9 min",
            Format.notificationText(preset, listOf(150, 370, 545), listOf(good)),
        )
        assertEquals(
            "Stockwell, Northern northbound: Due, 6 min",
            Format.notificationText(preset, listOf(30, 370), listOf(good)),
        )
    }

    @Test
    fun notificationAddsStatusWhenNotGoodService() {
        val statuses = listOf(
            LineStatus("circle", "Circle", 10, "Good Service", null),
            LineStatus("hammersmith-city", "Hammersmith & City", 9, "Minor Delays", "reason"),
        )
        assertEquals(
            "Barbican, Circle, Hammersmith & City & Metropolitan: 3 min · Hammersmith & City: Minor Delays",
            Format.notificationText(Seeds.barbican, listOf(200), statuses),
        )
    }

    @Test
    fun ignoresStatusOfLinesOutsideThePreset() {
        val preset = Seeds.stockwell.copy(lineIds = listOf("victoria"))
        val statuses = listOf(LineStatus("northern", "Northern", 6, "Severe Delays", null))
        assertEquals("Stockwell, Victoria: No trains", Format.notificationText(preset, emptyList(), statuses))
    }

    @Test
    fun verdictText() {
        assertEquals("Walk fast for the 6 min train", Format.verdictText(Verdict.WALK_FAST, 370))
        assertEquals("Stroll: you'll make the train that's due", Format.verdictText(Verdict.STROLL, 40))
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
    fun worstSeverity() {
        assertEquals(null, LineStatus.worst(emptyList()))
        assertEquals(10, LineStatus.worst(listOf(10)))
        assertEquals(9, LineStatus.worst(listOf(10, 9)))
        assertEquals(6, LineStatus.worst(listOf(9, 6, 20)))
        assertEquals(20, LineStatus.worst(listOf(10, 20)))
        assertEquals(18, LineStatus.worst(listOf(18, 10)))
    }
}
