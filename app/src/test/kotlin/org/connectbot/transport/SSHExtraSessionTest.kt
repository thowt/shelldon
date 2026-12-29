/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.transport

import android.content.res.Resources
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.KnownHost
import org.connectbot.service.PromptManager
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.session.SessionOrigins
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SshClient
import org.connectbot.util.SecurePasswordStorage
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

/** An extra session ("New session") is still its saved host to everything that protects the connection. */
class SSHExtraSessionTest {
    private val saved = Host(id = UUID.randomUUID(), nickname = "alpha", username = "user", hostname = "a.example.com", port = 2222)
    private val extra = saved.copy(id = UUID.randomUUID(), nickname = "alpha (2)", isTemporary = true)

    private val savedKey = PublicKey("ssh-ed25519", byteArrayOf(1, 2, 3, 4))
    private val otherKey = PublicKey("ssh-ed25519", byteArrayOf(5, 6, 7, 8))

    private val repository = mock<HostRepository>()
    private val storage = mock<SecurePasswordStorage>()
    private val resources = mock<Resources>()
    private val manager = mock<TerminalManager>()
    private val prompts = mock<PromptManager>()
    private val bridge = mock<TerminalBridge>()
    private val client = mock<SshClient>()

    @Before
    fun setUp() {
        SessionOrigins.link(extra.id, saved.id)
        whenever(manager.hostRepository).doReturn(repository)
        whenever(manager.securePasswordStorage).doReturn(storage)
        whenever(manager.res).doReturn(resources)
        whenever(bridge.promptManager).doReturn(prompts)
    }

    private fun knownKeyOfSavedHost() {
        val known = KnownHost(
            hostId = saved.id,
            hostname = saved.hostname,
            port = saved.port,
            hostKeyAlgo = savedKey.type,
            hostKey = savedKey.encoded,
        )
        whenever(repository.getKnownHostsForHostBlocking(saved.id)).doReturn(listOf(known))
    }

    private suspend fun answerQuestions(answer: Boolean) {
        whenever(prompts.requestBooleanPrompt(anyOrNull(), any())).doReturn(answer)
        whenever(prompts.requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())).doReturn(answer)
    }

    private fun verifier(host: Host) = SSH(host, bridge, manager).ConnectBotHostKeyVerifier(host)

    private fun ofSavedHost() = argThat<Host> { id == saved.id && !isTemporary }

    @Test
    fun theSavedHostsKeyIsAcceptedWithoutAQuestion() = runTest {
        knownKeyOfSavedHost()
        answerQuestions(false)

        assertThat(verifier(extra).verify(savedKey)).isTrue()

        verify(prompts, never()).requestBooleanPrompt(anyOrNull(), any())
        verify(prompts, never()).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
    }

    @Test
    fun aChangedKeyGetsTheChangedKeyWarningAndIsRefused() = runTest {
        knownKeyOfSavedHost()
        answerQuestions(false)

        assertThat(verifier(extra).verify(otherKey)).isFalse()

        // The warning's own question, not the one for a host seen for the first time.
        verify(prompts).requestBooleanPrompt(anyOrNull(), any())
        verify(prompts, never()).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
        verify(repository, never()).saveKnownHostBlocking(any(), any(), any(), any(), any())
    }

    @Test
    fun aKeyAcceptedForTheFirstTimeIsStoredForTheSavedHost() = runTest {
        answerQuestions(true)

        assertThat(verifier(extra).verify(savedKey)).isTrue()

        verify(repository).saveKnownHostBlocking(ofSavedHost(), eq(saved.hostname), eq(saved.port), eq(savedKey.type), eq(savedKey.encoded))
    }

    @Test
    fun keyUpdatesFromTheServerGoToTheSavedHost() = runTest {
        verifier(extra).addKeys(listOf(otherKey))
        verifier(extra).removeKeys(listOf(savedKey))

        verify(repository).saveKnownHostBlocking(ofSavedHost(), eq(saved.hostname), eq(saved.port), eq(otherKey.type), eq(otherKey.encoded))
        verify(repository).removeKnownHostBlocking(eq(saved.id), eq(savedKey.type), eq(savedKey.encoded))
    }

    @Test
    fun aQuickConnectStaysAHostOfItsOwn() = runTest {
        val quick = saved.copy(id = UUID.randomUUID(), isTemporary = true)
        knownKeyOfSavedHost()
        answerQuestions(true)

        assertThat(verifier(quick).verify(otherKey)).isTrue()

        verify(prompts).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
        verify(repository).saveKnownHostBlocking(
            argThat<Host> { id == quick.id && isTemporary },
            any(),
            any(),
            any(),
            any(),
        )
    }

    @Test
    fun theSavedHostsKnownAlgorithmsAreAskedForFirst() {
        whenever(repository.getHostKeyAlgorithmsForHostBlocking(saved.id)).doReturn(listOf("ecdsa-sha2-nistp256"))

        val preferred = SSH(extra, bridge, manager).preferredHostKeyAlgorithms(extra, "ssh-ed25519,ecdsa-sha2-nistp256")

        assertThat(preferred).isEqualTo("ecdsa-sha2-nistp256,ssh-ed25519")
    }

    @Test
    fun theSavedHostsPasswordIsUsed() = runTest {
        whenever(storage.getPassword(saved.id)).doReturn("saved")
        lateinit var handler: AuthHandler
        client.stub {
            onBlocking { authenticate(any(), any<AuthHandler>()) } doAnswer {
                handler = it.getArgument(1)
                AuthResult.Failure(emptySet())
            }
        }

        ExtraSsh().authenticate()

        assertThat(handler.onPasswordNeeded()).isEqualTo("saved")
    }

    private inner class ExtraSsh : SSH() {
        init {
            client = this@SSHExtraSessionTest.client
            host = extra
            bridge = this@SSHExtraSessionTest.bridge
            manager = this@SSHExtraSessionTest.manager
            connected = true
        }
    }
}
