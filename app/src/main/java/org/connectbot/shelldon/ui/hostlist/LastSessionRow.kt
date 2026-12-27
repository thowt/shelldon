/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.connectbot.R
import org.connectbot.ui.screens.hostlist.ConnectionState
import org.connectbot.ui.screens.hostlist.parseColor

/** Stable key for a [LastSession] row, also used in test tags. */
internal val LastSession.key: String
    get() = when (this) {
        is LastSession.Saved -> host.id.toString()
        is LastSession.Unsaved -> "${target.username}@${target.hostname}:${target.port}"
    }

/**
 * One row of the "Last sessions" section. Tapping connects again. The three dots, or a long-press on
 * the row, open a menu: for a saved host the same menu as its card in the host list; for a
 * quick-connect destination that is not saved yet, Save and Remove from the list (it also keeps its
 * Save button). [hostActions] is only used for a saved host. [keyExchange] is what was seen the last
 * time, shown as a badge after the time.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LastSessionRow(
    session: LastSession,
    connectionState: ConnectionState,
    onClick: () -> Unit,
    onSave: () -> Unit,
    onForget: () -> Unit,
    hostActions: HostMenuActions?,
    modifier: Modifier = Modifier,
    keyExchange: SessionKeyExchange? = null,
) {
    var showMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(20.dp)
    val optionsLabel = stringResource(R.string.button_host_options)
    val localLabel = stringResource(R.string.shelldon_local_shell)
    val title: String
    val address: String
    when (session) {
        is LastSession.Saved -> {
            title = session.host.nickname
            address = hostAddress(session.host, localLabel)
        }

        is LastSession.Unsaved -> {
            title = session.target.nickname
            address = quickTargetAddress(session.target)
        }
    }
    val ago = remember(session.lastConnectedMs) {
        DateUtils.getRelativeTimeSpanString(
            session.lastConnectedMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }

    Surface(
        shape = cardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("shelldon_last_${session.key}")
            .tapOrLongPress(
                shape = cardShape,
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    showMenu = true
                },
                longClickLabel = optionsLabel,
            ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LastSessionTile(session)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = address,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // The badge goes right after the time; on a narrow row it moves below instead of being cut off.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Text(
                        text = ago,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (keyExchange != null) {
                        KeyExchangeBadge(
                            keyExchange = keyExchange,
                            modifier = Modifier.testTag("shelldon_last_kex_${session.key}"),
                        )
                    }
                }
            }
            if (session is LastSession.Unsaved) {
                val saveDescription = stringResource(R.string.shelldon_save_session_cd, title)
                FilledTonalButton(
                    onClick = onSave,
                    modifier = Modifier
                        .semantics { contentDescription = saveDescription }
                        .testTag("shelldon_last_save_${session.key}"),
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.shelldon_save),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier.testTag("shelldon_last_menu_${session.key}"),
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = optionsLabel,
                    )
                }
                when (session) {
                    is LastSession.Saved -> if (hostActions != null) {
                        HostActionsMenu(
                            host = session.host,
                            connectionState = connectionState,
                            expanded = showMenu,
                            onDismiss = { showMenu = false },
                            actions = hostActions,
                        )
                    }

                    is LastSession.Unsaved -> DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.shelldon_save_session_cd, title)) },
                            onClick = {
                                showMenu = false
                                onSave()
                            },
                            leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.shelldon_last_session_forget)) },
                            onClick = {
                                showMenu = false
                                onForget()
                            },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            modifier = Modifier.testTag("shelldon_last_forget_${session.key}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LastSessionTile(session: LastSession) {
    val tileColor = when (session) {
        is LastSession.Saved -> parseColor(session.host.color)
        is LastSession.Unsaved -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val iconColor = if (tileColor.luminance() > 0.5f) Color(0xFF0E1411) else Color.White
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(tileColor, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (session is LastSession.Saved) Icons.Default.Dns else Icons.Default.History,
            contentDescription = null,
            tint = if (session is LastSession.Saved) iconColor else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** `user@host`, with `:port` only when it is not the SSH default. */
internal fun quickTargetAddress(target: QuickConnectTarget): String = buildString {
    if (target.username.isNotEmpty()) append(target.username).append('@')
    append(target.hostname)
    if (target.port != 22) append(':').append(target.port)
}

/** The small Save button used on a session card. */
@Composable
internal fun SaveSessionButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = description },
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(
            text = stringResource(R.string.shelldon_save),
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}
