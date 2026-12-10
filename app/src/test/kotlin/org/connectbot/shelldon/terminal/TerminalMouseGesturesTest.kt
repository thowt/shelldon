/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TerminalMouseGesturesTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val sgr = MouseMode(MouseTracking.DRAG, MouseEncoding.SGR)
    private val sent = mutableListOf<ByteArray>()
    private var childClicks = 0
    private var childScrolled = 0f

    /** What was sent, as one string, so a test can count the reports in it. */
    private val sentText get() = sent.joinToString("") { it.toString(Charsets.US_ASCII) }

    private fun count(report: String) = sentText.split(report).size - 1

    /** A 400 x 800 px view (density 1 in these tests) showing 80 x 24 cells: 5 x 33.33 px each. */
    private fun setContent(mode: MouseMode = sgr, enabled: Boolean = true) {
        composeTestRule.setContent {
            Box(
                Modifier
                    .size(400.dp, 800.dp)
                    .testTag("terminal")
                    .terminalMouseGestures(
                        key = Unit,
                        mode = { mode },
                        enabled = { enabled },
                        grid = { 80 to 24 },
                        send = { sent += it },
                    ),
            ) {
                // Stands in for the terminal's own gestures underneath.
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable { childClicks++ }
                        .scrollable(
                            state = rememberScrollableState { delta ->
                                childScrolled += delta
                                delta
                            },
                            orientation = Orientation.Vertical,
                        ),
                )
            }
        }
    }

    private fun view() = composeTestRule.onNodeWithTag("terminal")

    @Test
    fun tap_sendsAClickOnThatCell_andStillReachesTheTerminal() {
        setContent()
        val size = view().fetchSemanticsNode().size
        view().performTouchInput { click(Offset(size.width / 2f, size.height / 2f)) }

        // Column 41 of 80 and row 13 of 24 are the cell in the middle.
        assertEquals("\u001B[<0;41;13M\u001B[<0;41;13m", sentText)
        assertEquals(1, childClicks)
    }

    @Test
    fun tap_inX10Encoding_sendsTheOriginalForm() {
        setContent(MouseMode(MouseTracking.CLICK, MouseEncoding.X10))
        view().performTouchInput { click(Offset(2f, 2f)) }

        assertEquals(2, sent.size)
        assertEquals(listOf<Byte>(0x1B, '['.code.toByte(), 'M'.code.toByte(), 32, 33, 33), sent[0].toList())
        assertEquals(listOf<Byte>(0x1B, '['.code.toByte(), 'M'.code.toByte(), 35, 33, 33), sent[1].toList())
    }

    @Test
    fun swipeUp_scrollsTheProgramDown_andIsNotPassedOn() {
        setContent()
        view().performTouchInput { swipeUp(startY = 700f, endY = 250f) }
        composeTestRule.waitForIdle()

        // 450 px at 2 lines (66.7 px) per step is 6 whole steps, on the cell where the finger began.
        assertEquals(6, count("\u001B[<65;41;22M"))
        assertEquals(0, count("\u001B[<64"))
        assertEquals(0f, childScrolled, 0f)
    }

    @Test
    fun swipeDown_scrollsTheProgramUp() {
        setContent()
        view().performTouchInput { swipeDown(startY = 100f, endY = 550f) }
        composeTestRule.waitForIdle()

        assertEquals(6, count("\u001B[<64;41;4M"))
        assertEquals(0, count("\u001B[<65"))
        assertEquals(0f, childScrolled, 0f)
    }

    @Test
    fun longPress_isLeftAlone() {
        setContent()
        view().performTouchInput { longClick() }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun horizontalSwipe_isLeftAlone() {
        setContent()
        view().performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
    }

    @Test
    fun programWithoutMouse_getsNothing_andTheTerminalScrollsItself() {
        setContent(MouseMode.OFF)
        view().performTouchInput { click(center) }
        view().performTouchInput { swipeUp(startY = 700f, endY = 250f) }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertEquals(1, childClicks)
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun switchedOff_getsNothing_andTheTerminalScrollsItself() {
        setContent(enabled = false)
        view().performTouchInput { click(center) }
        view().performTouchInput { swipeUp(startY = 700f, endY = 250f) }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertEquals(1, childClicks)
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun encodingNotWritten_getsNothing() {
        setContent(MouseMode(MouseTracking.CLICK, MouseEncoding.URXVT))
        view().performTouchInput { click(center) }
        view().performTouchInput { swipeUp(startY = 700f, endY = 250f) }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertTrue(childScrolled != 0f)
    }
}
