package com.onthedot

import com.onthedot.domain.Backoff
import org.junit.Assert.assertEquals
import org.junit.Test

class BackoffTest {
    @Test
    fun successPollsEveryFifteenSeconds() {
        assertEquals(15_000L, Backoff.nextDelayMs(15_000L, 0, rateLimited = false, retryAfterSeconds = null))
    }

    @Test
    fun rateLimitHonoursRetryAfter() {
        assertEquals(42_000L, Backoff.nextDelayMs(15_000L, 1, rateLimited = true, retryAfterSeconds = 42))
        assertEquals(15_000L, Backoff.nextDelayMs(15_000L, 1, rateLimited = true, retryAfterSeconds = 1))
    }

    @Test
    fun rateLimitWithoutRetryAfterDoublesFromThirtySeconds() {
        assertEquals(30_000L, Backoff.nextDelayMs(15_000L, 1, true, null))
        assertEquals(60_000L, Backoff.nextDelayMs(15_000L, 2, true, null))
        assertEquals(120_000L, Backoff.nextDelayMs(15_000L, 3, true, null))
        assertEquals(300_000L, Backoff.nextDelayMs(15_000L, 10, true, null))
    }

    @Test
    fun otherErrorsDoubleFromPollInterval() {
        assertEquals(15_000L, Backoff.nextDelayMs(15_000L, 1, false, null))
        assertEquals(30_000L, Backoff.nextDelayMs(15_000L, 2, false, null))
        assertEquals(300_000L, Backoff.nextDelayMs(15_000L, 50, false, null))
    }

    @Test
    fun jitterAddsUpToTenPercentButNeverPassesCap() {
        assertEquals(33_000L, Backoff.nextDelayMs(15_000L, 1, true, null, jitter = 1.0))
        assertEquals(300_000L, Backoff.nextDelayMs(15_000L, 9, false, null, jitter = 1.0))
    }

    @Test
    fun followsTheChosenInterval() {
        assertEquals(60_000L, Backoff.nextDelayMs(60_000L, 0, false, null))
        assertEquals(10_000L, Backoff.nextDelayMs(10_000L, 0, false, null))
        // Rate limits still slow it down.
        assertEquals(30_000L, Backoff.nextDelayMs(10_000L, 1, true, null))
    }
}
