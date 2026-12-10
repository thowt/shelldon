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

    /**
     * A 300 x 400 dp view showing 80 x 24 cells. It has to fit the test window, because touches outside
     * the window are never delivered. The tests do not assume a screen density: they place touches
     * as fractions of the view's size.
     */
    private fun setContent(
        mode: MouseMode = sgr,
        enabled: Boolean = true,
        enabledProvider: () -> Boolean = { enabled },
        revealBar: (() -> Unit)? = null,
    ) {
        composeTestRule.setContent {
            Box(
                Modifier
                    .size(300.dp, 400.dp)
                    .testTag("terminal")
                    .terminalMouseGestures(
                        key = Unit,
                        mode = { mode },
                        enabled = enabledProvider,
                        revealBar = { revealBar },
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

    /** Finger moves up 60% of the view's height: 7 whole steps, starting on row 21 of 24. */
    private fun swipeFingerUp() = view().performTouchInput { swipeUp(startY = height * 0.85f, endY = height * 0.25f) }

    /** Finger moves down 60% of the view's height: 7 whole steps, starting on row 4 of 24. */
    private fun swipeFingerDown() = view().performTouchInput { swipeDown(startY = height * 0.15f, endY = height * 0.75f) }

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
        swipeFingerUp()
        composeTestRule.waitForIdle()

        // 60% of 24 rows is 14.4 rows; at 2 rows per step that is 7 whole steps, on the cell where the finger began.
        assertEquals(7, count("\u001B[<65;41;21M"))
        assertEquals(0, count("\u001B[<64"))
        assertEquals(0f, childScrolled, 0f)
    }

    @Test
    fun swipeDown_scrollsTheProgramUp() {
        setContent()
        swipeFingerDown()
        composeTestRule.waitForIdle()

        assertEquals(7, count("\u001B[<64;41;4M"))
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
    fun dragAfterALongPress_extendsTheSelection_soItReachesTheTerminal() {
        setContent()
        view().performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, -60f))
            moveBy(Offset(0f, -60f))
            moveBy(Offset(0f, -60f))
            up()
        }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun selectionStartingMidGesture_stopsTheMouseLayer() {
        var active = true
        setContent(enabledProvider = { active })
        view().performTouchInput {
            down(center)
            moveBy(Offset(0f, -2f))
        }
        active = false
        view().performTouchInput {
            moveBy(Offset(0f, -60f))
            moveBy(Offset(0f, -60f))
            up()
        }
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun dragDownFromTheTopZone_bringsBackTheBar_andNeitherScrollsNorReachesTheTerminal() {
        var revealed = 0
        setContent(revealBar = { revealed++ })
        view().performTouchInput {
            down(Offset(centerX, 2f))
            moveBy(Offset(0f, height * 0.1f))
            moveBy(Offset(0f, height * 0.1f))
            moveBy(Offset(0f, height * 0.1f))
            up()
        }
        composeTestRule.waitForIdle()

        assertEquals(1, revealed)
        assertTrue(sent.isEmpty())
        assertEquals(0f, childScrolled, 0f)
    }

    @Test
    fun dragDownFromBelowTheTopZone_stillScrollsTheProgram() {
        var revealed = 0
        setContent(revealBar = { revealed++ })
        swipeFingerDown()
        composeTestRule.waitForIdle()

        assertEquals(0, revealed)
        assertEquals(7, count("\u001B[<64;41;4M"))
    }

    @Test
    fun dragDownFromTheTopZone_scrollsTheProgram_whenTheBarIsAlreadyShown() {
        setContent(revealBar = null)
        view().performTouchInput {
            down(Offset(centerX, 2f))
            moveBy(Offset(0f, height * 0.2f))
            moveBy(Offset(0f, height * 0.2f))
            moveBy(Offset(0f, height * 0.2f))
            up()
        }
        composeTestRule.waitForIdle()

        // 60% of the height is 7.2 steps of 2 rows.
        assertEquals(7, count("\u001B[<64;41;1M"))
    }

    @Test
    fun tapInTheTopZone_isStillAClick() {
        var revealed = 0
        setContent(revealBar = { revealed++ })
        view().performTouchInput { click(Offset(centerX, 2f)) }

        assertEquals(0, revealed)
        assertEquals("\u001B[<0;41;1M\u001B[<0;41;1m", sentText)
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
        swipeFingerUp()
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertEquals(1, childClicks)
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun switchedOff_getsNothing_andTheTerminalScrollsItself() {
        setContent(enabled = false)
        view().performTouchInput { click(center) }
        swipeFingerUp()
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertEquals(1, childClicks)
        assertTrue(childScrolled != 0f)
    }

    @Test
    fun encodingNotWritten_getsNothing() {
        setContent(MouseMode(MouseTracking.CLICK, MouseEncoding.URXVT))
        view().performTouchInput { click(center) }
        swipeFingerUp()
        composeTestRule.waitForIdle()

        assertTrue(sent.isEmpty())
        assertTrue(childScrolled != 0f)
    }
}
