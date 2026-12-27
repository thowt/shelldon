/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import org.connectbot.shelldon.ui.sftp.HostTransfers
import org.connectbot.shelldon.ui.sftp.SftpTransferCenter
import java.util.UUID
import javax.inject.Inject

/** What the session cards say about file transfers, by host. */
@HiltViewModel
class SessionFilesViewModel @Inject constructor(
    transfers: SftpTransferCenter,
) : ViewModel() {
    val files: StateFlow<Map<UUID, HostTransfers>> = transfers.overview
}
