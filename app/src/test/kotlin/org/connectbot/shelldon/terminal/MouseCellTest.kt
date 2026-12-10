/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MouseCellTest {
    @Test
    fun topLeft_isCellOneOne() {
        assertEquals(MouseCell(1, 1), mouseCellAt(0f, 0f, 800, 480, 80, 24))
    }

    @Test
    fun cellEdges() {
        // 800 px / 80 columns = 10 px per column; 480 px / 24 rows = 20 px per row.
        assertEquals(MouseCell(1, 1), mouseCellAt(9.9f, 19.9f, 800, 480, 80, 24))
        assertEquals(MouseCell(2, 2), mouseCellAt(10f, 20f, 800, 480, 80, 24))
        assertEquals(MouseCell(41, 13), mouseCellAt(400f, 240f, 800, 480, 80, 24))
    }

    @Test
    fun bottomRight_isTheLastCell() {
        assertEquals(MouseCell(80, 24), mouseCellAt(799.9f, 479.9f, 800, 480, 80, 24))
    }

    @Test
    fun outsideTheView_isMovedToTheNearestCell() {
        assertEquals(MouseCell(1, 1), mouseCellAt(-50f, -5f, 800, 480, 80, 24))
        assertEquals(MouseCell(80, 24), mouseCellAt(800f, 480f, 800, 480, 80, 24))
        assertEquals(MouseCell(80, 24), mouseCellAt(5000f, 5000f, 800, 480, 80, 24))
    }

    @Test
    fun emptySizes_areRejected() {
        assertThrows(IllegalArgumentException::class.java) { mouseCellAt(0f, 0f, 0, 480, 80, 24) }
        assertThrows(IllegalArgumentException::class.java) { mouseCellAt(0f, 0f, 800, 480, 0, 24) }
    }
}
