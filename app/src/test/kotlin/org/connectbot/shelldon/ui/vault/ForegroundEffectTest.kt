/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi")

package org.connectbot.shelldon.ui.vault

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The unlock prompt is asked for when the app is in front of the person, not before. */
@RunWith(AndroidJUnit4::class)
class ForegroundEffectTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private var focused by mutableStateOf(true)
    private var runs = 0

    private fun moveTo(state: Lifecycle.State) {
        composeTestRule.runOnUiThread { owner.registry.currentState = state }
        composeTestRule.waitForIdle()
    }

    private fun show() {
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                ForegroundEffect(windowFocused = { focused }) { runs++ }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun doesNothingWhileTheScreenIsOnlyStarted() {
        moveTo(Lifecycle.State.STARTED)
        show()

        assertEquals(0, runs)
    }

    @Test
    fun runsOnceWhenTheScreenIsResumed() {
        moveTo(Lifecycle.State.STARTED)
        show()

        moveTo(Lifecycle.State.RESUMED)

        assertEquals(1, runs)
    }

    @Test
    fun waitsForTheWindowToHaveFocus() {
        focused = false
        moveTo(Lifecycle.State.RESUMED)
        show()
        assertEquals(0, runs)

        focused = true
        composeTestRule.waitForIdle()

        assertEquals(1, runs)
    }

    @Test
    fun losingFocusLaterDoesNotRunItAgain() {
        moveTo(Lifecycle.State.RESUMED)
        show()
        assertEquals(1, runs)

        // The system prompt takes the focus while it is shown, and gives it back.
        focused = false
        composeTestRule.waitForIdle()
        focused = true
        composeTestRule.waitForIdle()

        assertEquals(1, runs)
    }

    @Test
    fun runsAgainEachTimeTheAppComesBackToTheFront() {
        moveTo(Lifecycle.State.RESUMED)
        show()
        assertEquals(1, runs)

        moveTo(Lifecycle.State.CREATED)
        assertEquals(1, runs)
        moveTo(Lifecycle.State.STARTED)
        assertEquals(1, runs)
        moveTo(Lifecycle.State.RESUMED)

        assertEquals(2, runs)
    }
}
