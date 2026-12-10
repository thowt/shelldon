/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MouseRevealHintTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private var clicksBelow = 0

    private fun setContent(visible: Boolean) {
        composeTestRule.setContent {
            MaterialTheme {
                // Not `clickable`: that would merge the hint's semantics into this box.
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { clicksBelow++ } }) {
                    MouseRevealHandle(visible = visible, modifier = Modifier.align(Alignment.TopCenter))
                }
            }
        }
    }

    @Test
    fun shownWhenVisible() {
        setContent(visible = true)

        composeTestRule.onNodeWithTag(MOUSE_REVEAL_HINT_TAG).assertIsDisplayed()
    }

    @Test
    fun absentWhenNotVisible() {
        setContent(visible = false)

        composeTestRule.onNodeWithTag(MOUSE_REVEAL_HINT_TAG).assertDoesNotExist()
    }

    @Test
    fun takesNoTouches() {
        setContent(visible = true)

        composeTestRule.onNodeWithTag(MOUSE_REVEAL_HINT_TAG).performTouchInput { click() }

        assertEquals("the touch must reach what is under the hint", 1, clicksBelow)
    }
}
