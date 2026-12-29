/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.data

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.session.SessionOrigins
import org.connectbot.shelldon.ui.hostlist.LastSession
import org.connectbot.shelldon.ui.hostlist.QuickConnectTarget
import org.connectbot.shelldon.ui.hostlist.SessionKeyExchange
import org.connectbot.shelldon.ui.hostlist.asTarget
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What the key exchange was the last time a session was opened, so "Last sessions" can still show it
 * without a connection. A destination is stored only as a fingerprint next to one word, so a host
 * that is deleted or removed from the list leaves no name behind here.
 *
 * A saved host is told apart by its id and where it points: after its address or port is edited,
 * what was seen at the old one is no longer shown.
 */
@Singleton
class KeyExchangeMemory @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _changes = MutableStateFlow(0)

    /** Counts up when something new was noted, so a screen knows to look again. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** Notes what a session to [host] just negotiated. A temporary host is a quick connect. */
    @Synchronized
    fun note(host: Host, keyExchange: SessionKeyExchange) {
        val owner = SessionOrigins.savedHost(host)
        val key = if (owner.isTemporary) quickKey(owner.asTarget()) else savedKey(owner)
        if (prefs.getString(key, null) == keyExchange.name) return
        prefs.edit { putString(key, keyExchange.name) }
        _changes.update { it + 1 }
    }

    /** The last known key exchange of a "Last sessions" row, or null if none was seen. */
    fun recall(session: LastSession): SessionKeyExchange? = when (session) {
        is LastSession.Unsaved -> read(quickKey(session.target))

        is LastSession.Saved -> session.host.takeIf { it.protocol == "ssh" }?.let {
            // A host saved from a quick connect has nothing under its own id until it is opened again.
            read(savedKey(it)) ?: read(quickKey(it.asTarget()))
        }
    }

    private fun read(key: String): SessionKeyExchange? {
        val name = prefs.getString(key, null) ?: return null
        return SessionKeyExchange.entries.firstOrNull { it.name == name }
    }

    private fun savedKey(host: Host) = "saved:${host.id}:${fingerprint(host.hostname, host.port.toString())}"

    private fun quickKey(target: QuickConnectTarget) = "quick:${fingerprint(target.username, target.hostname, target.port.toString())}"

    private fun fingerprint(vararg parts: String): String = MessageDigest.getInstance("SHA-256")
        .digest(parts.joinToString("\t").toByteArray())
        .joinToString("") { it.toUByte().toString(16).padStart(2, '0') }

    private companion object {
        const val PREFS_NAME = "shelldon_key_exchange"
    }
}
