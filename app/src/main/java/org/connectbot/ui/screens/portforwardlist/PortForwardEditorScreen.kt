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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import org.connectbot.R
import org.connectbot.data.EntityIds
import org.connectbot.shelldon.tunnels.SocksLogin
import org.connectbot.shelldon.ui.tunnels.TunnelHostPicker
import org.connectbot.ui.LocalTerminalManager
import org.connectbot.ui.components.EditorScaffold
import org.connectbot.util.HostConstants
import java.util.UUID

@Composable
fun PortForwardEditorScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PortForwardEditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val terminalManager = LocalTerminalManager.current
    LaunchedEffect(terminalManager) { viewModel.setTerminalManager(terminalManager) }

    PortForwardEditorScreenContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onHostChange = viewModel::updateHost,
        onNicknameChange = viewModel::updateNickname,
        onTypeChange = viewModel::updateType,
        onSourcePortChange = viewModel::updateSourcePort,
        onSourceAddressOptionChange = viewModel::updateSourceAddressOption,
        onSpecificAddressChange = viewModel::updateSpecificAddress,
        onDestinationChange = viewModel::updateDestination,
        onSave = { viewModel.save(onNavigateBack) },
        modifier = modifier,
        onLanAcknowledgedChange = viewModel::updateLanAcknowledged,
        onLoginEnabledChange = viewModel::updateLoginEnabled,
        onLoginUserChange = viewModel::updateLoginUser,
        onLoginPasswordChange = viewModel::updateLoginPassword,
        onGeneratePassword = viewModel::generateLoginPassword,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PortForwardEditorScreenContent(
    uiState: PortForwardEditorUiState,
    onNavigateBack: () -> Unit,
    onNicknameChange: (String) -> Unit,
    onTypeChange: (String) -> Unit,
    onSourcePortChange: (String) -> Unit,
    onSourceAddressOptionChange: (SourceAddressOption) -> Unit,
    onSpecificAddressChange: (String) -> Unit,
    onDestinationChange: (String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onLanAcknowledgedChange: (Boolean) -> Unit = {},
    onHostChange: (UUID) -> Unit = {},
    onLoginEnabledChange: (Boolean) -> Unit = {},
    onLoginUserChange: (String) -> Unit = {},
    onLoginPasswordChange: (String) -> Unit = {},
    onGeneratePassword: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var typeMenuExpanded by remember { mutableStateOf(false) }
    var sourceAddressMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { snackbarHostState.showSnackbar(it, withDismissAction = true) }
    }

    val types = listOf(
        HostConstants.PORTFORWARD_LOCAL,
        HostConstants.PORTFORWARD_REMOTE,
        HostConstants.PORTFORWARD_DYNAMIC5,
    )
    val typeLabels = stringArrayResource(R.array.list_portforward_types)
    val typeIndex = types.indexOf(uiState.type).coerceAtLeast(0)
    val addressLabel = if (uiState.isRemote) R.string.portforward_host_address else R.string.shelldon_forward_listen_on

    EditorScaffold(
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        title = stringResource(if (uiState.forwardId == EntityIds.NONE) R.string.portforward_pos else R.string.portforward_edit),
        saveContentDescription = stringResource(if (uiState.forwardId == EntityIds.NONE) R.string.portforward_pos else R.string.portforward_save),
        saveVisible = !uiState.isLoading && uiState.hasUnsavedChanges && uiState.canSave,
        confirmDiscard = uiState.hasEdited,
        isSaving = uiState.isSaving,
        onNavigateBack = onNavigateBack,
        onSave = onSave,
    ) { padding ->
        if (uiState.isLoading) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { CircularProgressIndicator() }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            ) {
                // Only when there is another host to pick; the choices are empty until they are loaded.
                if (uiState.hostChoices.size > 1) {
                    TunnelHostPicker(
                        choices = uiState.hostChoices,
                        selected = uiState.hostId,
                        moving = uiState.movesToAnotherHost,
                        onSelect = onHostChange,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedTextField(
                    value = uiState.nickname,
                    onValueChange = onNicknameChange,
                    label = { Text(stringResource(R.string.prompt_nickname)) },
                    placeholder = { Text(stringResource(R.string.portforward_nickname_placeholder)) },
                    modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.NICKNAME_FIELD),
                    singleLine = true,
                )

                Spacer(Modifier.height(8.dp))
                ExposedDropdownMenuBox(
                    expanded = typeMenuExpanded,
                    onExpandedChange = { typeMenuExpanded = it },
                ) {
                    OutlinedTextField(
                        value = typeLabels[typeIndex],
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.prompt_type)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeMenuExpanded) },
                        modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                    )
                    ExposedDropdownMenu(expanded = typeMenuExpanded, onDismissRequest = { typeMenuExpanded = false }) {
                        types.forEachIndexed { index, type ->
                            DropdownMenuItem(
                                text = { Text(typeLabels[index]) },
                                onClick = {
                                    onTypeChange(type)
                                    typeMenuExpanded = false
                                },
                            )
                        }
                    }
                }

                Column {
                    Spacer(Modifier.height(8.dp))
                    ExposedDropdownMenuBox(
                        expanded = sourceAddressMenuExpanded,
                        onExpandedChange = { sourceAddressMenuExpanded = it },
                    ) {
                        OutlinedTextField(
                            value = stringResource(uiState.sourceAddressOption.labelRes),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(addressLabel)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(sourceAddressMenuExpanded) },
                            modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
                        )
                        ExposedDropdownMenu(expanded = sourceAddressMenuExpanded, onDismissRequest = { sourceAddressMenuExpanded = false }) {
                            SourceAddressOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.labelRes)) },
                                    onClick = {
                                        onSourceAddressOptionChange(option)
                                        sourceAddressMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                    if (uiState.sourceAddressOption == SourceAddressOption.SPECIFIC) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = uiState.specificAddress,
                            onValueChange = onSpecificAddressChange,
                            label = { Text(stringResource(addressLabel)) },
                            placeholder = { Text(stringResource(R.string.portforward_source_addr_specific_placeholder)) },
                            modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.SPECIFIC_SOURCE_ADDRESS_FIELD),
                            singleLine = true,
                            isError = uiState.specificAddress.isBlank() || !uiState.isListenAddressValid,
                            supportingText = if (uiState.specificAddress.isNotBlank() && !uiState.isListenAddressValid) {
                                { Text(stringResource(R.string.shelldon_forward_listen_invalid)) }
                            } else {
                                null
                            },
                        )
                    }
                    if (uiState.exposesLan) {
                        LanWarning(
                            dynamic = uiState.isDynamic,
                            login = uiState.asksForLogin,
                            acknowledged = uiState.lanAcknowledged,
                            onAcknowledgedChange = onLanAcknowledgedChange,
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = uiState.sourcePort,
                    onValueChange = onSourcePortChange,
                    label = { Text(stringResource(R.string.prompt_source_port)) },
                    placeholder = { Text(stringResource(R.string.portforward_source_port_placeholder)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.SOURCE_PORT_FIELD),
                    singleLine = true,
                    isError = uiState.sourcePort.isNotEmpty() && !uiState.isSourcePortValid,
                    supportingText = if (uiState.sourcePort.isNotEmpty() && !uiState.isSourcePortValid) {
                        { Text(stringResource(R.string.portforward_port_range_error)) }
                    } else {
                        null
                    },
                )

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = uiState.destination,
                    onValueChange = onDestinationChange,
                    label = { Text(stringResource(R.string.prompt_destination)) },
                    placeholder = { Text(stringResource(R.string.portforward_destination_placeholder)) },
                    enabled = uiState.needsDestination,
                    modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.DESTINATION_FIELD),
                    singleLine = true,
                    isError = uiState.needsDestination && uiState.destination.isNotEmpty() && !uiState.isDestinationValid,
                    supportingText = if (uiState.needsDestination && uiState.destination.isNotEmpty() && !uiState.isDestinationValid) {
                        { Text(stringResource(R.string.portforward_destination_format_error)) }
                    } else {
                        null
                    },
                )

                if (uiState.isDynamic) {
                    Spacer(Modifier.height(8.dp))
                    ProxyLoginFields(
                        uiState = uiState,
                        onEnabledChange = onLoginEnabledChange,
                        onUserChange = onLoginUserChange,
                        onPasswordChange = onLoginPasswordChange,
                        onGenerate = onGeneratePassword,
                    )
                }
            }
        }
    }
}

/** What it means to listen on the network, and the tick that has to be set first. */
@Composable
private fun LanWarning(
    dynamic: Boolean,
    login: Boolean,
    acknowledged: Boolean,
    onAcknowledgedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            text = stringResource(
                when {
                    login -> R.string.shelldon_forward_lan_warning_dynamic_login
                    dynamic -> R.string.shelldon_forward_lan_warning_dynamic
                    else -> R.string.shelldon_forward_lan_warning_local
                },
            ),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(PortForwardEditorTestTags.LAN_WARNING),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = acknowledged, role = Role.Checkbox, onValueChange = onAcknowledgedChange)
                .padding(vertical = 8.dp)
                .testTag(PortForwardEditorTestTags.LAN_ACKNOWLEDGE),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = acknowledged, onCheckedChange = null)
            Text(stringResource(R.string.shelldon_forward_lan_acknowledge), modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/** The optional user name and password of a SOCKS proxy. */
@Composable
private fun ProxyLoginFields(
    uiState: PortForwardEditorUiState,
    onEnabledChange: (Boolean) -> Unit,
    onUserChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onGenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var visible by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = uiState.loginEnabled, role = Role.Switch, onValueChange = onEnabledChange)
                .padding(vertical = 8.dp)
                .testTag(PortForwardEditorTestTags.LOGIN_SWITCH),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(R.string.shelldon_forward_login_switch))
                Text(
                    text = stringResource(R.string.shelldon_forward_login_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = uiState.loginEnabled, onCheckedChange = null)
        }
        if (uiState.loginEnabled) {
            val userMissing = uiState.hasEdited && !uiState.isLoginUserValid
            OutlinedTextField(
                value = uiState.loginUser,
                onValueChange = onUserChange,
                label = { Text(stringResource(R.string.shelldon_forward_login_user)) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.LOGIN_USER_FIELD),
                singleLine = true,
                isError = userMissing,
                supportingText = if (userMissing) {
                    { Text(stringResource(R.string.shelldon_forward_login_user_error)) }
                } else {
                    null
                },
            )
            Spacer(Modifier.height(8.dp))
            val tooShort = uiState.loginPassword.isNotEmpty() && !uiState.isLoginPasswordValid
            OutlinedTextField(
                value = uiState.loginPassword,
                onValueChange = onPasswordChange,
                label = { Text(stringResource(R.string.shelldon_forward_login_password)) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(if (visible) R.string.shelldon_vault_hide_password else R.string.shelldon_vault_show_password),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag(PortForwardEditorTestTags.LOGIN_PASSWORD_FIELD),
                singleLine = true,
                isError = tooShort,
                supportingText = when {
                    tooShort -> {
                        {
                            Text(
                                pluralStringResource(
                                    R.plurals.shelldon_forward_login_password_short,
                                    SocksLogin.MIN_PASSWORD_LENGTH,
                                    SocksLogin.MIN_PASSWORD_LENGTH,
                                ),
                            )
                        }
                    }

                    uiState.hasStoredPassword && uiState.loginPassword.isEmpty() -> {
                        { Text(stringResource(R.string.shelldon_forward_login_keep)) }
                    }

                    else -> null
                },
            )
            TextButton(
                onClick = {
                    onGenerate()
                    // It has to be typed into the app that uses the proxy, so show it.
                    visible = true
                },
                modifier = Modifier.testTag(PortForwardEditorTestTags.LOGIN_GENERATE),
            ) { Text(stringResource(R.string.shelldon_forward_login_generate)) }
        }
    }
}
