package com.onthedot

import com.onthedot.data.ArrivalDto
import com.onthedot.data.TflParser
import com.onthedot.domain.ArrivalProcessor
import com.onthedot.domain.PlatformFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalProcessorTest {
    private val stockwell = TflParser.arrivals(Fixtures.read("arrivals_stockwell.json"))
    private val barbican = TflParser.arrivals(Fixtures.read("arrivals_barbican.json"))

    @Test
    fun sortsByExpectedArrival() {
        val t = ArrivalProcessor.process(stockwell, listOf("northern", "victoria"), null)
        assertEquals(32, t.size)
        assertEquals(t.map { it.expectedArrivalMs }.sorted(), t.map { it.expectedArrivalMs })
        assertEquals("Morden", t.first().destination)
    }

    @Test
    fun filtersByLineAndDirection() {
        val t = ArrivalProcessor.process(
            stockwell, listOf("northern"), PlatformFilter(PlatformFilter.Kind.DIRECTION, "Northbound"),
        )
        assertEquals(8, t.size)
        assertTrue(t.all { it.lineIds == listOf("northern") && it.platformName.startsWith("Northbound") })
    }

    @Test
    fun filtersByExactPlatform() {
        val t = ArrivalProcessor.process(
            stockwell, emptyList(), PlatformFilter(PlatformFilter.Kind.PLATFORM, "Southbound - Platform 4"),
        )
        assertTrue(t.isNotEmpty())
        assertTrue(t.all { it.lineIds == listOf("victoria") })
    }

    @Test
    fun mergesTrainListedUnderTwoLines() {
        // Live data: vehicles 401, 412, 413 and 474 appear on Westbound Platform 2 under both
        // hammersmith-city and metropolitan, one second apart.
        val t = ArrivalProcessor.process(barbican, listOf("circle", "hammersmith-city", "metropolitan"), null)
        assertEquals(24, t.size)
        val v401 = t.single { it.key.startsWith("v:401|Westbound") }
        assertEquals(setOf("hammersmith-city", "metropolitan"), v401.lineIds.toSet())
        assertEquals(ArrivalProcessor.CHECK_TRAIN, v401.destination)
        // Same vehicle on the other platform (a different trip) is kept separately.
        assertTrue(t.any { it.key.startsWith("v:401|Eastbound") })
    }

    @Test
    fun keepsDuplicateWhenOnlyOneLineWanted() {
        val t = ArrivalProcessor.process(barbican, listOf("metropolitan"), null)
        assertTrue(t.all { it.lineIds == listOf("metropolitan") })
        assertEquals(1, t.count { it.key.startsWith("v:401|Westbound") })
    }

    @Test
    fun keepsTrainsForAWhileAfterTheirTime() {
        val raw = listOf(
            dto("1", "northern", -5, "2026-12-10T18:00:00Z"),
            dto("2", "northern", 30, "2026-12-10T18:00:30Z"),
            dto("3", "northern", 10, "2026-12-10T17:59:44Z"),
            dto("4", "northern", 0, "2026-12-10T17:59:46Z"),
        )
        val now = ArrivalProcessor.parseInstantMs("2026-12-10T18:00:00Z")!!
        val t = ArrivalProcessor.process(raw, listOf("northern"), null, nowServerMs = now)
        // 3 is 16 s past (dropped); 4 is 14 s past (kept as "-0:14"). Only the expected time counts, not timeToStation.
        assertEquals(listOf("v:4|P1|${now - 14_000}", "v:1|P1|$now", "v:2|P1|${now + 30_000}"), t.map { it.key })
        val all = ArrivalProcessor.process(raw, listOf("northern"), null, nowServerMs = now, keepMs = 30_000)
        assertEquals(4, all.size)
        assertEquals(2, ArrivalProcessor.process(raw, listOf("northern"), null, nowServerMs = now, keepMs = 0).size)
    }

    private val now = ArrivalProcessor.parseInstantMs("2026-12-10T18:00:00Z")!!
    private fun at(seconds: Int) = java.time.Instant.ofEpochMilli(now + seconds * 1000L).toString()

    /** What is left of [before], once TfL's next response is [after]. */
    private fun kept(before: List<ArrivalDto>, after: List<ArrivalDto>, keepMs: Long = 15_000, lines: List<String> = listOf("victoria")): List<String> {
        val previous = ArrivalProcessor.process(before, emptyList(), null)
        val live = ArrivalProcessor.process(after, lines, null, now, keepMs)
        return ArrivalProcessor.keepVanished(previous, live, after, lines, now, keepMs).map { it.key.substringAfter("v:").substringBefore("|") }
    }

    @Test
    fun keepsTrainsTflDropsAroundTheirTime() {
        // Dropped with 40 s to go, 10 s after, 20 s after, and 2 minutes ahead (more likely cancelled).
        val before = listOf(dto("1", "victoria", 0, at(40)), dto("2", "victoria", 0, at(-10)), dto("3", "victoria", 0, at(-20)), dto("4", "victoria", 0, at(120)))
        assertEquals(listOf("2", "1"), kept(before, emptyList()))
        assertEquals(listOf("3", "2", "1"), kept(before, emptyList(), keepMs = 30_000))
        assertEquals(listOf("1"), kept(before, emptyList(), keepMs = 0))
        // Not for a line that has since been turned off.
        assertEquals(emptyList<String>(), kept(before, emptyList(), lines = listOf("northern")))
    }

    @Test
    fun liveTrainReplacesRememberedOne() {
        val before = listOf(dto("1", "victoria", 0, at(20)))
        // Same vehicle, now later.
        assertEquals(listOf("1"), kept(before, listOf(dto("1", "victoria", 0, at(200)))))
        // Another number within 59 s either way is the same train. 60 s apart is another one.
        assertEquals(listOf("9"), kept(before, listOf(dto("9", "victoria", 0, at(79)))))
        assertEquals(listOf("9"), kept(before, listOf(dto("9", "victoria", 0, at(-10)))))
        assertEquals(listOf("1", "9"), kept(before, listOf(dto("9", "victoria", 0, at(80)))))
        // Other platforms don't matter, such as the same train coming back from the terminus.
        assertEquals(listOf("1"), kept(before, listOf(dto("1", "victoria", 0, at(25)).copy(platformName = "P2", lineId = "x"))))
    }

    @Test
    fun dropsExactDuplicates() {
        val a = dto("7", "victoria", 60, "2026-12-10T18:01:00Z")
        val t = ArrivalProcessor.process(listOf(a, a.copy(id = "other"), a), listOf("victoria"), null)
        assertEquals(1, t.size)
    }

    @Test
    fun vehicleZeroIsNotTreatedAsOneVehicle() {
        val a = dto("000", "victoria", 60, "2026-12-10T18:01:00Z")
        val b = dto("000", "victoria", 90, "2026-12-10T18:01:30Z")
        assertEquals(2, ArrivalProcessor.process(listOf(a, b), listOf("victoria"), null).size)
    }

    @Test
    fun ignoresUnparseableTimes() {
        val t = ArrivalProcessor.process(listOf(dto("1", "victoria", 60, "not a time")), emptyList(), null)
        assertTrue(t.isEmpty())
    }

    private fun dto(vehicle: String, line: String, tts: Int, expected: String) = ArrivalDto(
        id = "id$vehicle", vehicleId = vehicle, lineId = line, platformName = "P1",
        destinationName = "Somewhere Underground Station", timeToStation = tts, expectedArrival = expected,
    )
}
