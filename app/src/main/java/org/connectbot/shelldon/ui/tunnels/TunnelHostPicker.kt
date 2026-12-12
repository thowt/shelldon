/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.tunnels

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import org.connectbot.R
import org.connectbot.shelldon.tunnels.TunnelHostChoice
import java.util.UUID

/**
 * The host a tunnel belongs to, as a field with a menu. Picking another host moves the tunnel when the
 * editor is saved; [moving] adds a line that says what that does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TunnelHostPicker(
    choices: List<TunnelHostChoice>,
    selected: UUID,
    moving: Boolean,
    onSelected: (UUID) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val name = choices.find { it.id == selected }?.name.orEmpty()
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.shelldon_tunnel_host)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            supportingText = if (moving) {
                { Text(stringResource(R.string.shelldon_tunnel_host_moves)) }
            } else {
                null
            },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
                .testTag(TunnelHostPickerTags.FIELD),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.name) },
                    onClick = {
                        expanded = false
                        onSelected(choice.id)
                    },
                    modifier = Modifier.testTag(TunnelHostPickerTags.option(choice.id)),
                )
            }
        }
    }
}

internal object TunnelHostPickerTags {
    const val FIELD = "tunnel_host_field"
    fun option(id: UUID) = "tunnel_host_option_$id"
}
