/*
 * Shelldon SSH
 * Copyright 2027 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi") // JVM unit tests run on the desktop JDK, not on a device

package org.connectbot.shelldon.container

import android.content.res.Resources
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.HostCryptoConfig
import org.connectbot.service.PromptManager
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.exec.ExecLimits
import org.connectbot.shelldon.exec.SshExec
import org.connectbot.shelldon.ssh.ShelldonSshIdentity
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.transport.SSH
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** The app's host key verifier on a real connection whose keys the server renews again and again. */
class RekeyContainerTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun requireDocker() = LiveServer.requireDocker()
    }

    @get:Rule
    val jdkProviders = JdkProvidersRule()

    @Test
    fun aReKeyNeitherAsksNorWritesToTheTerminalAgain() {
        // The server starts a new key exchange after every 32 KiB.
        DockerSshd.start("RekeyLimit=32K").use { server ->
            runBlocking {
                withTimeout(180_000) {
                    val prompts = mock<PromptManager>()
                    val bridge = mock<TerminalBridge>()
                    val manager = mock<TerminalManager>()
                    val repository = mock<HostRepository>()
                    val resources = mock<Resources>()
                    whenever(manager.hostRepository).doReturn(repository)
                    whenever(manager.res).doReturn(resources)
                    whenever(bridge.promptManager).doReturn(prompts)
                    whenever(prompts.requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())).doReturn(true)
                    // A quick connect, the case in which the app has only the connection to remember the key by.
                    val host = Host(
                        id = UUID.randomUUID(),
                        nickname = "quick",
                        username = DockerSshd.USER,
                        hostname = server.host,
                        port = server.port,
                        isTemporary = true,
                    )
                    val appVerifier = SSH(host, bridge, manager).ConnectBotHostKeyVerifier(host)
                    val exchanges = AtomicInteger()

                    val client = SshClient(
                        SshClientConfig {
                            this.host = server.host
                            port = server.port
                            handshakeTimeoutMs = 30_000
                            cryptoPolicy(HostCryptoConfig().resolve())
                            ShelldonSshIdentity.applyTo(this)
                            autoDisconnectOnLastChannelClose = false
                            hostKeyVerifier = object : HostKeyVerifier {
                                override suspend fun verify(key: PublicKey): Boolean {
                                    exchanges.incrementAndGet()
                                    return appVerifier.verify(key)
                                }
                            }
                        },
                    )
                    try {
                        assertThat(client.connect()).isEqualTo(ConnectResult.Success)
                        assertThat(client.authenticatePassword(DockerSshd.USER, DockerSshd.PASSWORD)).isEqualTo(AuthResult.Success)
                        repeat(4) {
                            val result = SshExec.run(client, "head -c 60000 /dev/urandom | base64", ExecLimits())
                            assertThat(result.exitCode).isEqualTo(0)
                        }

                        assertThat(exchanges.get()).describedAs("key exchanges, sshd log:%n%s", server.logs()).isGreaterThan(1)
                        verify(prompts, times(1)).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
                        // The two lines of the first question about a new host, and nothing after them.
                        verify(bridge, times(2)).outputLine(anyOrNull())
                    } finally {
                        client.disconnect()
                    }
                }
            }
        }
    }
}
