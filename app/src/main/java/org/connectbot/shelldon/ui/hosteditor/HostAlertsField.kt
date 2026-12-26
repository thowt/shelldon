/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hosteditor

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import org.connectbot.R
import org.connectbot.shelldon.alerts.AlertChoice
import org.connectbot.shelldon.alerts.AlertResolver
import org.connectbot.shelldon.alerts.AlertSettings
import org.connectbot.shelldon.alerts.AlertSettingsViewModel
import org.connectbot.shelldon.data.groups.GroupSnapshot
import org.connectbot.shelldon.ui.alerts.AlertChoiceField
import java.util.UUID

/**
 * Whether this host may raise notifications from the terminal. It is stored on this device, outside
 * the host record, and takes effect at once rather than with Save. Only saved hosts have it: a new
 * host has no identity to attach it to until it is saved.
 *
 * @param groupId the folder chosen in the editor right now, which may not be saved yet
 */
@Composable
internal fun HostAlertsField(
    hostId: UUID,
    groupId: UUID?,
    snapshot: GroupSnapshot,
    modifier: Modifier = Modifier,
    viewModel: AlertSettingsViewModel = hiltViewModel(),
) {
    val choices by viewModel.choices.collectAsState()
    val inherited = AlertResolver.inherited(groupId, snapshot.groupsById, choices)
    AlertChoiceField(
        choice = choices[AlertSettings.hostKey(hostId)] ?: AlertChoice.INHERIT,
        inherited = inherited,
        inheritedFrom = inherited.groupId?.let { snapshot.groupsById[it]?.name },
        hint = stringResource(R.string.shelldon_alerts_hint_host),
        tag = "host_alerts",
        onChange = { viewModel.setHost(hostId, it) },
        modifier = modifier.padding(top = 12.dp),
    )
}
