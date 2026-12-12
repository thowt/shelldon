/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import org.connectbot.data.entity.Host
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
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
 * Opens one more connection to [host], next to the one that is already open (the terminal manager
 * keeps one connection per host, so the copy is a session of its own, like quick connect).
 *
 * The copy keeps the address, login, key, jump host and every option of the host, and gets a numbered
 * nickname. It is not saved, and it has none of the host's tunnels: those stay with the first session, so
 * the same local port is never bound twice. The host itself is not changed.
 */
internal suspend fun TerminalManager.openNewSession(host: Host): TerminalBridge {
    val withLogin = withEffectiveLogin(host)
    val nickname = nextSessionNickname(host.nickname, bridgesFlow.value.map { it.host.nickname })
    return openTemporaryConnection(withLogin.copy(id = UUID.randomUUID(), nickname = nickname))
}
