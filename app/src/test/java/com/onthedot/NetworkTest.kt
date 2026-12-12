package com.onthedot

import com.onthedot.data.ArrivalDto
import com.onthedot.data.TflParser
import com.onthedot.domain.ArrivalProcessor
import com.onthedot.domain.Format
import com.onthedot.domain.LatLon
import com.onthedot.domain.Network
import com.onthedot.domain.PlatformFilter
import com.onthedot.domain.Serves
import com.onthedot.domain.Trips
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Runs against the bundled network.json, so it also checks that file. */
class NetworkTest {
    private val net = Network.parse(File("src/main/assets/network.json").readText())
    private fun id(name: String) = net.stations.single { it.name == name }.id
    private val stockwell = id("Stockwell")
    private val barbican = id("Barbican")

    private fun serves(
        from: String, to: String, line: String, direction: String?, end: String?, towards: String? = null,
        others: List<ArrivalDto> = emptyList(),
    ): Serves {
        val dto = ArrivalDto(
            lineId = line, direction = direction, platformName = "P", destinationNaptanId = end?.let(::id),
            towards = towards, expectedArrival = "2026-12-11T20:00:00Z",
        )
        return net.matcher(id(from), id(to), others + dto)(dto)
    }

    @Test
    fun everyStopHasAStation() {
        val ids = net.stations.map { it.id }.toSet()
        assertTrue(net.routes.all { r -> r.stops.all { it in ids } })
        listOf(SampleTrips.stockwell, SampleTrips.barbican).forEach {
            assertEquals(it.lineIds.toSet(), net.directLines(it.stationId, it.destinationId).toSet())
            assertEquals(it.stationLineIds.toSet(), net.linesAt(it.stationId).toSet())
        }
    }

    @Test
    fun destinationsAreDirectOnly() {
        val names = net.destinationsFrom(stockwell).map { it.name }
        assertTrue(names.containsAll(listOf("Walthamstow Central", "Brixton", "Morden", "Waterloo", "Moorgate")))
        assertFalse("Barbican" in names)
        assertFalse("Stockwell" in names)
        assertEquals(listOf("victoria"), net.directLines(stockwell, id("Walthamstow Central")))
        assertEquals(setOf("northern", "victoria"), net.directLines(stockwell, id("Euston")).toSet())
    }

    @Test
    fun shortWorkingsOnlyServeStopsBeforeTheyEnd() {
        assertEquals(Serves.YES, serves("Stockwell", "Walthamstow Central", "victoria", "outbound", "Walthamstow Central"))
        assertEquals(Serves.YES, serves("Stockwell", "Seven Sisters", "victoria", "outbound", "Seven Sisters"))
        assertEquals(Serves.NO, serves("Stockwell", "Walthamstow Central", "victoria", "outbound", "Seven Sisters"))
        assertEquals(Serves.NO, serves("Stockwell", "Walthamstow Central", "victoria", "inbound", "Brixton"))
        assertEquals(Serves.NO, serves("Stockwell", "Walthamstow Central", "victoria", "outbound", "Stockwell"))
    }

    @Test
    fun northernBranchesAndVia() {
        assertEquals(Serves.YES, serves("Stockwell", "Moorgate", "northern", "outbound", "Edgware", "Edgware via Bank"))
        assertEquals(Serves.NO, serves("Stockwell", "Waterloo", "northern", "outbound", "Edgware", "Edgware via Bank"))
        assertEquals(Serves.YES, serves("Stockwell", "Waterloo", "northern", "outbound", "Edgware", "Edgware via CX"))
        assertEquals(Serves.UNKNOWN, serves("Stockwell", "Waterloo", "northern", "outbound", "Edgware", "Edgware"))
        assertEquals(Serves.NO, serves("Stockwell", "High Barnet", "northern", "outbound", "Edgware", "Edgware via Bank"))
    }

    @Test
    fun circleLinePassesEdgwareRoadTwice() {
        val edgwareRoad = "Edgware Road (Circle Line)"
        // Eastbound from Barbican goes the long way round and never reaches Baker Street.
        assertEquals(Serves.NO, serves("Barbican", "Baker Street", "circle", "outbound", edgwareRoad))
        assertEquals(Serves.YES, serves("Barbican", "Victoria", "circle", "outbound", edgwareRoad))
        assertEquals(Serves.YES, serves("Barbican", "Baker Street", "circle", "inbound", "Hammersmith (H&C Line)"))
    }

    @Test
    fun heathrowLoopIsOneWay() {
        assertEquals(Serves.YES, serves("Heathrow Terminal 4", "Heathrow Terminals 2 & 3", "piccadilly", "outbound", "Cockfosters"))
        assertEquals(Serves.NO, serves("Hatton Cross", "Heathrow Terminals 2 & 3", "piccadilly", "inbound", "Heathrow Terminal 4"))
    }

    @Test
    fun unknownTrainsTakeDirectionFromTheirPlatform() {
        fun other(direction: String) = ArrivalDto(
            lineId = "metropolitan", direction = direction, platformName = "P", expectedArrival = "2026-12-11T20:00:00Z",
        )
        val front = "Check Front of Train"
        assertEquals(Serves.UNKNOWN, serves("Barbican", "Uxbridge", "metropolitan", null, null, front, listOf(other("inbound"))))
        assertEquals(Serves.NO, serves("Barbican", "Uxbridge", "metropolitan", null, null, front, listOf(other("outbound"))))
        assertEquals(Serves.UNKNOWN, serves("Barbican", "Uxbridge", "metropolitan", null, null, front))
    }

    @Test
    fun filtersRecordedArrivals() {
        val raw = TflParser.arrivals(Fixtures.read("arrivals_stockwell.json"))
        val to = id("Moorgate")
        val trains = ArrivalProcessor.process(raw, listOf("northern"), null, serves = net.matcher(stockwell, to, raw))
        assertTrue(trains.isNotEmpty())
        assertTrue(trains.all { it.platformName.startsWith("Northbound") && it.certain })

        val bar = TflParser.arrivals(Fixtures.read("arrivals_barbican.json"))
        val west = ArrivalProcessor.process(bar, emptyList(), null, serves = net.matcher(barbican, id("Uxbridge"), bar))
        assertTrue(west.isNotEmpty())
        assertTrue(west.all { it.platformName.startsWith("Westbound") })
        assertTrue(west.filter { it.destination == ArrivalProcessor.CHECK_FRONT }.none { it.certain })
    }

    @Test
    fun tripsReuseSavedOnesAndRejectIndirectPairs() {
        assertNull(Trips.of(net, emptyList(), stockwell, barbican))
        // Adding a favourite again must not wipe the platform chosen for it.
        val edited = Trips.of(net, emptyList(), stockwell, id("Brixton"))!!
            .copy(filter = PlatformFilter(PlatformFilter.Kind.PLATFORM, "Southbound - Platform 4"))
        assertEquals(edited, Trips.of(net, listOf(edited), stockwell, id("Brixton")))
        val saved = listOf(SampleTrips.stockwell.copy(allowanceSeconds = 200))
        val t = Trips.of(net, saved, stockwell, id("Walthamstow Central"))!!
        assertEquals(listOf("victoria"), t.lineIds)
        assertEquals(200, t.allowanceSeconds)
        assertEquals("Stockwell → Walthamstow Central", Format.tripLabel(t))
    }

    @Test
    fun favouritesAreOrderedByNearestFrom() {
        val a = SampleTrips.stockwell
        val b = SampleTrips.barbican
        val a2 = a.copy(id = "second")
        val saved = listOf(a, b, a2)
        assertEquals(saved, Trips.nearestFirst(saved, null))
        assertEquals(listOf(b, a, a2), Trips.nearestFirst(saved, LatLon(b.lat, b.lon)))
        assertEquals(listOf(a, a2, b), Trips.nearestFirst(saved, LatLon(a.lat, a.lon)))
    }

    @Test
    fun tripsKeepOnlyTheChosenLines() {
        val euston = id("Euston")
        val all = Trips.of(net, emptyList(), stockwell, euston)!!
        assertEquals(setOf("northern", "victoria"), all.lineIds.toSet())
        val one = Trips.of(net, listOf(all), stockwell, euston, listOf("victoria"))!!
        assertEquals(listOf("victoria"), one.lineIds)
        assertEquals(all.id, one.id)
        // Turning a line back on works too, and a line that doesn't run there is ignored.
        assertEquals(all, Trips.of(net, listOf(one), stockwell, euston, all.lineIds))
        assertEquals(all.lineIds, Trips.of(net, emptyList(), stockwell, euston, listOf("central"))!!.lineIds)
    }
}
