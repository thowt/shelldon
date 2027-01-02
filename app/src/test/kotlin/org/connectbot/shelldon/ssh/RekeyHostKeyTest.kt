/*
 * Shelldon SSH
 * Copyright 2027 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ssh

import android.content.res.Resources
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.KnownHost
import org.connectbot.service.PromptManager
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.sshlib.PublicKey
import org.connectbot.transport.SSH
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

/**
 * The library verifies the host key at every key exchange, not only the first. A re-key of a running session
 * must neither write into the terminal nor ask again; a key that differs is still checked in full.
 */
class RekeyHostKeyTest {
    private val host = Host(id = UUID.randomUUID(), nickname = "alpha", username = "user", hostname = "a.example.com", port = 22)
    private val key = PublicKey("ssh-ed25519", byteArrayOf(1, 2, 3, 4))
    private val otherKey = PublicKey("ssh-ed25519", byteArrayOf(5, 6, 7, 8))

    private val repository = mock<HostRepository>()
    private val resources = mock<Resources>()
    private val manager = mock<TerminalManager>()
    private val prompts = mock<PromptManager>()
    private val bridge = mock<TerminalBridge>()

    @Before
    fun setUp() {
        whenever(manager.hostRepository).doReturn(repository)
        whenever(manager.res).doReturn(resources)
        whenever(bridge.promptManager).doReturn(prompts)
    }

    private fun knownKey() {
        val known = KnownHost(hostId = host.id, hostname = host.hostname, port = host.port, hostKeyAlgo = key.type, hostKey = key.encoded)
        whenever(repository.getKnownHostsForHostBlocking(host.id)).doReturn(listOf(known))
    }

    private suspend fun answerQuestions(answer: Boolean) {
        whenever(prompts.requestBooleanPrompt(anyOrNull(), any())).doReturn(answer)
        whenever(prompts.requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())).doReturn(answer)
    }

    private fun verifier(of: Host = host) = SSH(of, bridge, manager).ConnectBotHostKeyVerifier(of)

    @Test
    fun aKnownKeyIsAnnouncedOncePerConnection() = runTest {
        knownKey()
        val verifier = verifier()

        repeat(3) { assertThat(verifier.verify(key)).isTrue() }

        verify(bridge, times(1)).outputLine(anyOrNull())
    }

    @Test
    fun anUnsavedSessionIsNotAskedAboutItsKeyAgain() = runTest {
        // Quick connect: nothing is stored for it, so only the connection itself remembers the answer.
        answerQuestions(true)
        val verifier = verifier(host.copy(isTemporary = true))

        repeat(3) { assertThat(verifier.verify(key)).isTrue() }

        verify(prompts, times(1)).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
    }

    @Test
    fun anotherKeyAtALaterExchangeIsStillChecked() = runTest {
        knownKey()
        answerQuestions(false)
        val verifier = verifier()

        assertThat(verifier.verify(key)).isTrue()
        assertThat(verifier.verify(otherKey)).isFalse()

        verify(prompts, times(1)).requestBooleanPrompt(anyOrNull(), any())
    }

    @Test
    fun aRefusedKeyIsNotRemembered() = runTest {
        answerQuestions(false)
        val verifier = verifier()

        assertThat(verifier.verify(key)).isFalse()
        assertThat(verifier.verify(key)).isFalse()

        verify(prompts, times(2)).requestHostKeyFingerprintPrompt(any(), any(), any(), any(), any(), any(), any(), any())
    }

    @Test
    fun aNewConnectionChecksAgain() = runTest {
        knownKey()

        assertThat(verifier().verify(key)).isTrue()
        assertThat(verifier().verify(key)).isTrue()

        verify(bridge, times(2)).outputLine(anyOrNull())
    }
}
