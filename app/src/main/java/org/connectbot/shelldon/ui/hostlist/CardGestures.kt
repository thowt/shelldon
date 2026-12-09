/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role

/**
 * Tap and long-press on a list card, drawn on a plain [androidx.compose.material3.Surface] because
 * `Surface(onClick)` has no long-press. The press ripple is clipped to [shape] first, otherwise it
 * would be drawn with square corners over the rounded card.
 *
 * [onLongClick] is null when the card has no long-press action (for example while a host is being
 * picked for a launcher shortcut); then only the tap is wired. [longClickLabel] is what TalkBack
 * offers in its actions menu next to "double tap and hold".
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.tapOrLongPress(
    shape: Shape,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    longClickLabel: String?,
): Modifier = clip(shape).combinedClickable(
    role = Role.Button,
    onClick = onClick,
    onLongClick = onLongClick,
    onLongClickLabel = if (onLongClick != null) longClickLabel else null,
)
