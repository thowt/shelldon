/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.tunnels

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.connectbot.data.EntityIds
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.PortForward
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorViewModel
import org.connectbot.util.HostConstants
import org.connectbot.util.SecurePasswordStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.util.UUID

/** The user name and password of a SOCKS forward, as the editor stores them. */
@OptIn(ExperimentalCoroutinesApi::class)
class SocksLoginEditorTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dispatchers = CoroutineDispatchers(dispatcher, dispatcher, dispatcher)
    private val repository: HostRepository = mock()
    private val passwords: SecurePasswordStorage = mock()
    private val hostId = UUID(0, 5)
    private val forwardId = UUID(0, 9)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        runBlocking { whenever(repository.savePortForward(any())).thenAnswer { it.getArgument<PortForward>(0) } }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun editor(id: UUID) = PortForwardEditorViewModel(
        SavedStateHandle(mapOf("hostId" to hostId.toString(), "forwardId" to id.toString())),
        repository,
        dispatchers,
        passwords,
    )

    private fun newProxy() = editor(EntityIds.NONE).apply {
        updateNickname("proxy")
        updateType(HostConstants.PORTFORWARD_DYNAMIC5)
        updateSourcePort("1080")
    }

    private fun storedProxy(destAddr: String?) = PortForward(
        id = forwardId,
        hostId = hostId,
        nickname = "proxy",
        type = HostConstants.PORTFORWARD_DYNAMIC5,
        sourcePort = 1080,
        destAddr = destAddr,
        destPort = 0,
    )

    private fun saved(viewModel: PortForwardEditorViewModel): PortForward = runBlocking {
        viewModel.save {}
        val captured = argumentCaptor<PortForward>()
        verify(repository).savePortForward(captured.capture())
        captured.firstValue
    }

    @Test
    fun aNewLoginNeedsAUserAndALongEnoughPassword() {
        val viewModel = newProxy()
        assertTrue(viewModel.uiState.value.canSave)

        viewModel.updateLoginEnabled(true)
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.updateLoginUser("alice")
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.updateLoginPassword("short")
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.updateLoginPassword("long enough")
        assertTrue(viewModel.uiState.value.canSave)
    }

    @Test
    fun theForwardRecordsTheUserAndThePasswordGoesToTheVault() {
        val viewModel = newProxy()
        viewModel.updateLoginEnabled(true)
        viewModel.updateLoginUser(" alice ")
        viewModel.updateLoginPassword("correct horse")

        val forward = saved(viewModel)

        assertEquals("alice", SocksLogin.userOf(forward))
        assertFalse(forward.destAddr.orEmpty().contains("correct horse"))
        verify(passwords).savePassword(forward.id, "correct horse")
    }

    @Test
    fun aGeneratedPasswordCanBeSaved() {
        val viewModel = newProxy()
        viewModel.updateLoginEnabled(true)
        viewModel.updateLoginUser("alice")
        viewModel.generateLoginPassword()

        assertTrue(viewModel.uiState.value.canSave)
        assertEquals(20, viewModel.uiState.value.loginPassword.length)
    }

    @Test
    fun anEmptyPasswordKeepsTheSavedOne() {
        runBlocking { whenever(repository.getPortForwardById(forwardId)).thenReturn(storedProxy(SocksLogin.mark("alice"))) }
        whenever(passwords.getPassword(forwardId)).thenReturn("the old one")
        val viewModel = editor(forwardId)

        assertEquals("alice", viewModel.uiState.value.loginUser)
        assertEquals("", viewModel.uiState.value.loginPassword)
        viewModel.updateNickname("renamed")
        val forward = saved(viewModel)

        assertEquals("alice", SocksLogin.userOf(forward))
        verify(passwords, never()).savePassword(any(), any())
        verify(passwords, never()).deletePassword(any())
    }

    @Test
    fun aLoginWhosePasswordIsGoneNeedsANewOne() {
        runBlocking { whenever(repository.getPortForwardById(forwardId)).thenReturn(storedProxy(SocksLogin.mark("alice"))) }
        val viewModel = editor(forwardId)

        viewModel.updateNickname("renamed")
        assertFalse(viewModel.uiState.value.canSave)
        viewModel.updateLoginPassword("a new password")
        assertTrue(viewModel.uiState.value.canSave)
    }

    @Test
    fun switchingTheLoginOffForgetsThePassword() {
        runBlocking { whenever(repository.getPortForwardById(forwardId)).thenReturn(storedProxy(SocksLogin.mark("alice"))) }
        whenever(passwords.getPassword(forwardId)).thenReturn("the old one")
        val viewModel = editor(forwardId)

        viewModel.updateLoginEnabled(false)
        val forward = saved(viewModel)

        assertNull(forward.destAddr)
        verify(passwords).deletePassword(eq(forwardId))
    }

    @Test
    fun aLocalForwardNeverGetsALogin() {
        val viewModel = newProxy()
        viewModel.updateLoginEnabled(true)
        viewModel.updateType(HostConstants.PORTFORWARD_LOCAL)
        viewModel.updateDestination("db.internal:5432")

        val forward = saved(viewModel)

        assertEquals("db.internal", forward.destAddr)
        verify(passwords, never()).savePassword(any(), any())
    }
}
