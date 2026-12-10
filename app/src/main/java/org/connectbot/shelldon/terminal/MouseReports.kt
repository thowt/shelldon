/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

/**
 * Writes the byte sequences a terminal sends to a program that asked for mouse reports (xterm
 * "ctlseqs", Mouse Tracking). Cells are 1-based, as in the protocol. Every function returns null
 * when nothing may be sent: the program has not asked for reports, or wants an encoding this app
 * does not write, or (X10 only) the cell is past what one byte can hold.
 */
object MouseReports {
    const val BUTTON_LEFT = 0

    private const val WHEEL_UP = 64
    private const val WHEEL_DOWN = 65
    private const val X10_RELEASE = 3
    private const val X10_OFFSET = 32
    private const val X10_LAST_CELL = 223

    fun press(mode: MouseMode, button: Int, column: Int, row: Int): ByteArray? = encode(mode, button, column, row, release = false)

    fun release(mode: MouseMode, button: Int, column: Int, row: Int): ByteArray? = encode(mode, button, column, row, release = true)

    /** One wheel step. Wheel reports are presses only; there is no release. */
    fun wheel(mode: MouseMode, up: Boolean, column: Int, row: Int): ByteArray? = encode(mode, if (up) WHEEL_UP else WHEEL_DOWN, column, row, release = false)

    private fun encode(mode: MouseMode, button: Int, column: Int, row: Int, release: Boolean): ByteArray? {
        if (!mode.canReport) return null
        val x = column.coerceAtLeast(1)
        val y = row.coerceAtLeast(1)
        return when (mode.encoding) {
            MouseEncoding.SGR -> "\u001B[<$button;$x;${y}${if (release) 'm' else 'M'}".toByteArray(Charsets.US_ASCII)

            MouseEncoding.X10 -> {
                if (x > X10_LAST_CELL || y > X10_LAST_CELL) return null
                val code = if (release) X10_RELEASE else button
                byteArrayOf(
                    0x1B,
                    '['.code.toByte(),
                    'M'.code.toByte(),
                    (code + X10_OFFSET).toByte(),
                    (x + X10_OFFSET).toByte(),
                    (y + X10_OFFSET).toByte(),
                )
            }

            else -> null
        }
    }
}
