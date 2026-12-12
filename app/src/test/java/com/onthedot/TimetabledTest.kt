package com.onthedot

import com.onthedot.data.ArrivalDto
import com.onthedot.data.TflParser
import com.onthedot.domain.Format
import com.onthedot.domain.LineStatus
import com.onthedot.domain.Network
import com.onthedot.domain.Timetable
import com.onthedot.domain.Timetabled
import com.onthedot.domain.Train
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.Instant

class TimetabledTest {
    private val net = Network.parse(File("src/main/assets/network.json").readText())
    private val victoria = Timetable.of(TflParser.timetable(Fixtures.read("timetable_stockwell_victoria.json")))
    private val stockwell = "940GZZLUSKW"
    private val euston = "940GZZLUEUS"

    private fun id(name: String) = net.stations.single { it.name == name }.id
    private fun ms(s: String) = Instant.parse(s).toEpochMilli()

    private fun after(last: String?, now: String, to: String = euston) =
        Timetabled.after(last?.let(::ms), victoria, "victoria", to, ms(now), 15_000) { net.station(it)?.name }

    private fun times(trains: List<Train>) = trains.map { Format.clockTimeShort(it.expectedArrivalMs) }

    @Test
    fun readsEveryKindOfDayName() {
        assertEquals(setOf(SATURDAY), Timetable.daysOf("Saturday (also Good Friday)"))
        assertEquals(setOf(SATURDAY), Timetable.daysOf("Saturdays and Public Holidays"))
        assertEquals(DayOfWeek.entries.filter { it <= THURSDAY }.toSet(), Timetable.daysOf("Monday - Thursday"))
        assertEquals(DayOfWeek.entries.filter { it <= FRIDAY }.toSet(), Timetable.daysOf("Monday - Friday"))
        assertEquals(setOf(MONDAY), Timetable.daysOf("Mondays"))
        assertEquals(setOf(FRIDAY), Timetable.daysOf("Friday"))
        assertEquals(setOf(SUNDAY), Timetable.daysOf("Sunday"))
    }

    @Test
    fun nightTubeBelongsToTheDayBefore() {
        // Early on Saturday 12 December. These six trains were seen running that night.
        val t = after(null, "2026-12-12T00:45:00Z")
        assertEquals(listOf("00:50", "00:59", "01:09"), times(t).take(3))
        assertTrue(t.all { it.scheduled && it.certain && it.destination == "Walthamstow Central" })
        // Friday morning has no Night Tube: the last one leaves at 00:30.
        assertEquals(listOf("00:24", "00:30"), times(after(null, "2026-12-11T00:20:00Z")).takeLast(2))
    }

    @Test
    fun fillsUpToFourWhenTrainsAreRare() {
        // 30 minutes holds three Night Tube trains. The notification shows four.
        assertEquals(4, after(null, "2026-12-12T00:45:00Z").size)
        assertTrue(after(null, "2026-12-12T13:00:00Z").size > 8)
    }

    @Test
    fun startsAfterTheLastLiveTrain() {
        // A live train at 00:58:30 is the 00:59, and one at 01:00:10 is too, only late.
        assertEquals("01:09", times(after("2026-12-12T00:58:30Z", "2026-12-12T00:57:00Z")).first())
        assertEquals("01:09", times(after("2026-12-12T01:00:10Z", "2026-12-12T00:57:00Z")).first())
        // One at 00:52 is the 00:50 running late.
        assertEquals("00:59", times(after("2026-12-12T00:52:00Z", "2026-12-12T00:51:00Z")).first())
    }

    @Test
    fun onlyTrainsThatGoYourWay() {
        assertTrue(after(null, "2026-12-12T00:45:00Z", to = id("Brixton")).isEmpty())
    }

    @Test
    fun summerTimeAndClockChanges() {
        // 05:40 in London is 04:40 UTC in summer. Both lists hold the same Monday trains.
        val winter = Timetabled.after(null, victoria, "victoria", euston, ms("2026-12-14T08:00:00Z"), 0) { it }
        val summer = Timetabled.after(null, victoria, "victoria", euston, ms("2026-07-13T07:00:00Z"), 0) { it }
        assertEquals(times(winter), times(summer))
    }

    @Test
    fun onlyNearTheStartOfALine() {
        assertEquals("outbound", net.nearStart("victoria", stockwell, euston))
        assertEquals("outbound", net.nearStart("victoria", id("Brixton"), euston))
        assertEquals("inbound", net.nearStart("metropolitan", id("Barbican"), id("King's Cross St. Pancras")))
        // Towards Brixton, and the Northern line at Stockwell, have plenty of live notice.
        assertNull(net.nearStart("victoria", stockwell, id("Brixton")))
        assertNull(net.nearStart("northern", stockwell, id("Moorgate")))
        assertNull(net.nearStart("circle", id("Barbican"), id("King's Cross St. Pancras")))
        // One stop from Mill Hill East, but most trains come from High Barnet.
        assertNull(net.nearStart("northern", id("Finchley Central"), euston))
    }

    @Test
    fun lastLiveTrainIsInTheSameDirection() {
        fun dto(direction: String?, end: String, expected: String, platform: String) = ArrivalDto(
            lineId = "victoria", direction = direction, destinationNaptanId = end, platformName = platform, expectedArrival = expected,
        )
        val raw = listOf(
            dto("outbound", id("Walthamstow Central"), "2026-12-12T01:00:00Z", "N"),
            // TfL left the direction out. It is the same platform, so it counts.
            dto(null, id("Seven Sisters"), "2026-12-12T01:05:00Z", "N"),
            dto("inbound", id("Brixton"), "2026-12-12T01:20:00Z", "S"),
        )
        assertEquals(ms("2026-12-12T01:05:00Z"), net.lastLiveMs("victoria", stockwell, "outbound", raw))
        assertNull(net.lastLiveMs("northern", stockwell, "outbound", raw))
    }

    @Test
    fun sameTimeLimitForEveryTrain() {
        val now = 1_000_000L
        fun train(key: String, seconds: Int, scheduled: Boolean) =
            Train(key, listOf("victoria"), "", "", null, null, now + seconds * 1000L, scheduled = scheduled)
        val trains = listOf(train("a", -16, false), train("b", -15, false), train("c", -16, true), train("d", -15, true), train("e", 60, true))
        fun shown(severity: Int, keepMs: Long = 15_000) =
            Timetabled.shown(trains, listOf(LineStatus("victoria", "Victoria", severity, "", null)), now, keepMs).map { it.key }
        assertEquals(listOf("b", "d", "e"), shown(LineStatus.GOOD_SERVICE))
        assertEquals(listOf("e"), shown(LineStatus.GOOD_SERVICE, keepMs = 0))
        // Severe delays: live only.
        assertEquals(listOf("b"), shown(6))
    }
}
