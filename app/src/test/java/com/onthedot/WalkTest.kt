package com.onthedot

import com.onthedot.domain.Verdict
import com.onthedot.domain.LatLon
import com.onthedot.domain.Train
import com.onthedot.domain.WalkAdvice
import com.onthedot.domain.Walk
import com.onthedot.domain.WalkSpeeds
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
        assertEquals(Verdict.RUN, Walk.classify(739.999, times))
    }

    @Test
    fun runBoundary() {
        assertEquals(Verdict.RUN, Walk.classify(558.0, times))
        assertEquals(Verdict.TOO_LATE, Walk.classify(557.999, times))
        assertEquals(Verdict.TOO_LATE, Walk.classify(-10.0, times))
    }

    @Test
    fun aFasterRunMakesMoreTrains() {
        val quick = Walk.times(900.0, 90, speeds.copy(run = 4.0)) // 292.5 + 90
        assertEquals(Verdict.RUN, Walk.classify(400.0, quick))
        assertEquals(Verdict.TOO_LATE, Walk.classify(400.0, times))
    }

    @Test
    fun atStationOnlyAllowanceCounts() {
        val t = Walk.times(0.0, 90, speeds)
        assertEquals(Verdict.STROLL, Walk.classify(90.0, t))
        assertEquals(Verdict.TOO_LATE, Walk.classify(89.0, t))
    }

    @Test
    fun customSpeedsAndAllowance() {
        val t = Walk.times(100.0, 30, WalkSpeeds(normal = 1.0, fast = 2.0))
        assertEquals(160.0, t.normalSeconds, 1e-9) // 130 + 30
        assertEquals(95.0, t.fastSeconds, 1e-9) // 65 + 30
    }

    @Test
    fun adviceOnlyAwayFromTheStation() {
        val p = SampleTrips.stockwell
        val trains = listOf(60, 2_000).map { Train("$it", listOf("victoria"), "P", "Brixton", null, null, it * 1000L) }
        fun advise(at: LatLon?) = WalkAdvice.evaluate(p, trains, at, WalkSpeeds(), 0L)
        assertEquals(null, advise(null))
        assertEquals(null, advise(LatLon(p.lat + 0.0005, p.lon))) // about 55 m away
        assertEquals(listOf(Verdict.TOO_LATE, Verdict.STROLL), advise(LatLon(p.lat + 0.005, p.lon))) // about 555 m
    }

    @Test
    fun distanceBetweenStockwellAndBarbican() {
        // Coordinates from the TfL API; roughly 5.6 km apart.
        val d = Walk.distanceMetres(51.472184, -0.122644, 51.520275, -0.097993)
        assertEquals(5620.0, d, 30.0)
        assertEquals(0.0, Walk.distanceMetres(51.5, -0.1, 51.5, -0.1), 1e-9)
    }
}
