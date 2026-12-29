/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.data

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.session.SessionOrigins
import org.connectbot.shelldon.ui.hostlist.LastSession
import org.connectbot.shelldon.ui.hostlist.QuickConnectTarget
import org.connectbot.shelldon.ui.hostlist.SessionKeyExchange
import org.connectbot.shelldon.ui.hostlist.toTemporaryHost
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class KeyExchangeMemoryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = Host.createSshHost("alpha", "alpha.example", 22, "me")
    private val target = QuickConnectTarget("root", "quick.example", 2222)
    private lateinit var memory: KeyExchangeMemory

    @Before
    fun setUp() {
        context.getSharedPreferences("shelldon_key_exchange", Context.MODE_PRIVATE).edit { clear() }
        memory = KeyExchangeMemory(context)
    }

    @Test
    fun whatAnExtraSessionNegotiatedIsTheHostsLatest() {
        val extra = host.copy(id = UUID.randomUUID(), isTemporary = true)
        SessionOrigins.link(extra.id, host.id)

        memory.note(extra, SessionKeyExchange.CLASSICAL)

        assertThat(memory.recall(LastSession.Saved(host))).isEqualTo(SessionKeyExchange.CLASSICAL)
    }

    @Test
    fun aSavedHostIsRememberedAcrossARestart() {
        assertThat(memory.recall(LastSession.Saved(host))).isNull()

        memory.note(host, SessionKeyExchange.POST_QUANTUM)

        assertThat(KeyExchangeMemory(context).recall(LastSession.Saved(host))).isEqualTo(SessionKeyExchange.POST_QUANTUM)
    }

    @Test
    fun theLatestSessionWinsAndOnlyNewsIsAnnounced() {
        memory.note(host, SessionKeyExchange.POST_QUANTUM)
        memory.note(host, SessionKeyExchange.POST_QUANTUM)
        assertThat(memory.changes.value).isEqualTo(1)

        memory.note(host, SessionKeyExchange.CLASSICAL)

        assertThat(memory.recall(LastSession.Saved(host))).isEqualTo(SessionKeyExchange.CLASSICAL)
        assertThat(memory.changes.value).isEqualTo(2)
    }

    @Test
    fun afterTheAddressIsEditedNothingIsClaimed() {
        memory.note(host, SessionKeyExchange.POST_QUANTUM)

        assertThat(memory.recall(LastSession.Saved(host.copy(hostname = "other.example")))).isNull()
        assertThat(memory.recall(LastSession.Saved(host.copy(port = 2022)))).isNull()
    }

    @Test
    fun aQuickConnectIsRememberedByItsDestinationAlsoAfterItIsSaved() {
        memory.note(target.toTemporaryHost(), SessionKeyExchange.CLASSICAL)

        assertThat(memory.recall(LastSession.Unsaved(target, 1))).isEqualTo(SessionKeyExchange.CLASSICAL)
        assertThat(memory.recall(LastSession.Unsaved(target.copy(port = 22), 1))).isNull()
        val saved = Host.createSshHost("quick", target.hostname, target.port, target.username)
        assertThat(memory.recall(LastSession.Saved(saved))).isEqualTo(SessionKeyExchange.CLASSICAL)
    }

    @Test
    fun aHostThatNoLongerUsesSshShowsNothing() {
        memory.note(host, SessionKeyExchange.POST_QUANTUM)

        assertThat(memory.recall(LastSession.Saved(host.copy(protocol = "telnet")))).isNull()
    }

    @Test
    fun noHostNameOrUserIsWrittenDown() {
        memory.note(host, SessionKeyExchange.POST_QUANTUM)
        memory.note(target.toTemporaryHost(), SessionKeyExchange.CLASSICAL)

        val stored = context.getSharedPreferences("shelldon_key_exchange", Context.MODE_PRIVATE).all.toString()

        assertThat(stored).doesNotContain("alpha.example", "quick.example", "root")
    }
}
