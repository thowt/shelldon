/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.tunnels

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.ConnectBotDatabase
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.PortForward
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.TerminalManager
import org.connectbot.sshlib.PortForwarder
import org.connectbot.sshlib.Socks5Authenticator
import org.connectbot.sshlib.SshClient
import org.connectbot.transport.SSH
import org.connectbot.util.HostConstants
import org.connectbot.util.SecurePasswordStorage
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.util.UUID

/** A proxy that asks for a login never starts without one, and copies and deletions keep that true. */
@RunWith(RobolectricTestRunner::class)
class SocksLoginStartTest {
    private val proxy = PortForward(
        hostId = UUID(0, 1),
        nickname = "proxy",
        type = HostConstants.PORTFORWARD_DYNAMIC5,
        sourcePort = 1080,
        destAddr = SocksLogin.mark("alice"),
        destPort = 0,
    )

    private lateinit var database: ConnectBotDatabase
    private lateinit var repository: HostRepository
    private val passwords: SecurePasswordStorage = mock()

    private class ConnectedSsh(ssh: SshClient) : SSH() {
        init {
            client = ssh
            authenticated = true
        }
    }

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ConnectBotDatabase::class.java).allowMainThreadQueries().build()
        repository = HostRepository(
            context,
            database,
            database.hostDao(),
            database.portForwardDao(),
            database.knownHostDao(),
            passwords,
            CoroutineDispatchers(Dispatchers.Unconfined, Dispatchers.Unconfined, Dispatchers.Unconfined),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun withoutAReadablePasswordNothingListens() = runBlocking<Unit> {
        val client: SshClient = mock()
        val ssh = ConnectedSsh(client)
        ssh.addPortForward(proxy)

        assertThat(ssh.enablePortForward(proxy)).isFalse()

        assertThat(proxy.isEnabled()).isFalse()
        verify(client, never()).dynamicPortForward(any<InetSocketAddress>(), any<Socks5Authenticator>())
        verify(client, never()).dynamicPortForward(any<InetSocketAddress>(), isNull<Socks5Authenticator>())
    }

    @Test
    fun aForwardWithoutALoginStartsWithoutAnAuthenticator() = runBlocking<Unit> {
        val client: SshClient = mock()
        val forwarder: PortForwarder = mock()
        whenever(client.dynamicPortForward(any<InetSocketAddress>(), isNull<Socks5Authenticator>())).thenReturn(forwarder)
        val ssh = ConnectedSsh(client)
        val open = proxy.copy(destAddr = null)
        ssh.addPortForward(open)

        assertThat(ssh.enablePortForward(open)).isTrue()
        verify(client, never()).dynamicPortForward(any<InetSocketAddress>(), any<Socks5Authenticator>())
    }

    @Test
    fun withThePasswordTheProxyStartsAndAsksForIt() = runBlocking<Unit> {
        val client: SshClient = mock()
        val forwarder: PortForwarder = mock()
        whenever(client.dynamicPortForward(any<InetSocketAddress>(), any<Socks5Authenticator>())).thenReturn(forwarder)
        val manager: TerminalManager = mock()
        whenever(manager.securePasswordStorage).thenReturn(passwords)
        whenever(passwords.getPassword(proxy.id)).thenReturn("correct horse")
        val ssh = ConnectedSsh(client)
        ssh.setManager(manager)
        ssh.addPortForward(proxy)

        assertThat(ssh.enablePortForward(proxy)).isTrue()

        val authenticator = argumentCaptor<Socks5Authenticator>()
        verify(client).dynamicPortForward(any<InetSocketAddress>(), authenticator.capture())
        assertThat(authenticator.firstValue.authenticate("alice", "correct horse")).isTrue()
        assertThat(authenticator.firstValue.authenticate("alice", "guess")).isFalse()
        verify(client, never()).dynamicPortForward(any<InetSocketAddress>(), isNull<Socks5Authenticator>())
    }

    private suspend fun storedProxy(nickname: String = "jump"): Pair<Host, PortForward> {
        val host = repository.saveHost(Host(nickname = nickname, hostname = "jump.lan", username = "root"))
        return host to repository.savePortForward(proxy.copy(id = UUID.randomUUID(), hostId = host.id))
    }

    @Test
    fun deletingAForwardOrItsHostForgetsThePassword() = runBlocking<Unit> {
        val (_, first) = storedProxy()
        repository.deletePortForward(first)
        verify(passwords).deletePassword(first.id)

        val (host, second) = storedProxy("jump two")
        repository.deleteHost(host)
        verify(passwords).deletePassword(second.id)
        verify(passwords).deletePassword(host.id)
    }

    @Test
    fun aDuplicatedHostKeepsTheLoginWithItsForward() = runBlocking<Unit> {
        val (host, original) = storedProxy()
        whenever(passwords.getPassword(original.id)).thenReturn("correct horse")

        val copy = repository.duplicateHostSettings(host.id, host.copy(nickname = "jump copy"))

        val copied = repository.getPortForwardsForHost(copy.id).single()
        assertThat(SocksLogin.userOf(copied)).isEqualTo("alice")
        verify(passwords).savePassword(copied.id, "correct horse")
    }
}
