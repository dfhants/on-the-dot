package com.tubetimes

import com.tubetimes.data.TflParser
import com.tubetimes.domain.ArrivalProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures captured from the live TfL API on 2026-12-10. */
class ParsingTest {

    @Test
    fun parsesStockwellArrivals() {
        val a = TflParser.arrivals(Fixtures.read("arrivals_stockwell.json"))
        assertEquals(32, a.size)
        val first = a.minBy { it.expectedArrival }
        assertEquals("northern", first.lineId)
        assertEquals("030", first.vehicleId)
        assertEquals("Southbound - Platform 3", first.platformName)
        assertEquals("inbound", first.direction)
        assertEquals("Morden Underground Station", first.destinationName)
        assertEquals("Morden via Bank", first.towards)
        assertEquals("2026-12-10T18:09:12Z", first.expectedArrival)
        assertTrue(first.timeToStation >= 0)
        // Seven fractional digits in timestamp must parse.
        assertEquals(
            ArrivalProcessor.parseInstantMs("2026-12-10T18:09:09.448Z"),
            ArrivalProcessor.newestTimestampMs(a),
        )
    }

    @Test
    fun parsesBarbicanArrivalsWithMissingFields() {
        val a = TflParser.arrivals(Fixtures.read("arrivals_barbican.json"))
        assertEquals(28, a.size)
        // Some westbound predictions have no destinationName or direction.
        val noDest = a.filter { it.destinationName == null }
        assertEquals(8, noDest.size)
        assertTrue(noDest.all { it.direction == null && it.towards == "Check Front of Train" })
    }

    @Test
    fun parsesLineStatus() {
        val s = TflParser.lineStatus(Fixtures.read("line_status.json"))
        assertEquals(
            listOf("circle", "hammersmith-city", "metropolitan", "northern", "victoria"),
            s.map { it.id },
        )
        val hc = s.first { it.id == "hammersmith-city" }.lineStatuses.first()
        assertEquals(9, hc.statusSeverity)
        assertEquals("Minor Delays", hc.statusSeverityDescription)
        assertTrue(hc.reason!!.startsWith("Hammersmith and City Line: Minor delays"))
        val northern = s.first { it.id == "northern" }.lineStatuses.first()
        assertEquals(10, northern.statusSeverity)
        assertNull(northern.reason)
    }

    @Test
    fun searchConfirmsStationIds() {
        val stockwell = TflParser.search(Fixtures.read("search_stockwell.json"))
        assertEquals("940GZZLUSKW", stockwell.matches.single().id)
        assertEquals(51.472184, stockwell.matches.single().lat!!, 1e-9)
        val barbican = TflParser.search(Fixtures.read("search_barbican.json"))
        assertEquals("940GZZLUBBN", barbican.matches.single().id)
        assertEquals(-0.097993, barbican.matches.single().lon!!, 1e-9)
    }

    @Test
    fun stopPointGivesCoordinatesAndTubeLines() {
        val sp = TflParser.stopPoint(Fixtures.read("stoppoint_stockwell.json"))
        assertEquals("940GZZLUSKW", sp.naptanId)
        assertEquals(51.472184, sp.lat, 1e-9)
        assertEquals(-0.122644, sp.lon, 1e-9)
        val tube = sp.lineModeGroups.filter { it.modeName == "tube" }.flatMap { it.lineIdentifier }
        assertEquals(listOf("northern", "victoria"), tube)
    }
}
