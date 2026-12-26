/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi")

package org.connectbot.shelldon.ui.alerts

import android.content.Context
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.connectbot.R
import org.connectbot.shelldon.alerts.AlertChoice
import org.connectbot.shelldon.alerts.AlertOrigin
import org.connectbot.shelldon.alerts.ResolvedAlerts
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class AlertChoiceFieldTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun string(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun show(
        choice: AlertChoice,
        inherited: ResolvedAlerts = ResolvedAlerts(enabled = false, origin = AlertOrigin.DEFAULT),
        inheritedFrom: String? = null,
        onChange: (AlertChoice) -> Unit = {},
    ) {
        composeTestRule.setContent {
            ConnectBotTheme {
                AlertChoiceField(
                    choice = choice,
                    inherited = inherited,
                    inheritedFrom = inheritedFrom,
                    hint = "A hint",
                    tag = "field",
                    onChange = onChange,
                )
            }
        }
    }

    @Test
    fun inheritingWithNothingSetSaysOff() {
        show(AlertChoice.INHERIT)

        composeTestRule.onNodeWithTag("field").assertTextContains(string(R.string.shelldon_alerts_inherit_off))
    }

    @Test
    fun inheritingFromAFolderNamesIt() {
        show(
            AlertChoice.INHERIT,
            inherited = ResolvedAlerts(enabled = true, origin = AlertOrigin.GROUP, groupId = UUID(0, 1)),
            inheritedFrom = "Work",
        )

        composeTestRule.onNodeWithTag("field").assertTextContains(string(R.string.shelldon_alerts_inherit_on_from, "Work"))
    }

    @Test
    fun aFolderThatSaysOffIsNamedToo() {
        show(
            AlertChoice.INHERIT,
            inherited = ResolvedAlerts(enabled = false, origin = AlertOrigin.GROUP, groupId = UUID(0, 1)),
            inheritedFrom = "Work",
        )

        composeTestRule.onNodeWithTag("field").assertTextContains(string(R.string.shelldon_alerts_inherit_off_from, "Work"))
    }

    @Test
    fun anExplicitChoiceShowsItself() {
        show(AlertChoice.ON)

        composeTestRule.onNodeWithTag("field").assertTextContains(string(R.string.shelldon_alerts_on))
    }

    @Test
    fun choosingFromTheMenuReportsTheChoice() {
        val chosen = mutableListOf<AlertChoice>()
        show(AlertChoice.INHERIT, onChange = { chosen += it })

        composeTestRule.onNodeWithTag("field").performClick()
        composeTestRule.onNodeWithText(string(R.string.shelldon_alerts_off)).performClick()

        assertEquals(listOf(AlertChoice.OFF), chosen)
    }

    @Test
    fun theHintIsShown() {
        show(AlertChoice.INHERIT)

        composeTestRule.onNodeWithText("A hint").assertExists()
    }
}
