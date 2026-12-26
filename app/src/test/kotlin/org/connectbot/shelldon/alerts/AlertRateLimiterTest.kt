/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRateLimiterTest {
    private var now = 1_000_000L
    private val limiter = AlertRateLimiter(burst = 3, refillMillis = 10_000, clock = { now })

    @Test
    fun aBurstIsAllowedThenStopped() {
        repeat(3) { assertTrue(limiter.tryAcquire("a")) }
        assertFalse(limiter.tryAcquire("a"))
        assertFalse(limiter.tryAcquire("a"))
    }

    @Test
    fun oneMoreAlertComesBackAfterTheRefillTime() {
        repeat(3) { limiter.tryAcquire("a") }
        now += 9_999
        assertFalse(limiter.tryAcquire("a"))
        now += 1
        assertTrue(limiter.tryAcquire("a"))
        assertFalse(limiter.tryAcquire("a"))
    }

    @Test
    fun waitingNeverBuildsUpMoreThanTheBurst() {
        assertTrue(limiter.tryAcquire("a"))
        now += 10 * 60_000
        repeat(3) { assertTrue(limiter.tryAcquire("a")) }
        assertFalse(limiter.tryAcquire("a"))
    }

    @Test
    fun sessionsDoNotShareALimit() {
        repeat(3) { limiter.tryAcquire("a") }
        assertFalse(limiter.tryAcquire("a"))
        assertTrue(limiter.tryAcquire("b"))
    }

    @Test
    fun forgettingASessionGivesItAFreshBurst() {
        repeat(3) { limiter.tryAcquire("a") }
        limiter.forget("a")
        assertTrue(limiter.tryAcquire("a"))
    }

    @Test
    fun aClockThatGoesBackwardsDoesNotLockASessionOut() {
        repeat(3) { limiter.tryAcquire("a") }
        now -= 60_000
        assertFalse(limiter.tryAcquire("a"))
        now += 60_000 + 10_000
        assertTrue(limiter.tryAcquire("a"))
    }
}
