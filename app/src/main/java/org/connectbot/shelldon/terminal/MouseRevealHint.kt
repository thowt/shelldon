/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.connectbot.service.TerminalBridge

internal const val MOUSE_REVEAL_HINT_TAG = "mouse_reveal_hint"

/**
 * A small pull-down handle at the top edge of the terminal. It tells the person that a downward
 * swipe from here brings the hidden title bar back (see [terminalMouseReporting]), a gesture
 * nothing else on screen would suggest.
 *
 * It is drawn only while [visible] (title bar hidden, mouse reports on) and only while the program
 * in the terminal has asked for the mouse: in a plain shell a tap brings the bar back, so no hint
 * is needed. It takes no touches, so everything under it still gets them.
 */
@Composable
fun MouseRevealHint(
    bridge: TerminalBridge,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    val mode by bridge.mouseModes.mode.collectAsState()
    MouseRevealHandle(visible = mode.canReport, modifier = modifier)
}

@Composable
internal fun MouseRevealHandle(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) return
    Box(
        modifier = modifier
            .testTag(MOUSE_REVEAL_HINT_TAG)
            .clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .size(width = 44.dp, height = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Default.KeyboardArrowDown,
            // Decorative: the gesture has no equivalent for a screen reader, which uses its own.
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
    }
}
