/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

/**
 * Keeps one session from flooding the notification shade. Each session may raise [burst] alerts at
 * once and then one more every [refillMillis]; the rest are dropped, not queued, because an alert that
 * is minutes old is no longer news. A program that prints a thousand notifications (or a `cat` of a
 * file that contains them) costs the user at most a few.
 *
 * [clock] is in milliseconds and only needs to be monotonic enough for that; tests pass their own.
 */
class AlertRateLimiter(
    private val burst: Int = DEFAULT_BURST,
    private val refillMillis: Long = DEFAULT_REFILL_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Credit is kept in milliseconds so that the arithmetic is exact: one alert costs [refillMillis]. */
    private class Bucket(var credit: Long, var lastMillis: Long)

    private val capacity = burst.toLong() * refillMillis
    private val buckets = HashMap<String, Bucket>()

    /** True when [session] may raise an alert now; false when it is over its limit. */
    @Synchronized
    fun tryAcquire(session: String): Boolean {
        val now = clock()
        val bucket = buckets.getOrPut(session) { Bucket(capacity, now) }
        // A clock that went backwards must not lock a session out, so the elapsed time is never negative.
        val elapsed = (now - bucket.lastMillis).coerceAtLeast(0)
        bucket.credit = minOf(capacity, bucket.credit + elapsed)
        bucket.lastMillis = now
        if (bucket.credit < refillMillis) return false
        bucket.credit -= refillMillis
        return true
    }

    /** Drops what is remembered about [session], for a session that has ended. */
    @Synchronized
    fun forget(session: String) {
        buckets.remove(session)
    }

    companion object {
        const val DEFAULT_BURST = 3
        const val DEFAULT_REFILL_MILLIS = 10_000L
    }
}
