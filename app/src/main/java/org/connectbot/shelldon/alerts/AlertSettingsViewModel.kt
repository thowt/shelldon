/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID
import javax.inject.Inject

/** Gives the host editor and the folder dialog the alert choices without owning any of their state. */
@HiltViewModel
class AlertSettingsViewModel @Inject constructor(private val settings: AlertSettings) : ViewModel() {
    val choices: StateFlow<Map<String, AlertChoice>> = settings.choices

    fun setHost(id: UUID, choice: AlertChoice) = settings.setHost(id, choice)

    fun setGroup(id: UUID, choice: AlertChoice) = settings.setGroup(id, choice)
}
