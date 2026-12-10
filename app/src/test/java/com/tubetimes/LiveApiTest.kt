package com.tubetimes

import com.tubetimes.data.ClientConfig
import com.tubetimes.data.TflClient
import com.tubetimes.domain.ArrivalProcessor
import com.tubetimes.domain.ClockSync
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Opt-in: ./gradlew test -PtflLive=true. Hits the real TfL API. */
class LiveApiTest {
    private val elapsed = { System.nanoTime() / 1_000_000 }
    private fun client(bypass: Boolean) = TflClient(
        OkHttpClient(),
        { ClientConfig(System.getProperty("tfl.appKey").orEmpty(), bypass) },
        elapsed,
    )

    @Before
    fun onlyWhenAsked() = assumeTrue(System.getProperty("tfl.live") == "true")

    @Test
    fun stationIdsAndLinesComeFromTheApi() = runBlocking {
        val c = client(true)
        assertEquals("940GZZLUSKW", c.search("Stockwell").matches.first().id)
        assertEquals("940GZZLUBBN", c.search("Barbican").matches.first().id)
        val sp = c.stopPoint("940GZZLUBBN")
        val tube = sp.lineModeGroups.filter { it.modeName == "tube" }.flatMap { it.lineIdentifier }.toSet()
        assertEquals(setOf("circle", "hammersmith-city", "metropolitan"), tube)
    }

    @Test
    fun arrivalsWithCacheBypassAreFreshAndClockIsCorrected() = runBlocking {
        val c = client(true)
        val clock = ClockSync()
        repeat(3) {
            val r = c.arrivals("940GZZLUSKW")
            assertNotNull(r.serverDateMs)
            clock.addSample(r.sentElapsedMs, r.receivedElapsedMs, r.serverDateMs!!)
            assertEquals("cache bypass should give a fresh response", 0L, r.cacheAgeSeconds ?: 0L)
            val now = clock.serverNowMs(elapsed(), System.currentTimeMillis())
            val trains = ArrivalProcessor.process(r.body, listOf("northern", "victoria"), null, now)
            assertTrue(trains.zipWithNext().all { (a, b) -> a.expectedArrivalMs <= b.expectedArrivalMs })
            // Origin data is generated every ~10 s or so.
            val ts = ArrivalProcessor.newestTimestampMs(r.body)
            if (ts != null) assertTrue("prediction age ${now - ts} ms", now - ts < 45_000)
            Thread.sleep(1500)
        }
        println("Clock offset uncertainty: ±${clock.uncertaintyMs()} ms; phone drift ${clock.phoneDriftMs(elapsed(), System.currentTimeMillis())} ms")
    }

    @Test
    fun lineStatusForBothPresets() = runBlocking {
        val s = client(true).lineStatus(listOf("northern", "victoria", "circle", "hammersmith-city", "metropolitan"))
        assertEquals(5, s.body.size)
        assertTrue(s.body.all { it.lineStatuses.isNotEmpty() })
    }
}
