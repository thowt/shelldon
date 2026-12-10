/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MouseReportsTest {
    private val sgr = MouseMode(MouseTracking.CLICK, MouseEncoding.SGR)
    private val x10 = MouseMode(MouseTracking.CLICK, MouseEncoding.X10)

    private fun ascii(text: String) = text.toByteArray(Charsets.US_ASCII)

    @Test
    fun sgrPress() {
        assertArrayEquals(ascii("\u001B[<0;41;13M"), MouseReports.press(sgr, MouseReports.BUTTON_LEFT, 41, 13))
    }

    @Test
    fun sgrRelease_keepsTheButton() {
        assertArrayEquals(ascii("\u001B[<0;41;13m"), MouseReports.release(sgr, MouseReports.BUTTON_LEFT, 41, 13))
    }

    @Test
    fun sgrWheel_isAPressOfButton64Or65() {
        assertArrayEquals(ascii("\u001B[<64;5;6M"), MouseReports.wheel(sgr, up = true, column = 5, row = 6))
        assertArrayEquals(ascii("\u001B[<65;5;6M"), MouseReports.wheel(sgr, up = false, column = 5, row = 6))
    }

    @Test
    fun sgrHasNoCellLimit() {
        assertArrayEquals(ascii("\u001B[<0;500;300M"), MouseReports.press(sgr, 0, 500, 300))
    }

    @Test
    fun x10Press() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 32, (41 + 32).toByte(), (13 + 32).toByte()),
            MouseReports.press(x10, MouseReports.BUTTON_LEFT, 41, 13),
        )
    }

    @Test
    fun x10Release_isButton3() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 35, (41 + 32).toByte(), (13 + 32).toByte()),
            MouseReports.release(x10, MouseReports.BUTTON_LEFT, 41, 13),
        )
    }

    @Test
    fun x10Wheel() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 96, 33, 33),
            MouseReports.wheel(x10, up = true, column = 1, row = 1),
        )
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 97, 33, 33),
            MouseReports.wheel(x10, up = false, column = 1, row = 1),
        )
    }

    @Test
    fun x10_lastCellIs223_beyondThatNothingIsSent() {
        assertArrayEquals(
            byteArrayOf(0x1B, '['.code.toByte(), 'M'.code.toByte(), 32, 255.toByte(), 255.toByte()),
            MouseReports.press(x10, 0, 223, 223),
        )
        assertNull(MouseReports.press(x10, 0, 224, 1))
        assertNull(MouseReports.press(x10, 0, 1, 224))
    }

    @Test
    fun nothingIsSent_whenTheProgramDidNotAsk() {
        assertNull(MouseReports.press(MouseMode.OFF, 0, 1, 1))
        assertNull(MouseReports.wheel(MouseMode.OFF, true, 1, 1))
    }

    @Test
    fun nothingIsSent_inEncodingsThisAppDoesNotWrite() {
        assertNull(MouseReports.press(MouseMode(MouseTracking.CLICK, MouseEncoding.UTF8), 0, 1, 1))
        assertNull(MouseReports.press(MouseMode(MouseTracking.CLICK, MouseEncoding.URXVT), 0, 1, 1))
    }

    @Test
    fun cellsBelowOne_areRaisedToOne() {
        assertArrayEquals(ascii("\u001B[<0;1;1M"), MouseReports.press(sgr, 0, 0, -3))
    }
}
