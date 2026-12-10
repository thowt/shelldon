/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import org.connectbot.service.TerminalBridge
import kotlin.math.abs

/** Finger travel for one wheel step, in text lines. Programs differ in how far one step scrolls. */
internal const val LINES_PER_WHEEL_STEP = 2f

/**
 * Lets a program in the terminal that asked for mouse reports (tmux, herdr, vim, ...) be clicked
 * and scrolled with the finger:
 *
 *  - a short tap sends a left click on that cell, and is still passed on, so it also raises the
 *    keyboard as before;
 *  - a vertical drag sends mouse-wheel steps on the cell where it began, and is not passed on, so
 *    the terminal does not also scroll its own history;
 *  - a long press (and the drag that extends the selection after it), a horizontal drag and a
 *    pinch are left alone: selecting text, switching sessions and zooming work as usual.
 *
 * Nothing is sent unless the program has switched mouse reporting on, so a plain shell behaves
 * exactly as before. [enabled] is asked at every touch: it is the person's switch in Settings, and
 * false while text is being selected.
 */
fun Modifier.terminalMouseReporting(bridge: TerminalBridge, enabled: () -> Boolean): Modifier = terminalMouseGestures(
    key = bridge,
    mode = { bridge.mouseModes.mode.value },
    enabled = enabled,
    grid = { bridge.terminalDimensions.value?.let { it.columns to it.rows } },
    send = { bridge.writeToTransport(it) },
)

internal fun Modifier.terminalMouseGestures(
    key: Any,
    mode: () -> MouseMode,
    enabled: () -> Boolean,
    /** Columns and rows on screen, or null until the terminal has been measured. */
    grid: () -> Pair<Int, Int>?,
    send: (ByteArray) -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        // Initial pass: we see the touch before the terminal's own gesture handling does.
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val reporting = mode()
        val (columns, rows) = grid() ?: return@awaitEachGesture
        if (!enabled() || !reporting.canReport || size.width <= 0 || size.height <= 0) {
            return@awaitEachGesture
        }

        val start = mouseCellAt(down.position.x, down.position.y, size.width, size.height, columns, rows)
        val wheel = WheelAccumulator(pixelsPerStep = size.height / rows.toFloat() * LINES_PER_WHEEL_STEP)
        val slop = viewConfiguration.touchSlop
        var travelX = 0f
        var travelY = 0f
        var scrolling = false

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            // A second finger means a pinch; leave the rest of the gesture to the terminal.
            if (event.changes.size > 1) return@awaitEachGesture
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            // Someone else (the session swipe) took this gesture.
            if (change.isConsumed && !scrolling) return@awaitEachGesture

            val held = change.uptimeMillis - down.uptimeMillis
            val longPress = held >= viewConfiguration.longPressTimeoutMillis

            if (!change.pressed) {
                if (!scrolling && !longPress) {
                    MouseReports.press(reporting, MouseReports.BUTTON_LEFT, start.column, start.row)?.let(send)
                    MouseReports.release(reporting, MouseReports.BUTTON_LEFT, start.column, start.row)?.let(send)
                }
                return@awaitEachGesture
            }

            // The terminal starts selecting text once a press has been held this long, and then
            // extends the selection as the finger moves. That drag must reach the terminal, so a
            // long press is left alone, and so is everything once a selection is on screen.
            if (!scrolling && (longPress || !enabled())) return@awaitEachGesture

            val delta = change.positionChange()
            travelX += delta.x
            travelY += delta.y

            var justStartedScrolling = false
            if (!scrolling) {
                if (abs(travelY) > slop && abs(travelY) > abs(travelX)) {
                    scrolling = true
                    justStartedScrolling = true
                } else if (abs(travelX) > slop || abs(travelY) > slop) {
                    // Horizontal or diagonal: not ours, and no longer a tap either.
                    return@awaitEachGesture
                }
            }

            if (scrolling) {
                change.consume()
                // The travel up to the slop counts too, so the first step is not lost.
                val steps = wheel.add(if (justStartedScrolling) travelY else delta.y)
                if (steps != 0) {
                    MouseReports.wheel(reporting, up = steps > 0, column = start.column, row = start.row)
                        ?.let { send(it.repeated(abs(steps))) }
                }
            }
        }
    }
}

private fun ByteArray.repeated(times: Int): ByteArray {
    if (times <= 1) return this
    val out = ByteArray(size * times)
    for (i in 0 until times) copyInto(out, i * size)
    return out
}
