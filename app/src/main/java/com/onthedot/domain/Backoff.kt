package com.onthedot.domain

import kotlin.math.min

object Backoff {
    const val MAX_MS = 300_000L

    /**
     * Delay before the next poll, where [pollMs] is the normal gap.
     * - success: [pollMs]
     * - 429: Retry-After if given (never less than [pollMs]), otherwise doubling from 30s
     * - other failures: doubling from [pollMs]
     * Always capped at [MAX_MS]. [jitter] in [0, 1) adds up to 10% to failure delays.
     */
    fun nextDelayMs(pollMs: Long, consecutiveFailures: Int, rateLimited: Boolean, retryAfterSeconds: Long?, jitter: Double = 0.0): Long {
        if (consecutiveFailures <= 0) return pollMs
        val base = when {
            rateLimited && retryAfterSeconds != null -> maxOf(retryAfterSeconds * 1000, pollMs)
            rateLimited -> 30_000L shl min(consecutiveFailures - 1, 8)
            else -> pollMs shl min(consecutiveFailures - 1, 8)
        }
        val capped = min(base, MAX_MS)
        return min(capped + (capped * 0.1 * jitter.coerceIn(0.0, 1.0)).toLong(), MAX_MS)
    }
}
