package com.tubetimes

import com.tubetimes.domain.Verdict
import com.tubetimes.domain.Walk
import com.tubetimes.domain.WalkSpeeds
import org.junit.Assert.assertEquals
import org.junit.Test

class WalkTest {
    private val speeds = WalkSpeeds(normal = 1.3, fast = 1.8, run = 2.5)

    // 900 m straight line -> 1170 m route. normal 900 + 90 = 990 s, fast 650 + 90 = 740 s,
    // run 468 + 90 = 558 s.
    private val times = Walk.times(distanceM = 900.0, allowanceSeconds = 90, speeds = speeds)

    @Test
    fun walkingTimesUseRouteFactorSpeedAndAllowance() {
        assertEquals(990.0, times.normalSeconds, 1e-9)
        assertEquals(740.0, times.fastSeconds, 1e-9)
        assertEquals(558.0, times.runSeconds, 1e-9)
    }

    @Test
    fun strollBoundary() {
        assertEquals(Verdict.STROLL, Walk.classify(990.0, times))
        assertEquals(Verdict.STROLL, Walk.classify(2000.0, times))
        assertEquals(Verdict.WALK_FAST, Walk.classify(989.999, times))
    }

    @Test
    fun walkFastBoundary() {
        assertEquals(Verdict.WALK_FAST, Walk.classify(740.0, times))
        assertEquals(Verdict.RUN_OR_WAIT, Walk.classify(739.999, times))
    }

    @Test
    fun runBoundary() {
        assertEquals(Verdict.RUN_OR_WAIT, Walk.classify(558.0, times))
        assertEquals(Verdict.MISSED, Walk.classify(557.999, times))
    }

    @Test
    fun dueOrGoneIsMissed() {
        val atStation = Walk.times(0.0, 0, speeds)
        assertEquals(Verdict.MISSED, Walk.classify(0.0, atStation))
        assertEquals(Verdict.MISSED, Walk.classify(-10.0, atStation))
        assertEquals(Verdict.STROLL, Walk.classify(1.0, atStation))
    }

    @Test
    fun atStationOnlyAllowanceCounts() {
        val t = Walk.times(0.0, 90, speeds)
        assertEquals(Verdict.STROLL, Walk.classify(90.0, t))
        assertEquals(Verdict.MISSED, Walk.classify(89.0, t))
    }

    @Test
    fun customSpeedsAndAllowance() {
        val t = Walk.times(100.0, 30, WalkSpeeds(normal = 1.0, fast = 2.0, run = 4.0))
        assertEquals(160.0, t.normalSeconds, 1e-9) // 130 + 30
        assertEquals(95.0, t.fastSeconds, 1e-9) // 65 + 30
        assertEquals(62.5, t.runSeconds, 1e-9) // 32.5 + 30
    }

    @Test
    fun firstCatchableSkipsRunAndMissed() {
        val v = listOf(Verdict.MISSED, Verdict.RUN_OR_WAIT, Verdict.WALK_FAST, Verdict.STROLL)
        assertEquals(2, Walk.firstCatchable(v))
        assertEquals(-1, Walk.firstCatchable(listOf(Verdict.MISSED, Verdict.RUN_OR_WAIT)))
        assertEquals(0, Walk.firstCatchable(listOf(Verdict.STROLL)))
    }

    @Test
    fun distanceBetweenStockwellAndBarbican() {
        // Coordinates from the TfL API; roughly 5.6 km apart.
        val d = Walk.distanceMetres(51.472184, -0.122644, 51.520275, -0.097993)
        assertEquals(5620.0, d, 30.0)
        assertEquals(0.0, Walk.distanceMetres(51.5, -0.1, 51.5, -0.1), 1e-9)
    }
}
