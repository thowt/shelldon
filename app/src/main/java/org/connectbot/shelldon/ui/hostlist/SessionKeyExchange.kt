/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import org.connectbot.service.TerminalBridge
import org.connectbot.sshlib.ConnectionInfo
import java.util.UUID

/** What the key exchange of an open SSH session was, for the badge on its card. */
internal enum class SessionKeyExchange {
    /** A hybrid post-quantum exchange such as `mlkem768x25519-sha256`. */
    POST_QUANTUM,

    /** Any other exchange. Neutral on purpose: an old server cannot do better, and that is not an alarm. */
    CLASSICAL,
}

/**
 * The key exchange of a session, or null when there is nothing honest to say: not an SSH session
 * (Telnet, local shell, Mosh, whose SSH step only starts the server) or the handshake has not
 * finished, so nothing was negotiated yet.
 */
internal fun sessionKeyExchange(protocol: String, info: ConnectionInfo?): SessionKeyExchange? = when {
    protocol != "ssh" || info == null -> null
    info.isPostQuantumSecure -> SessionKeyExchange.POST_QUANTUM
    else -> SessionKeyExchange.CLASSICAL
}

/**
 * The key exchange of every open SSH session, by host id. A session appears in the list before its
 * handshake ends, so this looks again every second while a session is still waiting for its result and
 * every few seconds otherwise, which also follows a session that reconnects. It only runs while the
 * Hosts screen is on screen, and an unchanged result does not redraw anything.
 */
@Composable
internal fun rememberSessionKeyExchanges(bridges: List<TerminalBridge>): Map<UUID, SessionKeyExchange> {
    val result by produceState(emptyMap<UUID, SessionKeyExchange>(), bridges) {
        while (true) {
            val known = bridges.mapNotNull { bridge ->
                sessionKeyExchange(bridge.host.protocol, bridge.transport?.getSshConnectionInfo())
                    ?.let { bridge.host.id to it }
            }.toMap()
            value = known
            val waiting = bridges.any {
                it.host.protocol == "ssh" && !it.isDisconnected && it.host.id !in known
            }
            delay(if (waiting) WAITING_RECHECK_MILLIS else SETTLED_RECHECK_MILLIS)
        }
    }
    return result
}

private const val WAITING_RECHECK_MILLIS = 1_000L
private const val SETTLED_RECHECK_MILLIS = 5_000L
