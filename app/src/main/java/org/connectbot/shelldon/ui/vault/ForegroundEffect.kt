/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.vault

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.first

/**
 * Runs [action] each time the app is in front of the person: the screen is resumed and its window has
 * focus. Once per return to the app, not once per composition.
 *
 * It exists for the biometric prompt. The system refuses a prompt from an app that is not in the
 * foreground yet, and answers "cancelled", which the unlock screen takes for the person's own choice
 * and shows nothing. When the app comes back from the background, Compose already draws the lock
 * screen while the activity is only started, a moment before it is resumed and has focus, so a prompt
 * asked for from the first composition can be lost. Waiting for resume and focus does not depend on
 * that timing.
 *
 * [windowFocused] reads the focus of the window; tests pass their own.
 */
@Composable
internal fun ForegroundEffect(
    windowFocused: () -> Boolean = rememberWindowFocus(),
    action: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentFocus by rememberUpdatedState(windowFocused)
    val currentAction by rememberUpdatedState(action)
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { currentFocus() }.first { it }
            currentAction()
        }
    }
}

@Composable
private fun rememberWindowFocus(): () -> Boolean {
    val windowInfo = LocalWindowInfo.current
    return { windowInfo.isWindowFocused }
}
