/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi")

package org.connectbot.shelldon.ui.hostlist

import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.connectbot.R
import org.connectbot.shelldon.alerts.AlertChoice
import org.connectbot.shelldon.alerts.AlertOrigin
import org.connectbot.shelldon.alerts.ResolvedAlerts
import org.connectbot.shelldon.data.groups.HostGroup
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** The terminal alerts row of the folder dialog: shown for a folder that exists, written only on Save. */
@RunWith(AndroidJUnit4::class)
class GroupEditorDialogAlertsTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val work = HostGroup(id = UUID(0, 1), name = "Work")
    private val changes = mutableListOf<AlertChoice>()
    private val saves = mutableListOf<String>()

    private fun show(existing: HostGroup?, alertSetting: GroupAlertSetting?) {
        composeTestRule.setContent {
            ConnectBotTheme {
                GroupEditorDialog(
                    existing = existing,
                    identities = emptyList(),
                    error = null,
                    onDismiss = {},
                    onSave = { name, _ -> saves += name },
                    alertSetting = alertSetting,
                )
            }
        }
    }

    private fun setting(choice: AlertChoice = AlertChoice.INHERIT) = GroupAlertSetting(
        choice = choice,
        inherited = ResolvedAlerts(enabled = false, origin = AlertOrigin.DEFAULT),
        inheritedFrom = null,
        onChange = { changes += it },
    )

    @Test
    fun anExistingFolderShowsTheRow() {
        show(work, setting())

        composeTestRule.onNodeWithTag("group_alerts").assertExists()
    }

    @Test
    fun aNewFolderHasNoRow() {
        show(existing = null, alertSetting = setting())

        composeTestRule.onNodeWithTag("group_alerts").assertDoesNotExist()
    }

    @Test
    fun withoutASettingThereIsNoRow() {
        show(work, alertSetting = null)

        composeTestRule.onNodeWithTag("group_alerts").assertDoesNotExist()
    }

    @Test
    fun aChangedChoiceIsWrittenOnSaveAndNotBefore() {
        show(work, setting())

        composeTestRule.onNodeWithTag("group_alerts").performScrollTo().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.shelldon_alerts_on)).performClick()
        assertEquals(emptyList<AlertChoice>(), changes)

        composeTestRule.onNodeWithTag("group_save").performClick()
        assertEquals(listOf(AlertChoice.ON), changes)
        assertEquals(listOf("Work"), saves)
    }

    @Test
    fun savingWithoutTouchingTheRowWritesNothing() {
        show(work, setting(AlertChoice.ON))

        composeTestRule.onNodeWithTag("group_save").performClick()

        assertEquals(emptyList<AlertChoice>(), changes)
        assertEquals(listOf("Work"), saves)
    }

    @Test
    fun cancellingWritesNothing() {
        show(work, setting())

        composeTestRule.onNodeWithTag("group_alerts").performScrollTo().performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.shelldon_alerts_on)).performClick()
        composeTestRule.onNodeWithText(context.getString(R.string.shelldon_cancel)).performClick()

        assertEquals(emptyList<AlertChoice>(), changes)
    }
}
