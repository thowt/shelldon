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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.data.EntityIds
import org.connectbot.data.HostRepository
import org.connectbot.data.entity.PortForward
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.tunnels.ForwardBind
import org.connectbot.shelldon.tunnels.SocksLogin
import org.connectbot.shelldon.tunnels.TunnelBoard
import org.connectbot.shelldon.tunnels.TunnelHostChoice
import org.connectbot.util.HostConstants
import org.connectbot.util.SecurePasswordStorage
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

data class PortForwardEditorUiState(
    val forwardId: UUID = EntityIds.NONE,
    /** The host the forward belongs to: the one it was opened from, until another is picked. */
    val hostId: UUID = EntityIds.NONE,
    /** The host the forward was opened from. */
    val originalHostId: UUID = EntityIds.NONE,
    /** Hosts a forward can be put on; empty until loaded. */
    val hostChoices: List<TunnelHostChoice> = emptyList(),
    val nickname: String = "",
    val type: String = HostConstants.PORTFORWARD_LOCAL,
    val sourcePort: String = "",
    val sourceAddressOption: SourceAddressOption = SourceAddressOption.LOCALHOST,
    val specificAddress: String = "",
    val destination: String = "",
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val hasUnsavedChanges: Boolean = false,
    val hasEdited: Boolean = false,
    val error: String? = null,
    /** The person confirmed that a listen address other than this phone's loopback is meant. */
    val lanAcknowledged: Boolean = false,
    /** A dynamic forward that asks its clients for a user name and password. */
    val loginEnabled: Boolean = false,
    val loginUser: String = "",
    /** A new password; empty keeps the saved one. */
    val loginPassword: String = "",
    /** The forward already has a password that can be read. */
    val hasStoredPassword: Boolean = false,
) {
    val isRemote: Boolean get() = type == HostConstants.PORTFORWARD_REMOTE

    /** A stored forward that is being put on another host. */
    val movesToAnotherHost: Boolean get() = forwardId != EntityIds.NONE && hostId != originalHostId
    val needsDestination: Boolean get() = type != HostConstants.PORTFORWARD_DYNAMIC5
    val isSourcePortValid: Boolean get() = sourcePort.ifEmpty { "8080" }.toIntOrNull()?.let { it in 1..65535 } == true
    val isDestinationValid: Boolean
        get() {
            if (!needsDestination) return true
            val parts = destination.ifEmpty { "localhost:80" }.split(":")
            return parts.size == 2 && parts[0].isNotBlank() && parts[1].toIntOrNull()?.let { it in 1..65535 } == true
        }

    /** Where a local or dynamic forward listens on this phone, as stored: `localhost`, an address, or empty for every interface. */
    val listenAddress: String
        get() = if (sourceAddressOption == SourceAddressOption.SPECIFIC) specificAddress.trim() else sourceAddressOption.sshValue

    /** A local or dynamic forward that anyone on the network could use. Needs the confirmation before it can be saved. */
    val exposesLan: Boolean get() = !isRemote && ForwardBind.isExposed(listenAddress)

    /** An empty "specific" address would mean every interface, so it is never accepted for a local or dynamic forward. */
    val isListenAddressValid: Boolean
        get() = isRemote || (
            !(sourceAddressOption == SourceAddressOption.SPECIFIC && specificAddress.isBlank()) &&
                ForwardBind.socketAddress(listenAddress, 0) != null
            )

    val isDynamic: Boolean get() = type == HostConstants.PORTFORWARD_DYNAMIC5
    val asksForLogin: Boolean get() = isDynamic && loginEnabled
    val isLoginUserValid: Boolean get() = SocksLogin.isValidUser(loginUser.trim())
    val isLoginPasswordValid: Boolean
        get() = if (loginPassword.isEmpty()) hasStoredPassword else SocksLogin.isValidPassword(loginPassword)

    val canSave: Boolean
        get() {
            if (asksForLogin && !(isLoginUserValid && isLoginPasswordValid)) return false
            if (!isSourcePortValid || !isDestinationValid) return false
            if (isRemote && sourceAddressOption == SourceAddressOption.SPECIFIC && specificAddress.isBlank()) return false
            if (!isListenAddressValid) return false
            if (exposesLan && !lanAcknowledged) return false
            return true
        }
}

@HiltViewModel
class PortForwardEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: HostRepository,
    private val dispatchers: CoroutineDispatchers,
    private val passwords: SecurePasswordStorage,
) : ViewModel() {
    private val hostId: UUID = EntityIds.parse(savedStateHandle.get<String>("hostId"))
    private val forwardId: UUID = EntityIds.parse(savedStateHandle.get<String>("forwardId"))
    private var original: PortForward? = null
    private var terminalManager: TerminalManager? = null

    private val _uiState = MutableStateFlow(PortForwardEditorUiState(forwardId = forwardId, hostId = hostId, originalHostId = hostId))
    val uiState = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                val hosts = withContext(dispatchers.io) { repository.getHosts() }
                _uiState.update { it.copy(hostChoices = TunnelBoard.hostChoices(hosts)) }
            } catch (e: Exception) {
                // Without the list the host just cannot be changed here.
                Timber.w(e, "Could not load the hosts a tunnel can be put on")
            }
        }
        if (forwardId == EntityIds.NONE) {
            _uiState.update { it.copy(isLoading = false, hasUnsavedChanges = true) }
        } else {
            viewModelScope.launch {
                try {
                    val forward = withContext(dispatchers.io) { repository.getPortForwardById(forwardId) }
                    if (forward == null || forward.hostId != hostId) {
                        _uiState.update { it.copy(isLoading = false, error = "Port forward not found") }
                    } else {
                        original = forward
                        val loginUser = SocksLogin.userOf(forward)
                        val hasPassword = loginUser != null && withContext(dispatchers.io) { passwords.getPassword(forward.id) != null }
                        val sourceOption = SourceAddressOption.fromSshValue(forward.sourceAddr)
                        _uiState.update {
                            it.copy(
                                nickname = forward.nickname,
                                type = forward.type,
                                sourcePort = forward.sourcePort.toString(),
                                sourceAddressOption = sourceOption,
                                specificAddress = if (sourceOption == SourceAddressOption.SPECIFIC) forward.sourceAddr else "",
                                // An existing choice is kept; changing the address asks again.
                                lanAcknowledged = true,
                                loginEnabled = loginUser != null,
                                loginUser = loginUser.orEmpty(),
                                hasStoredPassword = hasPassword,
                                destination = if (loginUser != null) {
                                    ""
                                } else if (forward.destAddr != null && forward.destPort > 0) {
                                    "${forward.destAddr}:${forward.destPort}"
                                } else {
                                    forward.destAddr ?: ""
                                },
                                isLoading = false,
                            )
                        }
                    }
                } catch (e: Exception) {
                    _uiState.update { it.copy(isLoading = false, error = e.message ?: "Failed to load port forward") }
                }
            }
        }
    }

    fun setTerminalManager(manager: TerminalManager?) {
        terminalManager = manager
    }

    fun updateHost(value: UUID) = update { it.copy(hostId = value) }
    fun updateNickname(value: String) = update { it.copy(nickname = value) }
    fun updateType(value: String) = update { it.copy(type = value, lanAcknowledged = false) }
    fun updateSourcePort(value: String) = update { it.copy(sourcePort = value) }
    fun updateSourceAddressOption(value: SourceAddressOption) = update { it.copy(sourceAddressOption = value, lanAcknowledged = false) }
    fun updateSpecificAddress(value: String) = update { it.copy(specificAddress = value, lanAcknowledged = false) }
    fun updateLanAcknowledged(value: Boolean) = update { it.copy(lanAcknowledged = value) }
    fun updateDestination(value: String) = update { it.copy(destination = value) }
    fun updateLoginEnabled(value: Boolean) = update { it.copy(loginEnabled = value) }
    fun updateLoginUser(value: String) = update { it.copy(loginUser = value) }
    fun updateLoginPassword(value: String) = update { it.copy(loginPassword = value) }
    fun generateLoginPassword() = updateLoginPassword(SocksLogin.generatePassword())

    private fun update(change: (PortForwardEditorUiState) -> PortForwardEditorUiState) {
        _uiState.update { change(it).copy(hasUnsavedChanges = true, hasEdited = true, error = null) }
    }

    fun save(onSuccess: () -> Unit) {
        val state = _uiState.value
        if (state.isLoading || state.isSaving || !state.hasUnsavedChanges || !state.canSave || (forwardId != EntityIds.NONE && original == null)) return
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                withContext(dispatchers.io) {
                    val destination = state.destination.ifEmpty { "localhost:80" }.split(":")
                    val sourceAddress = if (state.isRemote) {
                        if (state.sourceAddressOption == SourceAddressOption.SPECIFIC) state.specificAddress else state.sourceAddressOption.sshValue
                    } else {
                        state.listenAddress
                    }
                    val portForward = PortForward(
                        id = original?.id ?: UUID.randomUUID(),
                        hostId = state.hostId,
                        nickname = state.nickname,
                        type = state.type,
                        sourceAddr = sourceAddress,
                        sourcePort = state.sourcePort.ifEmpty { "8080" }.toInt(),
                        destAddr = when {
                            state.needsDestination -> destination[0]
                            state.asksForLogin -> SocksLogin.mark(state.loginUser.trim())
                            else -> null
                        },
                        destPort = if (state.needsDestination) destination[1].toInt() else 0,
                    )
                    // The password first: if the vault refuses it, nothing is saved.
                    if (state.asksForLogin && state.loginPassword.isNotEmpty()) passwords.savePassword(portForward.id, state.loginPassword)
                    val saved = repository.savePortForward(portForward)
                    if (!state.asksForLogin && original?.let(SocksLogin::userOf) != null) passwords.deletePassword(saved.id)
                    val bridge = terminalManager?.bridgesFlow?.value?.find { it.host.id == state.hostId }
                    if (state.movesToAnotherHost) {
                        // It leaves its old host: take it out of that connection, which stops it there.
                        val oldBridge = terminalManager?.bridgesFlow?.value?.find { it.host.id == hostId }
                        val oldForward = original?.let { old -> oldBridge?.portForwards?.find { it.id == old.id } }
                        val wasEnabled = oldForward?.isEnabled() ?: false
                        if (oldBridge != null && oldForward != null) oldBridge.transport?.removePortForward(oldForward)
                        // On the new host it joins the open connection, and runs if it was running.
                        if (bridge?.transport?.isConnected() == true) {
                            bridge.transport?.addPortForward(saved)
                            if (wasEnabled) bridge.transport?.enablePortForward(saved)
                        }
                    } else if (bridge?.transport?.isConnected() == true) {
                        val oldForward = original?.let { old -> bridge.portForwards.find { it.id == old.id } }
                        val wasEnabled = oldForward?.isEnabled() ?: false
                        oldForward?.let { bridge.transport?.removePortForward(it) }
                        bridge.transport?.addPortForward(saved)
                        if (original == null || wasEnabled) bridge.transport?.enablePortForward(saved)
                    }
                }
                _uiState.update { it.copy(isSaving = false, hasUnsavedChanges = false) }
                onSuccess()
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = e.message ?: "Failed to save port forward") }
            }
        }
    }
}
