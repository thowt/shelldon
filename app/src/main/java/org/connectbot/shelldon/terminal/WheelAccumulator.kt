/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import kotlin.math.abs

/**
 * Turns the vertical travel of a finger into whole mouse-wheel steps for a program that has asked
 * for mouse reports. The travel that is not yet a whole step is kept for the next call, so slow
 * drags still add up.
 *
 * Moving the finger down shows earlier output, which a mouse wheel does by rolling up, so down is
 * a positive step count here and means "wheel up".
 *
 * @param pixelsPerStep finger travel for one step
 * @param maxStepsPerCall most steps one call may return; the rest of that travel is dropped. A fast
 *   flick can cover a screen in a single frame, and programs coalesce or throttle bursts of wheel
 *   reports, so sending all of them would scroll less, not more, and flood a slow link.
 * @param maxStepsPerGesture most steps one finger-down may add up to, so a long drag cannot run
 *   far past the top of a program's history. 0 means no limit.
 */
class WheelAccumulator(
    private val pixelsPerStep: Float,
    private val maxStepsPerCall: Int = DEFAULT_MAX_STEPS_PER_CALL,
    private val maxStepsPerGesture: Int = DEFAULT_MAX_STEPS_PER_GESTURE,
) {
    init {
        require(pixelsPerStep > 0f) { "pixelsPerStep must be positive" }
        require(maxStepsPerCall > 0) { "maxStepsPerCall must be positive" }
    }

    private var carry = 0f
    private var total = 0

    /**
     * @param deltaY finger travel since the last call, positive downwards
     * @return whole steps to send: positive is wheel up, negative is wheel down, 0 is none yet
     */
    fun add(deltaY: Float): Int {
        carry += deltaY
        val whole = (carry / pixelsPerStep).toInt()
        if (whole == 0) return 0
        carry -= whole * pixelsPerStep

        var steps = whole.coerceIn(-maxStepsPerCall, maxStepsPerCall)
        if (maxStepsPerGesture > 0) {
            val room = maxStepsPerGesture - total
            if (abs(steps) > room) steps = if (steps > 0) room else -room
            total += abs(steps)
        }
        return steps
    }

    companion object {
        const val DEFAULT_MAX_STEPS_PER_CALL = 8
        const val DEFAULT_MAX_STEPS_PER_GESTURE = 200
    }
}
