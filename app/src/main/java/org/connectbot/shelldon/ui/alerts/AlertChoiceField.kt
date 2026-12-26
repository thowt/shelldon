/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.alerts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.connectbot.R
import org.connectbot.shelldon.alerts.AlertChoice
import org.connectbot.shelldon.alerts.ResolvedAlerts
import org.connectbot.shelldon.ui.hosteditor.PickerField

/**
 * The "Terminal alerts" choice of a host or a folder: inherit, on or off. "Inherit" says what it
 * would amount to right now, and from which folder, so nobody has to work out the inheritance.
 *
 * @param inherited what applies when the choice is [AlertChoice.INHERIT]
 * @param inheritedFrom name of the folder that decides it, or null when nothing was set anywhere
 * @param tag test tag of the field
 */
@Composable
internal fun AlertChoiceField(
    choice: AlertChoice,
    inherited: ResolvedAlerts,
    inheritedFrom: String?,
    hint: String,
    tag: String,
    onChange: (AlertChoice) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inheritLabel = when {
        inherited.enabled && inheritedFrom != null -> stringResource(R.string.shelldon_alerts_inherit_on_from, inheritedFrom)
        inherited.enabled -> stringResource(R.string.shelldon_alerts_inherit_on)
        inheritedFrom != null -> stringResource(R.string.shelldon_alerts_inherit_off_from, inheritedFrom)
        else -> stringResource(R.string.shelldon_alerts_inherit_off)
    }
    val on = stringResource(R.string.shelldon_alerts_on)
    val off = stringResource(R.string.shelldon_alerts_off)
    Column(modifier = modifier.fillMaxWidth()) {
        PickerField(
            label = stringResource(R.string.shelldon_alerts_label),
            value = when (choice) {
                AlertChoice.INHERIT -> inheritLabel
                AlertChoice.ON -> on
                AlertChoice.OFF -> off
            },
            tag = tag,
            options = listOf<Pair<String, () -> Unit>>(
                inheritLabel to { onChange(AlertChoice.INHERIT) },
                on to { onChange(AlertChoice.ON) },
                off to { onChange(AlertChoice.OFF) },
            ),
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
