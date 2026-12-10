/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Follows the mouse modes a program switches on and off, by reading the same output bytes the
 * terminal emulator gets. The emulator library does track them, but does not expose them (upstream
 * termlib has no mouse API yet), so this reads just the few sequences it needs:
 *
 *  - `CSI ? Pm h` and `CSI ? Pm l` with Pm 1000, 1002, 1003 (tracking) and 1005, 1006, 1015 (encoding)
 *  - `ESC c` (full reset) and `CSI ! p` (soft reset), which turn everything off
 *
 * Like xterm and libvterm, the last tracking mode set wins and resetting any of them switches
 * tracking off. Text inside OSC, DCS, APC, PM and SOS strings is skipped, the way the emulator
 * skips it, so image or title data cannot change the mode. A sequence may be split over any number
 * of calls to [accept].
 *
 * [accept] is meant for the thread that feeds the emulator; [mode] may be read from any thread.
 */
class MouseModeTracker {
    private val state = MutableStateFlow(MouseMode.OFF)

    /** The mode the program has asked for, as far as its output has been seen. */
    val mode: StateFlow<MouseMode> = state.asStateFlow()

    private enum class Parse { GROUND, ESC, CSI, CSI_PRIVATE, CSI_SKIP, STRING, STRING_ESC }

    private var parse = Parse.GROUND
    private val params = IntArray(MAX_PARAMS)
    private var paramCount = 0
    private var number = NO_NUMBER

    /** True after `CSI !`, so that a final `p` is the soft terminal reset (DECSTR). */
    private var softReset = false

    /** Reads output bytes. Safe to call with partial sequences; the parser keeps its place. */
    @Synchronized
    fun accept(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset) {
        for (i in offset until offset + length) consume(bytes[i].toInt() and 0xFF)
    }

    /** Forgets everything: a new connection, or a session that has ended. */
    @Synchronized
    fun reset() {
        parse = Parse.GROUND
        state.value = MouseMode.OFF
    }

    private fun consume(b: Int) {
        // CAN and SUB abort any sequence in progress, in every state.
        if (b == CAN || b == SUB) {
            parse = Parse.GROUND
            return
        }
        when (parse) {
            Parse.GROUND -> if (b == ESC) parse = Parse.ESC

            Parse.ESC -> escape(b)

            Parse.CSI -> csiStart(b)

            Parse.CSI_PRIVATE -> csiPrivate(b)

            Parse.CSI_SKIP -> if (b == ESC) {
                parse = Parse.ESC
            } else if (b in FINAL_RANGE) {
                if (softReset && b == 'p'.code) state.value = MouseMode.OFF
                parse = Parse.GROUND
            }

            Parse.STRING -> when (b) {
                ESC -> parse = Parse.STRING_ESC
                BEL -> parse = Parse.GROUND
            }

            Parse.STRING_ESC -> when (b) {
                BACKSLASH -> parse = Parse.GROUND

                ESC -> Unit

                else -> {
                    // Any other byte after ESC ends the string and starts a new sequence.
                    parse = Parse.ESC
                    escape(b)
                }
            }
        }
    }

    private fun escape(b: Int) {
        when (b) {
            ESC -> Unit

            '['.code -> {
                parse = Parse.CSI
                paramCount = 0
                number = NO_NUMBER
                softReset = false
            }

            ']'.code, 'P'.code, 'X'.code, '^'.code, '_'.code -> parse = Parse.STRING

            'c'.code -> {
                state.value = MouseMode.OFF
                parse = Parse.GROUND
            }

            else -> parse = Parse.GROUND
        }
    }

    /** First byte after `CSI`: a private marker, or an ordinary sequence we only need to skip. */
    private fun csiStart(b: Int) {
        when {
            b == ESC -> parse = Parse.ESC

            b == '?'.code -> parse = Parse.CSI_PRIVATE

            // The other private markers, and parameter bytes: an ordinary sequence.
            b in 0x30..0x3F -> parse = Parse.CSI_SKIP

            // `CSI ! p` (DECSTR) is the only plain sequence that matters.
            b == '!'.code -> {
                softReset = true
                parse = Parse.CSI_SKIP
            }

            b in FINAL_RANGE -> parse = Parse.GROUND

            else -> Unit
        }
    }

    private fun csiPrivate(b: Int) {
        when {
            b == ESC -> parse = Parse.ESC

            b in DIGITS -> {
                val digit = b - '0'.code
                number = if (number == NO_NUMBER) digit else minOf(number * 10 + digit, MAX_NUMBER)
            }

            b == ';'.code -> pushNumber()

            b == 'h'.code || b == 'l'.code -> {
                pushNumber()
                apply(set = b == 'h'.code)
                parse = Parse.GROUND
            }

            // Anything else in the parameter or intermediate range is a sequence we do not read.
            b in 0x20..0x3F -> parse = Parse.CSI_SKIP

            b in FINAL_RANGE -> parse = Parse.GROUND

            else -> Unit
        }
    }

    private fun pushNumber() {
        if (number != NO_NUMBER && paramCount < MAX_PARAMS) params[paramCount++] = number
        number = NO_NUMBER
    }

    private fun apply(set: Boolean) {
        var next = state.value
        for (i in 0 until paramCount) {
            next = when (params[i]) {
                1000 -> next.copy(tracking = if (set) MouseTracking.CLICK else MouseTracking.NONE)
                1002 -> next.copy(tracking = if (set) MouseTracking.DRAG else MouseTracking.NONE)
                1003 -> next.copy(tracking = if (set) MouseTracking.MOVE else MouseTracking.NONE)
                1005 -> next.copy(encoding = if (set) MouseEncoding.UTF8 else MouseEncoding.X10)
                1006 -> next.copy(encoding = if (set) MouseEncoding.SGR else MouseEncoding.X10)
                1015 -> next.copy(encoding = if (set) MouseEncoding.URXVT else MouseEncoding.X10)
                else -> next
            }
        }
        state.value = next
    }

    private companion object {
        const val MAX_PARAMS = 16
        const val MAX_NUMBER = 99_999
        const val NO_NUMBER = -1
        const val ESC = 0x1B
        const val CAN = 0x18
        const val SUB = 0x1A
        const val BEL = 0x07
        const val BACKSLASH = 0x5C
        val DIGITS = '0'.code..'9'.code
        val FINAL_RANGE = 0x40..0x7E
    }
}
