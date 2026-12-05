package org.fetchbird.android.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread/coroutine-safe shared token bucket rate limiter across all concurrent workers and tasks.
 */
class TokenBucketRateLimiter(
    private val nanoClock: () -> Long = { System.nanoTime() }
) {
    private val mutex = Mutex()
    private var nextAllowedNs: Long = 0L

    suspend fun acquire(
        bytes: Int,
        limitBytesPerSec: Long,
        isCancelled: () -> Boolean = { false }
    ) {
        if (limitBytesPerSec <= 0L || bytes <= 0 || isCancelled()) return

        val tokenDurationNs = ((bytes.toLong() * 1_000_000_000L) / limitBytesPerSec).coerceAtLeast(1L)
        val waitNs = mutex.withLock {
            val nowNs = nanoClock()
            val maxAheadNs = 2_000_000_000L
            val baseNs = maxOf(nowNs, nextAllowedNs)
            val targetNs = (baseNs + tokenDurationNs).coerceAtMost(nowNs + maxAheadNs)
            nextAllowedNs = targetNs
            (baseNs - nowNs).coerceAtLeast(0L)
        }

        if (waitNs > 0L) {
            var remainingMs = waitNs / 1_000_000L
            while (remainingMs > 0L && !isCancelled()) {
                val slice = minOf(remainingMs, 100L)
                delay(slice)
                remainingMs -= slice
            }
        }
    }

    suspend fun reset() {
        mutex.withLock {
            nextAllowedNs = 0L
        }
    }
}
