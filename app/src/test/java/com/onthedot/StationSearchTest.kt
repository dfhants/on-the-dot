package com.onthedot

import com.onthedot.domain.LatLon
import com.onthedot.domain.Network
import com.onthedot.domain.StationSearch
import com.onthedot.domain.StationSearch.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StationSearchTest {
    private val net = Network.parse(File("src/main/assets/network.json").readText())
    private fun id(name: String) = net.stations.single { it.name == name }.id
    private val atStockwell = LatLon(SampleTrips.stockwell.lat, SampleTrips.stockwell.lon)
    private fun suggest(query: String, at: LatLon?, vararg recent: String) =
        StationSearch.suggest(net.stations, query, at, recent.map(::id)).map { it.station.name to it.why }

    @Test
    fun nearbyThenRecentThenAlphabetical() {
        val found = suggest("o", atStockwell, "Morden", "Oval", "Bow Road")
        // Oval is recent as well, but it is listed once, as nearby.
        assertEquals("Stockwell" to Why.NEAR, found.first())
        assertTrue("Oval" to Why.NEAR in found)
        assertEquals(found.sortedBy { it.second }, found)
        assertEquals(found.size, found.distinct().size)
        assertEquals(listOf("Barbican" to Why.RECENT, "Baker Street" to Why.NAME, "Balham" to Why.NAME), suggest("ba", null, "Barbican").take(3))
    }

    @Test
    fun onlyStationsUnderAMileAreNearby() {
        val near = StationSearch.suggest(net.stations, "", atStockwell, emptyList())
        assertTrue(near.isNotEmpty() && near.all { it.why == Why.NEAR })
        assertEquals("Stockwell", near.first().station.name)
        // Morden is miles away.
        assertEquals(listOf("Morden" to Why.NAME), suggest("morden", atStockwell).filter { it.first == "Morden" })
    }

    @Test
    fun beforeTypingShowsOnlyNearbyAndRecent() {
        assertEquals(emptyList<Any>(), suggest("", null))
        assertEquals(listOf("Morden" to Why.RECENT, "Bank" to Why.RECENT), suggest("", null, "Morden", "Bank"))
        // Plenty of stations are within a mile of Bank, but recent ones still get a place.
        val bank = net.station(id("Bank"))!!
        val found = suggest("", LatLon(bank.lat, bank.lon), "Morden", "Brixton", "Euston")
        assertEquals(listOf(Why.NEAR, Why.NEAR, Why.NEAR, Why.RECENT, Why.RECENT), found.map { it.second })
        assertEquals(StationSearch.MAX, suggest("", LatLon(bank.lat, bank.lon)).size)
    }
}
