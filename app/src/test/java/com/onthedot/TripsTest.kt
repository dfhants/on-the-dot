package com.onthedot

import com.onthedot.domain.LatLon
import com.onthedot.domain.Network
import com.onthedot.domain.Preset
import com.onthedot.domain.Trips
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class TripsTest {
    private val net = Network.parse(File("src/main/assets/network.json").readText())
    private val trip = SampleTrips.stockwell.copy(allowanceSeconds = 120)
    private val atFrom = LatLon(trip.lat, trip.lon)
    private val atTo = net.station(trip.destinationId)!!.let { LatLon(it.lat, it.lon) }

    private fun facing(t: Preset, at: LatLon, saved: List<Preset> = listOf(t)) = Trips.facingYou(net, t, saved, at)
    private fun ends(t: Preset) = t.stationName to t.destinationName

    @Test
    fun turnsRoundAtTheOtherEndAndBack() {
        assertEquals("Stockwell" to "Moorgate", ends(facing(trip, atFrom)))
        val back = facing(trip, atTo)
        assertEquals("Moorgate" to "Stockwell", ends(back))
        assertEquals(listOf("northern"), back.lineIds)
        val again = facing(back, atFrom)
        assertEquals("Stockwell" to "Moorgate", ends(again))
        assertEquals(120, again.allowanceSeconds)
        // Settled, so nothing more to save.
        assertEquals(again, facing(again, atFrom))
    }

    @Test
    fun yourOwnChoiceHoldsUntilYouReachTheOtherEnd() {
        // At Stockwell, planning the trip back.
        val chosen = Trips.of(net, emptyList(), trip.destinationId, trip.stationId)!!
        val held = facing(chosen, atFrom)
        assertEquals("Moorgate" to "Stockwell", ends(held))
        assertEquals("Moorgate" to "Stockwell", ends(facing(held, atFrom)))
        val there = facing(held, atTo)
        assertEquals("Moorgate" to "Stockwell", ends(there))
        assertEquals("Stockwell" to "Moorgate", ends(facing(there, atFrom)))
    }

    @Test
    fun staysPutWhenItShould() {
        // About as far from both ends.
        assertEquals(trip, facing(trip, LatLon(53.48, -2.24)))
        // Both directions are favourites already.
        val back = Trips.of(net, emptyList(), trip.destinationId, trip.stationId)!!
        assertEquals(trip, facing(trip, atTo, listOf(trip, back)))
        assertEquals(null, Trips.flipped(net, trip, listOf(trip, back)))
    }

    @Test
    fun nearestFromStationFirst() {
        val barbican = SampleTrips.barbican
        assertEquals(listOf(barbican, trip), Trips.nearestFirst(listOf(trip, barbican), atTo))
        assertEquals(listOf(trip, barbican), Trips.nearestFirst(listOf(barbican, trip), atFrom))
    }
}
