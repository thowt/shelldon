/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2026 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.connectbot.ui.screens.portforwardlist

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.connectbot.data.EntityIds
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.PortForward
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.transport.AbsTransport
import org.connectbot.util.HostConstants
import org.connectbot.util.SecurePasswordStorage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PortForwardEditorViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val dispatchers = CoroutineDispatchers(dispatcher, dispatcher, dispatcher)
    private lateinit var repository: HostRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = mock(HostRepository::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun sourceAddressOptionsMapSavedValues() {
        assertEquals(SourceAddressOption.LOCALHOST, SourceAddressOption.fromSshValue("localhost"))
        assertEquals(SourceAddressOption.ALL, SourceAddressOption.fromSshValue(""))
        assertEquals(SourceAddressOption.SPECIFIC, SourceAddressOption.fromSshValue("192.168.1.10"))
    }

    @Test
    fun newForwardSavesUntouchedDefaults() = runTest {
        val forward = PortForward(
            hostId = UUID(0, 5),
            nickname = "",
            type = HostConstants.PORTFORWARD_LOCAL,
            sourcePort = 8080,
            destAddr = "localhost",
            destPort = 80,
        )
        `when`(repository.savePortForward(any(PortForward::class.java) ?: forward)).thenAnswer { it.getArgument<PortForward>(0) }
        val viewModel = PortForwardEditorViewModel(
            SavedStateHandle(mapOf("hostId" to UUID(0, 5).toString(), "forwardId" to EntityIds.NONE.toString())),
            repository,
            dispatchers,
            mock(SecurePasswordStorage::class.java),
        )

        assertTrue(viewModel.uiState.value.hasUnsavedChanges)
        assertFalse(viewModel.uiState.value.hasEdited)
        assertTrue(viewModel.uiState.value.canSave)
        var navigated = false
        viewModel.save { navigated = true }

        val captured = ArgumentCaptor.forClass(PortForward::class.java)
        verify(repository).savePortForward(captured.capture() ?: forward)
        assertEquals(forward.copy(id = captured.value.id), captured.value)
        assertTrue(navigated)
    }

    @Test
    fun existingForwardStartsCleanAndRejectsInvalidPort() = runTest {
        val forward = PortForward(
            id = UUID(0, 9),
            hostId = UUID(0, 5),
            nickname = "web",
            type = HostConstants.PORTFORWARD_LOCAL,
            sourcePort = 8080,
            destAddr = "localhost",
            destPort = 80,
        )
        `when`(repository.getPortForwardById(UUID(0, 9))).thenReturn(forward)
        val viewModel = PortForwardEditorViewModel(
            SavedStateHandle(mapOf("hostId" to UUID(0, 5).toString(), "forwardId" to UUID(0, 9).toString())),
            repository,
            dispatchers,
            mock(SecurePasswordStorage::class.java),
        )

        assertFalse(viewModel.uiState.value.hasUnsavedChanges)
        assertEquals("web", viewModel.uiState.value.nickname)
        viewModel.updateSourcePort("0")
        assertTrue(viewModel.uiState.value.hasUnsavedChanges)
        assertTrue(viewModel.uiState.value.hasEdited)
        assertFalse(viewModel.uiState.value.canSave)
    }

    @Test
    fun updatingLiveForwardPreservesEnabledState() = runTest {
        val original = PortForward(
            id = UUID(0, 9),
            hostId = UUID(0, 5),
            nickname = "web",
            type = HostConstants.PORTFORWARD_LOCAL,
            sourcePort = 8080,
            destAddr = "localhost",
            destPort = 80,
        )
        val updated = original.copy(nickname = "web2")
        `when`(repository.getPortForwardById(UUID(0, 9))).thenReturn(original)
        `when`(repository.savePortForward(updated)).thenReturn(updated)

        val bridgeForward = original.copy()
        bridgeForward.setEnabled(true)
        val host = Host(id = UUID(0, 5), nickname = "host", protocol = "ssh", username = "user", hostname = "example.com", port = 22)
        val transport = mock(AbsTransport::class.java)
        `when`(transport.isConnected()).thenReturn(true)
        val bridge = mock(TerminalBridge::class.java)
        `when`(bridge.host).thenReturn(host)
        `when`(bridge.transport).thenReturn(transport)
        `when`(bridge.portForwards).thenReturn(listOf(bridgeForward))
        val manager = mock(TerminalManager::class.java)
        `when`(manager.bridgesFlow).thenReturn(MutableStateFlow(listOf(bridge)))

        val viewModel = PortForwardEditorViewModel(
            SavedStateHandle(mapOf("hostId" to UUID(0, 5).toString(), "forwardId" to UUID(0, 9).toString())),
            repository,
            dispatchers,
            mock(SecurePasswordStorage::class.java),
        )
        viewModel.setTerminalManager(manager)
        viewModel.updateNickname("web2")
        viewModel.save {}

        verify(transport).removePortForward(bridgeForward)
        verify(transport).addPortForward(updated)
        verify(transport).enablePortForward(updated)
    }

    private val hostA = Host(id = UUID(0, 5), nickname = "alpha", protocol = "ssh", username = "user", hostname = "a.example.com", port = 22)
    private val hostB = Host(id = UUID(0, 6), nickname = "beta", protocol = "ssh", username = "user", hostname = "b.example.com", port = 22)
    private val storedOnA = PortForward(
        id = UUID(0, 9),
        hostId = hostA.id,
        nickname = "socks",
        type = HostConstants.PORTFORWARD_DYNAMIC5,
        sourcePort = 9999,
        destAddr = null,
        destPort = 0,
    )

    private fun editorOfStoredForward() = PortForwardEditorViewModel(
        SavedStateHandle(mapOf("hostId" to hostA.id.toString(), "forwardId" to storedOnA.id.toString())),
        repository,
        dispatchers,
        mock(SecurePasswordStorage::class.java),
    )

    private fun liveBridge(host: Host, connected: Boolean, forwards: List<PortForward>): Pair<TerminalBridge, AbsTransport> {
        val transport = mock(AbsTransport::class.java)
        `when`(transport.isConnected()).thenReturn(connected)
        val bridge = mock(TerminalBridge::class.java)
        `when`(bridge.host).thenReturn(host)
        `when`(bridge.transport).thenReturn(transport)
        `when`(bridge.portForwards).thenReturn(forwards)
        return bridge to transport
    }

    private fun managerOf(vararg bridges: TerminalBridge): TerminalManager {
        val manager = mock(TerminalManager::class.java)
        `when`(manager.bridgesFlow).thenReturn(MutableStateFlow(bridges.toList()))
        return manager
    }

    @Test
    fun theHostsAreOfferedAndTheOpenedHostIsSelected() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostB, hostA))
        val viewModel = editorOfStoredForward()

        val state = viewModel.uiState.value
        assertEquals(listOf("alpha", "beta"), state.hostChoices.map { it.name })
        assertEquals(hostA.id, state.hostId)
        assertFalse(state.movesToAnotherHost)
        assertFalse(state.hasUnsavedChanges)
    }

    @Test
    fun pickingAnotherHostIsAnUnsavedChangeThatMovesTheForward() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostA, hostB))
        val viewModel = editorOfStoredForward()

        viewModel.updateHost(hostB.id)

        assertEquals(hostB.id, viewModel.uiState.value.hostId)
        assertTrue(viewModel.uiState.value.movesToAnotherHost)
        assertTrue(viewModel.uiState.value.hasUnsavedChanges)
        // Picking the first host again is not a move.
        viewModel.updateHost(hostA.id)
        assertFalse(viewModel.uiState.value.movesToAnotherHost)
    }

    @Test
    fun savingAfterPickingAnotherHostStoresTheForwardOnThatHost() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostA, hostB))
        `when`(repository.savePortForward(any(PortForward::class.java) ?: storedOnA)).thenAnswer { it.getArgument<PortForward>(0) }
        val viewModel = editorOfStoredForward()

        viewModel.updateHost(hostB.id)
        var navigated = false
        viewModel.save { navigated = true }

        val captured = ArgumentCaptor.forClass(PortForward::class.java)
        verify(repository).savePortForward(captured.capture() ?: storedOnA)
        assertEquals(storedOnA.copy(hostId = hostB.id), captured.value)
        assertTrue(navigated)
    }

    @Test
    fun aRunningForwardLeavesTheOldConnectionAndStartsOnTheNewOne() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostA, hostB))
        val moved = storedOnA.copy(hostId = hostB.id)
        `when`(repository.savePortForward(moved)).thenReturn(moved)

        val running = storedOnA.copy()
        running.setEnabled(true)
        val (bridgeA, transportA) = liveBridge(hostA, connected = true, forwards = listOf(running))
        val (bridgeB, transportB) = liveBridge(hostB, connected = true, forwards = emptyList())
        val viewModel = editorOfStoredForward()
        viewModel.setTerminalManager(managerOf(bridgeA, bridgeB))

        viewModel.updateHost(hostB.id)
        viewModel.save {}

        verify(transportA).removePortForward(running)
        verify(transportA, never()).addPortForward(any(PortForward::class.java) ?: moved)
        verify(transportB).addPortForward(moved)
        verify(transportB).enablePortForward(moved)
    }

    @Test
    fun aStoppedForwardJoinsTheNewConnectionButDoesNotStart() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostA, hostB))
        val moved = storedOnA.copy(hostId = hostB.id)
        `when`(repository.savePortForward(moved)).thenReturn(moved)

        val stopped = storedOnA.copy()
        val (bridgeA, transportA) = liveBridge(hostA, connected = true, forwards = listOf(stopped))
        val (bridgeB, transportB) = liveBridge(hostB, connected = true, forwards = emptyList())
        val viewModel = editorOfStoredForward()
        viewModel.setTerminalManager(managerOf(bridgeA, bridgeB))

        viewModel.updateHost(hostB.id)
        viewModel.save {}

        verify(transportA).removePortForward(stopped)
        verify(transportB).addPortForward(moved)
        verify(transportB, never()).enablePortForward(any(PortForward::class.java) ?: moved)
    }

    @Test
    fun aForwardMovedToAnUnconnectedHostIsOnlyRemovedFromTheOldConnection() = runTest {
        `when`(repository.getPortForwardById(storedOnA.id)).thenReturn(storedOnA)
        `when`(repository.getHosts(false)).thenReturn(listOf(hostA, hostB))
        val moved = storedOnA.copy(hostId = hostB.id)
        `when`(repository.savePortForward(moved)).thenReturn(moved)

        val running = storedOnA.copy()
        running.setEnabled(true)
        val (bridgeA, transportA) = liveBridge(hostA, connected = true, forwards = listOf(running))
        val viewModel = editorOfStoredForward()
        viewModel.setTerminalManager(managerOf(bridgeA))

        viewModel.updateHost(hostB.id)
        viewModel.save {}

        verify(transportA).removePortForward(running)
        verify(transportA, never()).addPortForward(any(PortForward::class.java) ?: moved)
    }

    @Test
    fun failedSaveKeepsDraftAndDoesNotNavigate() = runTest {
        val forward = PortForward(
            hostId = UUID(0, 5),
            nickname = "",
            type = HostConstants.PORTFORWARD_LOCAL,
            sourcePort = 8080,
            destAddr = "localhost",
            destPort = 80,
        )
        `when`(repository.savePortForward(any(PortForward::class.java) ?: forward)).thenThrow(IllegalStateException("disk failed"))
        val viewModel = PortForwardEditorViewModel(
            SavedStateHandle(mapOf("hostId" to UUID(0, 5).toString(), "forwardId" to EntityIds.NONE.toString())),
            repository,
            dispatchers,
            mock(SecurePasswordStorage::class.java),
        )

        var navigated = false
        viewModel.save { navigated = true }

        assertFalse(navigated)
        assertTrue(viewModel.uiState.value.hasUnsavedChanges)
        assertEquals("disk failed", viewModel.uiState.value.error)
    }

    @Test
    fun remoteForwardSavesSpecificSourceAddress() = runTest {
        val saved = PortForward(
            hostId = UUID(0, 5),
            nickname = "admin",
            type = HostConstants.PORTFORWARD_REMOTE,
            sourceAddr = "192.168.1.10",
            sourcePort = 2200,
            destAddr = "server.example",
            destPort = 22,
        )
        `when`(repository.savePortForward(any(PortForward::class.java) ?: saved)).thenAnswer { it.getArgument<PortForward>(0) }
        val viewModel = PortForwardEditorViewModel(
            SavedStateHandle(mapOf("hostId" to UUID(0, 5).toString(), "forwardId" to EntityIds.NONE.toString())),
            repository,
            dispatchers,
            mock(SecurePasswordStorage::class.java),
        )
        viewModel.updateNickname("admin")
        viewModel.updateType(HostConstants.PORTFORWARD_REMOTE)
        viewModel.updateSourceAddressOption(SourceAddressOption.SPECIFIC)
        viewModel.updateSpecificAddress("192.168.1.10")
        viewModel.updateSourcePort("2200")
        viewModel.updateDestination("server.example:22")

        assertTrue(viewModel.uiState.value.canSave)
        viewModel.save {}
        val captured = ArgumentCaptor.forClass(PortForward::class.java)
        verify(repository).savePortForward(captured.capture() ?: saved)
        assertEquals(saved.copy(id = captured.value.id), captured.value)
    }
}
