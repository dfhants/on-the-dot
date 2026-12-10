package com.tubetimes

import com.tubetimes.data.ArrivalDto
import com.tubetimes.data.TflParser
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.PlatformFilter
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
        assertEquals(ArrivalProcessor.CHECK_FRONT, v401.destination)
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
    fun dropsNegativeAndPastPredictions() {
        val raw = listOf(
            dto("1", "northern", -5, "2026-12-10T18:00:00Z"),
            dto("2", "northern", 30, "2026-12-10T18:00:30Z"),
            dto("3", "northern", 10, "2026-12-10T17:59:44Z"),
            dto("4", "northern", 0, "2026-12-10T17:59:46Z"),
        )
        val now = ArrivalProcessor.parseInstantMs("2026-12-10T18:00:00Z")!!
        val t = ArrivalProcessor.process(raw, listOf("northern"), null, nowServerMs = now)
        // 3 is 16 s past (dropped); 4 is 14 s past, within the grace period (kept as "Due").
        assertEquals(listOf("v:4|P1|${now - 14_000}", "v:2|P1|${now + 30_000}"), t.map { it.key })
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
