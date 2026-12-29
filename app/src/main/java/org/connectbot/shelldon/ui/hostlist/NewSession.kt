/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import org.connectbot.data.entity.Host
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.session.SessionOrigins
import java.util.UUID

/**
 * The nickname of an extra session of a host: "alpha (2)", then "alpha (3)", the first number that no
 * running session [taken] uses.
 */
internal fun nextSessionNickname(base: String, taken: Collection<String>): String {
    var number = 2
    while ("$base ($number)" in taken) number++
    return "$base ($number)"
}

/**
 * The running sessions that are not a saved host themselves: the extra sessions of saved hosts, by the
 * host's id, and the quick connects, which are the only ones there is anything to save of.
 */
internal fun splitTemporarySessions(sessions: List<Host>, savedIds: Set<UUID>): Pair<Map<UUID, List<Host>>, List<Host>> {
    val temporary = sessions.filter { it.isTemporary && it.id !in savedIds }
    val (extra, unsaved) = temporary.partition { SessionOrigins.savedHostId(it.id) in savedIds }
    return extra.groupBy { SessionOrigins.savedHostId(it.id) } to unsaved
}

/**
 * Opens one more connection to [host], next to the one that is already open (the terminal manager
 * keeps one connection per host, so the copy is a session of its own, like quick connect).
 *
 * The copy keeps the address, login, key, jump host and every option of the host, and gets a numbered
 * nickname. It is not saved, but it stays a session of that host ([SessionOrigins]): the server is checked
 * against the host's known keys, and the host's saved password, alert choice and file transfers apply.
 * It has none of the host's tunnels: those stay with the first session, so the same local port is never
 * bound twice. The host itself is not changed.
 */
internal suspend fun TerminalManager.openNewSession(host: Host): TerminalBridge {
    val withLogin = withEffectiveLogin(host)
    val nickname = nextSessionNickname(host.nickname, bridgesFlow.value.map { it.host.nickname })
    val copy = withLogin.copy(id = UUID.randomUUID(), nickname = nickname)
    // A quick connect has no saved host to belong to. Noted before the connection starts, so that the
    // host's known keys are there for its first look at the server.
    if (!host.isTemporary || SessionOrigins.isExtraSession(host.id)) {
        SessionOrigins.link(copy.id, SessionOrigins.savedHostId(host.id))
    }
    return openTemporaryConnection(copy)
}
