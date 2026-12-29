/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.connectbot.R
import org.connectbot.data.entity.Host
import org.connectbot.service.TerminalBridge
import org.connectbot.shelldon.alerts.AlertSettingsViewModel
import org.connectbot.shelldon.data.groups.Outcome
import org.connectbot.shelldon.data.groups.Rejection
import org.connectbot.shelldon.session.SessionOrigins
import org.connectbot.ui.LocalTerminalManager
import org.connectbot.ui.components.ShortcutCustomizationDialog
import org.connectbot.ui.screens.hostlist.HostListViewModel
import org.connectbot.ui.screens.hostlist.StartupKeyPasswordDialog
import org.connectbot.util.IconStyle
import java.util.UUID

/**
 * Stateful Hosts screen: wires [HostListViewModel] to [ShelldonHostListContent] and handles the
 * file pickers, toasts, key prompts and quick connect that the content does not own.
 */
@Composable
fun ShelldonHostListScreen(
    onNavigateToConsole: (Host) -> Unit,
    onNavigateToEditHost: (Host) -> Unit,
    onNavigateToNewHost: (folderId: UUID?) -> Unit,
    onNavigateToProfiles: () -> Unit,
    onNavigateToHelp: () -> Unit,
    onNavigateToFiles: (Host) -> Unit,
    onNavigateToSshImport: () -> Unit,
    onNavigateToRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier,
    makingShortcut: Boolean = false,
    onSelectShortcut: (Host, String?, IconStyle) -> Unit = { _, _, _ -> },
    viewModel: HostListViewModel = hiltViewModel(),
    recentsViewModel: ShelldonRecentsViewModel = hiltViewModel(),
    groupsViewModel: ShelldonGroupsViewModel = hiltViewModel(),
    alertsViewModel: AlertSettingsViewModel = hiltViewModel(),
    filesViewModel: SessionFilesViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val terminalManager = LocalTerminalManager.current

    LaunchedEffect(terminalManager) {
        terminalManager?.let { viewModel.setTerminalManager(it) }
    }

    val uiState by viewModel.uiState.collectAsState()
    val groupSnapshot by groupsViewModel.snapshot.collectAsState()
    val alertChoices by alertsViewModel.choices.collectAsState()
    val groupActions = remember(groupsViewModel) { groupsViewModel.actions() }
    val scope = rememberCoroutineScope()

    val recents by recentsViewModel.recents.collectAsState()
    val bridgesFlow = remember(terminalManager) {
        terminalManager?.bridgesFlow ?: MutableStateFlow(emptyList<TerminalBridge>())
    }
    val bridges by bridgesFlow.collectAsState()
    val keyExchanges = rememberSessionKeyExchanges(bridges)
    val sessionFiles by filesViewModel.files.collectAsState()
    val savedIds = uiState.hosts.map { it.id }.toSet()
    // Running sessions that are not in the host list (quick connect), and everything that is running.
    val (extraSessions, unsavedSessions) = splitTemporarySessions(bridges.map { it.host }, savedIds)
    val activeHostIds = bridges.map { SessionOrigins.savedHostId(it.host.id) }.toSet()
    val activeTargets = unsavedSessions.filter { it.protocol == "ssh" }.map { it.asTarget() }.toSet()
    val lastSessions = remember(uiState.hosts, recents, activeHostIds, activeTargets) {
        buildLastSessions(uiState.hosts, recents, activeHostIds, activeTargets)
    }
    val keyExchangeChanges by recentsViewModel.keyExchangeChanges.collectAsState()
    val lastKeyExchanges = remember(lastSessions, keyExchangeChanges) {
        lastSessions.mapNotNull { session -> recentsViewModel.lastKeyExchange(session)?.let { session.key to it } }.toMap()
    }

    fun connectQuick(target: QuickConnectTarget) {
        scope.launch {
            val manager = terminalManager
            if (manager == null) {
                Toast.makeText(context, R.string.shelldon_quick_connect_unavailable, Toast.LENGTH_LONG).show()
                return@launch
            }
            try {
                // Not saved: the connection is opened as a temporary host.
                val bridge = manager.openTemporaryConnection(target.toTemporaryHost())
                recentsViewModel.recordQuickConnect(target)
                onNavigateToConsole(bridge.host)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    e.message ?: resources.getString(R.string.shelldon_quick_connect_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /** One more session of a host that is already connected, opened as a copy of it. */
    fun newSession(host: Host) {
        scope.launch {
            val manager = terminalManager
            if (manager == null) {
                Toast.makeText(context, R.string.shelldon_quick_connect_unavailable, Toast.LENGTH_LONG).show()
                return@launch
            }
            try {
                val bridge = manager.openNewSession(host)
                onNavigateToConsole(bridge.host)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    e.message ?: resources.getString(R.string.shelldon_new_session_failed),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    /**
     * Saves a session as a host in the folder the user chose, creating the folder first when asked.
     * [onResult] gets null when it is done (or failed with a message of its own, shown as a toast), or the
     * reason a new folder's name was refused, so the dialog can stay open and say why.
     */
    fun save(folder: SaveFolder, onResult: (Rejection?) -> Unit, block: suspend () -> Host) {
        scope.launch {
            try {
                val groupId: UUID? = when (folder) {
                    SaveFolder.None -> null

                    is SaveFolder.Existing -> folder.id

                    is SaveFolder.New -> when (val created = groupsViewModel.createTopLevelGroup(folder.name)) {
                        is Outcome.Rejected -> {
                            onResult(created.reason)
                            return@launch
                        }

                        is Outcome.Ok -> created.value.id
                    }
                }
                val saved = block()
                // If the folder was deleted in the meantime the host simply stays at the top level.
                if (groupId != null) groupsViewModel.placeHost(saved.id, groupId)
                Toast.makeText(context, resources.getString(R.string.shelldon_saved_toast, saved.nickname), Toast.LENGTH_SHORT).show()
                onResult(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.shelldon_save_failed, e.message ?: e.javaClass.simpleName),
                    Toast.LENGTH_LONG,
                ).show()
                onResult(null)
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val json = uiState.exportedJson
        if (uri != null && json != null) {
            scope.launch {
                try {
                    context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                        outputStream.write(json.toByteArray())
                    }
                    uiState.exportResult?.let { exportResult ->
                        Toast.makeText(
                            context,
                            resources.getString(
                                R.string.export_hosts_success,
                                exportResult.hostCount,
                                exportResult.profileCount,
                            ),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(
                        context,
                        resources.getString(R.string.export_hosts_failed, e.message),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                viewModel.clearExportedJson()
            }
        } else {
            viewModel.clearExportedJson()
        }
    }

    LaunchedEffect(uiState.error) {
        uiState.error?.let { errorMessage ->
            Toast.makeText(context, errorMessage, Toast.LENGTH_LONG).show()
            viewModel.clearError()
        }
    }

    // Open the file picker as soon as the JSON to export is ready.
    LaunchedEffect(uiState.exportedJson) {
        if (uiState.exportedJson != null) {
            exportLauncher.launch(resources.getString(R.string.export_hosts_filename))
        }
    }

    var shortcutHost by remember { mutableStateOf<Host?>(null) }
    shortcutHost?.let { host ->
        ShortcutCustomizationDialog(
            host = host,
            onDismiss = { shortcutHost = null },
            onConfirm = { color, iconStyle ->
                onSelectShortcut(host, color, iconStyle)
                shortcutHost = null
            },
        )
    }

    uiState.startupKeyPrompt?.let { pendingKey ->
        StartupKeyPasswordDialog(
            pubkey = pendingKey,
            wrongPassword = uiState.startupKeyWrongPassword,
            onDismiss = viewModel::dismissStartupKeyPrompt,
            onProvidePassword = viewModel::submitStartupKeyPassword,
        )
    }

    ShelldonHostListContent(
        uiState = uiState,
        makingShortcut = makingShortcut,
        onNavigateToConsole = onNavigateToConsole,
        onSelectShortcut = { host -> shortcutHost = host },
        onNavigateToEditHost = onNavigateToEditHost,
        onNavigateToNewHost = onNavigateToNewHost,
        onNavigateToProfiles = onNavigateToProfiles,
        onNavigateToHelp = onNavigateToHelp,
        onNavigateToFiles = onNavigateToFiles,
        onNewSession = ::newSession,
        onImportSsh = onNavigateToSshImport,
        onToggleSortOrder = viewModel::toggleSortOrder,
        onDeleteHost = viewModel::deleteHost,
        onDuplicateHost = viewModel::duplicateHost,
        onForgetHostKeys = viewModel::forgetHostKeys,
        onDisconnectHost = viewModel::disconnectHost,
        onDisconnectAll = viewModel::disconnectAll,
        onExportHosts = viewModel::exportHosts,
        onRestoreBackup = onNavigateToRestoreBackup,
        onQuickConnect = ::connectQuick,
        unsavedSessions = unsavedSessions,
        extraSessions = extraSessions,
        keyExchanges = keyExchanges,
        lastKeyExchanges = lastKeyExchanges,
        sessionFiles = sessionFiles,
        lastSessions = lastSessions,
        onSaveActiveSession = { host, folder, onResult -> save(folder, onResult) { recentsViewModel.saveActive(host) } },
        onOpenLastSession = { session ->
            when (session) {
                is LastSession.Saved -> onNavigateToConsole(session.host)
                is LastSession.Unsaved -> connectQuick(session.target)
            }
        },
        onSaveLastSession = { session, folder, onResult -> save(folder, onResult) { recentsViewModel.saveRecent(session) } },
        onForgetLastSession = { session -> recentsViewModel.forgetRecent(session.target) },
        groupSnapshot = groupSnapshot,
        groupActions = groupActions,
        alertChoices = alertChoices,
        onAlertChoice = alertsViewModel::setGroup,
        modifier = modifier,
    )
}
