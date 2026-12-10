/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

/** A terminal cell, 1-based as mouse reports count them. */
data class MouseCell(val column: Int, val row: Int)

/**
 * The cell under a touch at ([x], [y]) in a terminal view of [width] by [height] pixels that shows
 * [columns] by [rows] cells. The grid is spread over the whole view, which is off by less than one
 * cell at the far edges because the view is rarely an exact multiple of the cell size. A touch
 * outside the view is moved to the nearest cell.
 */
fun mouseCellAt(x: Float, y: Float, width: Int, height: Int, columns: Int, rows: Int): MouseCell {
    require(width > 0 && height > 0 && columns > 0 && rows > 0) { "Sizes must be positive" }
    val column = (x * columns / width).toInt().coerceIn(0, columns - 1)
    val row = (y * rows / height).toInt().coerceIn(0, rows - 1)
    return MouseCell(column + 1, row + 1)
}
