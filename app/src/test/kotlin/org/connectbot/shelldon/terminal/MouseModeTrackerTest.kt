/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MouseModeTrackerTest {
    private val tracker = MouseModeTracker()

    private fun feed(text: String) = tracker.accept(text.toByteArray(Charsets.UTF_8))

    private val mode get() = tracker.mode.value

    @Test
    fun startsWithoutMouseReporting() {
        assertEquals(MouseMode.OFF, mode)
        assertFalse(mode.canReport)
    }

    @Test
    fun click_isTrackedAndReportable() {
        feed("\u001B[?1000h")
        assertEquals(MouseTracking.CLICK, mode.tracking)
        assertEquals(MouseEncoding.X10, mode.encoding)
        assertTrue(mode.canReport)
    }

    @Test
    fun tmuxStartupAndExit() {
        feed("\u001B[?1000h\u001B[?1002h\u001B[?1006h")
        assertEquals(MouseMode(MouseTracking.DRAG, MouseEncoding.SGR), mode)

        feed("\u001B[?1006l\u001B[?1002l\u001B[?1000l")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun severalModesInOneSequence() {
        feed("\u001B[?1000;1006h")
        assertEquals(MouseMode(MouseTracking.CLICK, MouseEncoding.SGR), mode)
    }

    @Test
    fun lastTrackingModeWins_andResettingAnyOfThemSwitchesTrackingOff() {
        feed("\u001B[?1003h")
        assertEquals(MouseTracking.MOVE, mode.tracking)
        feed("\u001B[?1002h")
        assertEquals(MouseTracking.DRAG, mode.tracking)
        feed("\u001B[?1000l")
        assertEquals(MouseTracking.NONE, mode.tracking)
    }

    @Test
    fun encodingsThisAppDoesNotWrite_areNotReportable() {
        feed("\u001B[?1000h\u001B[?1015h")
        assertEquals(MouseEncoding.URXVT, mode.encoding)
        assertFalse(mode.canReport)

        feed("\u001B[?1005h")
        assertEquals(MouseEncoding.UTF8, mode.encoding)
        assertFalse(mode.canReport)

        feed("\u001B[?1006h")
        assertTrue(mode.canReport)
    }

    @Test
    fun sequenceSplitAtEveryByteBoundary_isStillRead() {
        val text = "ab\u001B[?1000;1006hcd"
        val bytes = text.toByteArray()
        for (cut in 0..bytes.size) {
            val t = MouseModeTracker()
            t.accept(bytes.copyOfRange(0, cut))
            t.accept(bytes.copyOfRange(cut, bytes.size))
            assertEquals("cut at $cut", MouseMode(MouseTracking.CLICK, MouseEncoding.SGR), t.mode.value)
        }
    }

    @Test
    fun fullReset_switchesEverythingOff() {
        feed("\u001B[?1000h\u001B[?1006h")
        feed("\u001Bc")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun softReset_switchesEverythingOff() {
        feed("\u001B[?1000h\u001B[?1006h")
        feed("\u001B[!p")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun otherSequences_areIgnored() {
        feed("\u001B[31m\u001B[?25h\u001B[?1049h\u001B[1000h\u001B[?1000\$p\u001B[2J")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun plainTextThatLooksLikeASequence_isIgnored() {
        feed("[?1000h and ?1000h and \u001B?1000h")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun cancelAbortsASequence() {
        feed("\u001B[?1000\u0018h")
        assertEquals(MouseMode.OFF, mode)
        feed("\u001B[?1000\u001Ah")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun escapeInsideASequence_startsANewOne() {
        feed("\u001B[?10\u001B[?1000h")
        assertEquals(MouseTracking.CLICK, mode.tracking)
    }

    @Test
    fun textInsideStrings_isSkipped() {
        feed("\u001B]0;[?1000h\u0007")
        feed("\u001BP1;2;3q?1000h\u001B\\")
        feed("\u001B_data[?1006h\u001B\\")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun sequencesAfterStrings_areRead() {
        feed("\u001B]0;title\u0007\u001B[?1000h")
        assertEquals(MouseTracking.CLICK, mode.tracking)
        feed("\u001B[?1000l")
        feed("\u001B]2;title\u001B\\\u001B[?1002h")
        assertEquals(MouseTracking.DRAG, mode.tracking)
    }

    @Test
    fun escapeThatEndsAStringWithoutStartingST_beginsANewSequence() {
        feed("\u001B]0;title\u001B[?1000h")
        assertEquals(MouseTracking.CLICK, mode.tracking)
    }

    @Test
    fun hugeNumbers_doNotOverflowOrMatch() {
        feed("\u001B[?99999999999999999999h")
        feed("\u001B[?4294968296h") // 2^32 + 1000
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun tooManyParameters_areDroppedWithoutFailing() {
        val many = (1..40).joinToString(";") { "9$it" }
        feed("\u001B[?${many};1000h")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun reset_forgetsModeAndHalfReadSequence() {
        feed("\u001B[?1000h\u001B[?10")
        tracker.reset()
        assertEquals(MouseMode.OFF, mode)
        feed("00h")
        assertEquals(MouseMode.OFF, mode)
    }

    @Test
    fun acceptsARangeOfTheBuffer() {
        val bytes = "xx\u001B[?1000hyy".toByteArray()
        tracker.accept(bytes, 0, 2)
        assertEquals(MouseMode.OFF, mode)
        tracker.accept(bytes, 2, bytes.size - 2)
        assertEquals(MouseTracking.CLICK, mode.tracking)
    }
}
