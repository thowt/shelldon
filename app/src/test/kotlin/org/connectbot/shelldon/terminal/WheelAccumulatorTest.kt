/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WheelAccumulatorTest {
    @Test
    fun travelShorterThanAStep_givesNothing() {
        assertEquals(0, WheelAccumulator(pixelsPerStep = 40f).add(39f))
    }

    @Test
    fun smallMovesAddUp() {
        val wheel = WheelAccumulator(pixelsPerStep = 40f)
        assertEquals(0, wheel.add(15f))
        assertEquals(0, wheel.add(15f))
        assertEquals(1, wheel.add(15f))
        assertEquals(0, wheel.add(30f))
        assertEquals(1, wheel.add(10f))
    }

    @Test
    fun fingerDown_isPositive_andFingerUp_isNegative() {
        assertEquals(2, WheelAccumulator(pixelsPerStep = 10f).add(25f))
        assertEquals(-2, WheelAccumulator(pixelsPerStep = 10f).add(-25f))
    }

    @Test
    fun turningBack_cancelsTheCarriedTravel() {
        val wheel = WheelAccumulator(pixelsPerStep = 40f)
        assertEquals(0, wheel.add(30f))
        assertEquals(0, wheel.add(-30f))
        assertEquals(0, wheel.add(30f))
    }

    @Test
    fun oneCall_isCappedAndTheRestDropped() {
        val wheel = WheelAccumulator(pixelsPerStep = 10f, maxStepsPerCall = 8)
        assertEquals(8, wheel.add(1000f))
        assertEquals(0, wheel.add(5f))
        assertEquals(-8, wheel.add(-1000f))
    }

    @Test
    fun oneGesture_isCappedInBothDirections() {
        val wheel = WheelAccumulator(pixelsPerStep = 10f, maxStepsPerCall = 8, maxStepsPerGesture = 10)
        assertEquals(8, wheel.add(80f))
        assertEquals(2, wheel.add(80f))
        assertEquals(0, wheel.add(80f))
        assertEquals(0, wheel.add(-80f))
    }

    @Test
    fun gestureCap_ofZero_meansNoLimit() {
        val wheel = WheelAccumulator(pixelsPerStep = 10f, maxStepsPerCall = 8, maxStepsPerGesture = 0)
        repeat(100) { assertEquals(8, wheel.add(80f)) }
    }

    @Test
    fun badArguments_areRejected() {
        assertThrows(IllegalArgumentException::class.java) { WheelAccumulator(pixelsPerStep = 0f) }
        assertThrows(IllegalArgumentException::class.java) { WheelAccumulator(pixelsPerStep = 1f, maxStepsPerCall = 0) }
    }
}
