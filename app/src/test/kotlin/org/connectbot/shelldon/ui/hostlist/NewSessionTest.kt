/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.connectbot.data.entity.Host
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.session.SessionOrigins
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import java.util.UUID

class NewSessionTest {
    private val host = Host(
        id = UUID(0, 1),
        nickname = "alpha",
        protocol = "ssh",
        username = "user",
        hostname = "a.example.com",
        port = 2222,
    )

    private fun bridgeOf(host: Host): TerminalBridge = mock { on { this.host } doReturn host }

    @Test
    fun theSecondSessionIsNumberedTwo() {
        assertEquals("alpha (2)", nextSessionNickname("alpha", emptyList()))
        assertEquals("alpha (2)", nextSessionNickname("alpha", listOf("alpha", "beta")))
    }

    @Test
    fun theNextFreeNumberIsUsed() {
        assertEquals("alpha (3)", nextSessionNickname("alpha", listOf("alpha", "alpha (2)")))
        assertEquals("alpha (2)", nextSessionNickname("alpha", listOf("alpha", "alpha (3)")))
    }

    @Test
    fun aNewSessionIsACopyOfTheHostWithAnIdAndNicknameOfItsOwn() = runTest {
        // Everything a stub returns is built before the stubbing starts: creating a mock while another
        // one is half stubbed makes Mockito fail.
        val opened = bridgeOf(host.copy(id = UUID(0, 2), nickname = "alpha (2)"))
        val running = MutableStateFlow(listOf(bridgeOf(host)))
        val withLogin = host.copy(username = "inherited")
        val manager = mock<TerminalManager> {
            onBlocking { withEffectiveLogin(host) } doReturn withLogin
            on { bridgesFlow } doReturn running
            on { openTemporaryConnection(any()) } doReturn opened
        }

        val bridge = manager.openNewSession(host)

        val captured = argumentCaptor<Host>()
        verify(manager).openTemporaryConnection(captured.capture())
        val copy = captured.firstValue
        assertSame(opened, bridge)
        assertNotEquals(host.id, copy.id)
        assertEquals("alpha (2)", copy.nickname)
        // The login the host gets from its folder or identity is what the copy connects with.
        assertEquals("inherited", copy.username)
        assertEquals(host.hostname, copy.hostname)
        assertEquals(host.port, copy.port)
        assertEquals(host.protocol, copy.protocol)
        // Known server keys, the saved password and the alert choice stay the host's.
        assertEquals(host.id, SessionOrigins.savedHostId(copy.id))
    }

    @Test
    fun aSessionOpenedFromAnExtraSessionBelongsToTheSameHost() = runTest {
        val extra = host.copy(id = UUID.randomUUID(), nickname = "alpha (2)", isTemporary = true)
        SessionOrigins.link(extra.id, host.id)
        val running = MutableStateFlow(listOf(bridgeOf(extra)))
        val opened = bridgeOf(host.copy(id = UUID(0, 3)))
        val manager = mock<TerminalManager> {
            onBlocking { withEffectiveLogin(extra) } doReturn extra
            on { bridgesFlow } doReturn running
            on { openTemporaryConnection(any()) } doReturn opened
        }

        manager.openNewSession(extra)

        val captured = argumentCaptor<Host>()
        verify(manager).openTemporaryConnection(captured.capture())
        assertEquals(host.id, SessionOrigins.savedHostId(captured.firstValue.id))
    }

    @Test
    fun anotherSessionOfAQuickConnectBelongsToNoHost() = runTest {
        val quick = host.copy(id = UUID.randomUUID(), isTemporary = true)
        val running = MutableStateFlow(listOf(bridgeOf(quick)))
        val opened = bridgeOf(quick)
        val manager = mock<TerminalManager> {
            onBlocking { withEffectiveLogin(quick) } doReturn quick
            on { bridgesFlow } doReturn running
            on { openTemporaryConnection(any()) } doReturn opened
        }

        manager.openNewSession(quick)

        val captured = argumentCaptor<Host>()
        verify(manager).openTemporaryConnection(captured.capture())
        assertFalse(SessionOrigins.isExtraSession(captured.firstValue.id))
    }

    @Test
    fun onlyAQuickConnectIsLeftToSave_extraSessionsGoWithTheirHost() {
        val first = host.copy(id = UUID.randomUUID())
        val extra = first.copy(id = UUID.randomUUID(), nickname = "alpha (2)", isTemporary = true)
        val quick = host.copy(id = UUID.randomUUID(), nickname = "root@10.0.0.9", isTemporary = true)
        SessionOrigins.link(extra.id, first.id)

        val (extras, unsaved) = splitTemporarySessions(listOf(first, extra, quick), setOf(first.id))

        assertEquals(mapOf(first.id to listOf(extra)), extras)
        assertEquals(listOf(quick), unsaved)
    }

    @Test
    fun anExtraSessionOfAHostThatIsGoneCanStillBeSeenAndSaved() {
        val extra = host.copy(id = UUID.randomUUID(), isTemporary = true)
        SessionOrigins.link(extra.id, UUID.randomUUID())

        val (extras, unsaved) = splitTemporarySessions(listOf(extra), emptySet())

        assertTrue(extras.isEmpty())
        assertEquals(listOf(extra), unsaved)
    }

    @Test
    fun aThirdSessionGetsTheNextNumber() = runTest {
        val running = MutableStateFlow(listOf(bridgeOf(host), bridgeOf(host.copy(id = UUID(0, 2), nickname = "alpha (2)"))))
        val opened = bridgeOf(host.copy(id = UUID(0, 3), nickname = "alpha (3)"))
        val manager = mock<TerminalManager> {
            onBlocking { withEffectiveLogin(host) } doReturn host
            on { bridgesFlow } doReturn running
            on { openTemporaryConnection(any()) } doReturn opened
        }

        manager.openNewSession(host)

        val captured = argumentCaptor<Host>()
        verify(manager).openTemporaryConnection(captured.capture())
        assertEquals("alpha (3)", captured.firstValue.nickname)
    }
}
