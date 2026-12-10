package com.tubetimes

import com.tubetimes.data.TflClient
import com.tubetimes.data.TflException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TflClientTest {
    @Test
    fun invalidKeyIsNotReportedAsRateLimit() {
        // Observed live: an invalid app_key returns HTTP 429 with this body.
        val e = TflException.from(429, "Invalid app_key is provided.", null)
        assertTrue(e.invalidKey)
        assertTrue(e.message!!.contains("API key is invalid"))
    }

    @Test
    fun genuineRateLimit() {
        val e = TflException.from(429, "{\"message\":\"Rate limit is exceeded.\"}", 12)
        assertFalse(e.invalidKey)
        assertTrue(e.rateLimited)
        assertEquals(12L, e.retryAfterSeconds)
    }

    @Test
    fun parsesDateHeader() {
        assertEquals(
            java.time.Instant.parse("2026-12-10T18:09:30Z").toEpochMilli(),
            TflClient.parseHttpDate("Thu, 10 Dec 2026 18:09:30 GMT"),
        )
        assertNull(TflClient.parseHttpDate("garbage"))
    }

    @Test
    fun parsesRetryAfterInBothForms() {
        assertEquals(30L, TflClient.parseRetryAfter("30", null))
        assertEquals(
            45L,
            TflClient.parseRetryAfter("Thu, 10 Dec 2026 18:10:15 GMT", "Thu, 10 Dec 2026 18:09:30 GMT"),
        )
        assertNull(TflClient.parseRetryAfter(null, null))
    }

    @Test
    fun dateHeaderFromCapturedResponse() {
        val headers = Fixtures.read("arrivals_stockwell.headers")
        val date = headers.lines().first { it.startsWith("date:", ignoreCase = true) }.substringAfter(":").trim()
        assertEquals(java.time.Instant.parse("2026-12-10T18:09:30Z").toEpochMilli(), TflClient.parseHttpDate(date))
    }
}
