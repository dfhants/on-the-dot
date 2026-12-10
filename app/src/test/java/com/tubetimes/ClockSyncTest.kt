package com.tubetimes

import com.tubetimes.domain.ClockSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockSyncTest {
    // True offset: server epoch = elapsed + K.
    private val trueK = 1_765_389_000_123L

    /** Simulates a request sent at [sent] (elapsed) that the server stamps [serverDelay] ms later. */
    private fun ClockSync.respond(sent: Long, serverDelay: Long, rtt: Long) {
        val serverTime = sent + serverDelay + trueK
        val date = serverTime - Math.floorMod(serverTime, 1000L) // Date header truncates to seconds
        addSample(sent, sent + rtt, date)
    }

    @Test
    fun noSamplesFallsBackToWallClock() {
        val c = ClockSync()
        assertNull(c.offsetMs())
        assertEquals(42L, c.serverNowMs(elapsedMs = 1, fallbackWallMs = 42))
    }

    @Test
    fun singleSampleIsWithinOneSecondPlusRtt() {
        val c = ClockSync()
        c.respond(sent = 10_000, serverDelay = 100, rtt = 200)
        val err = c.offsetMs()!! - trueK
        assertTrue("error $err", kotlin.math.abs(err) <= 600)
    }

    @Test
    fun repeatedSamplesNarrowToSubSecond() {
        val c = ClockSync()
        // 15-second polls land at different points within the server's second.
        var sent = 5_000L
        repeat(20) { i ->
            c.respond(sent, serverDelay = 80, rtt = 160)
            sent += 15_000 + (i * 137L % 1000)
        }
        val err = c.offsetMs()!! - trueK
        assertTrue("error $err", kotlin.math.abs(err) <= 150)
        assertTrue(c.uncertaintyMs()!! <= 150)
    }

    @Test
    fun detectsPhoneClockDrift() {
        val c = ClockSync()
        var sent = 0L
        repeat(10) { i -> c.respond(sent, 50, 100); sent += 15_333 + i * 71L }
        // Phone wall clock is 2.5 seconds fast.
        val elapsed = 200_000L
        val wall = elapsed + trueK + 2_500
        val drift = c.phoneDriftMs(elapsed, wall)!!
        assertTrue("drift $drift", kotlin.math.abs(drift - 2_500) <= 200)
        // And server time ignores the phone's wall clock entirely.
        val now = c.serverNowMs(elapsed, fallbackWallMs = wall)
        assertTrue(kotlin.math.abs(now - (elapsed + trueK)) <= 200)
    }

    @Test
    fun recoversWhenServerClockSteps() {
        val c = ClockSync()
        c.respond(0, 50, 100)
        c.respond(15_000, 50, 100)
        // Server clock jumps forward 5 seconds: old samples no longer agree and are dropped.
        val sent = 30_000L
        val serverTime = sent + 50 + trueK + 5_000
        c.addSample(sent, sent + 100, serverTime - Math.floorMod(serverTime, 1000L))
        val err = c.offsetMs()!! - (trueK + 5_000)
        assertTrue("error $err", kotlin.math.abs(err) <= 600)
    }
}
