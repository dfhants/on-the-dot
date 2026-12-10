package com.tubetimes.domain

import kotlin.math.min

object Backoff {
    const val POLL_MS = 15_000L
    const val MAX_MS = 300_000L

    /**
     * Delay before the next poll.
     * - success: [POLL_MS]
     * - 429: Retry-After if given (never less than [POLL_MS]), otherwise doubling from 30s
     * - other failures: doubling from [POLL_MS]
     * Always capped at [MAX_MS]. [jitter] in [0, 1) adds up to 10% to failure delays.
     */
    fun nextDelayMs(consecutiveFailures: Int, rateLimited: Boolean, retryAfterSeconds: Long?, jitter: Double = 0.0): Long {
        if (consecutiveFailures <= 0) return POLL_MS
        val base = when {
            rateLimited && retryAfterSeconds != null -> maxOf(retryAfterSeconds * 1000, POLL_MS)
            rateLimited -> 30_000L shl min(consecutiveFailures - 1, 8)
            else -> POLL_MS shl min(consecutiveFailures - 1, 8)
        }
        val capped = min(base, MAX_MS)
        return min(capped + (capped * 0.1 * jitter.coerceIn(0.0, 1.0)).toLong(), MAX_MS)
    }
}
