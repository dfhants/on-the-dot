package com.onthedot

import com.onthedot.domain.Train
import com.onthedot.domain.Verdict
import com.onthedot.live.LiveNotificationText
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveNotificationTextTest {
    private val trains = listOf(60, 180, 300, 420, 540, 660).map {
        Train("$it", listOf("victoria"), "P", "Brixton", null, null, it * 1000L)
    }

    private fun times(paces: List<Verdict>?) =
        LiveNotificationText.of("A → B", trains, 0L, paces, null, dark = false, seconds = true).trains.map { it.due }

    @Test
    fun showsTheNextFourWhateverThePace() {
        val nextFour = listOf("1:00", "3:00", "5:00", "7:00")
        assertEquals(nextFour, times(null))
        assertEquals(nextFour, times(List(6) { Verdict.TOO_LATE }))
    }
}
