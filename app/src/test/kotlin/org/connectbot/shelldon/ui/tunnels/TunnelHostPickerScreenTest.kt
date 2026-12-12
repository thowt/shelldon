/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.tunnels

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.connectbot.HiltComponentActivity
import org.connectbot.R
import org.connectbot.shelldon.tunnels.TunnelHostChoice
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorScreenContent
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorUiState
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

/** The host field of the tunnel editor: shown when there is a choice, and how it moves a tunnel. */
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class TunnelHostPickerScreenTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<HiltComponentActivity>()

    private val alpha = TunnelHostChoice(UUID(0, 5), "alpha")
    private val beta = TunnelHostChoice(UUID(0, 6), "beta")
    private val picked = mutableListOf<UUID>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun show(state: PortForwardEditorUiState) {
        composeTestRule.setContent {
            ConnectBotTheme {
                PortForwardEditorScreenContent(
                    uiState = state,
                    onNavigateBack = {},
                    onNicknameChange = {},
                    onTypeChange = {},
                    onSourcePortChange = {},
                    onSourceAddressOptionChange = {},
                    onSpecificAddressChange = {},
                    onDestinationChange = {},
                    onSave = {},
                    onHostChange = { picked.add(it) },
                )
            }
        }
    }

    private fun state(
        choices: List<TunnelHostChoice>,
        host: UUID = alpha.id,
        forwardId: UUID = UUID(0, 9),
    ) = PortForwardEditorUiState(
        forwardId = forwardId,
        hostId = host,
        originalHostId = alpha.id,
        hostChoices = choices,
        isLoading = false,
    )

    @Test
    fun withSeveralHostsTheFieldShowsTheCurrentOne() {
        show(state(listOf(alpha, beta)))

        composeTestRule.onNodeWithTag(TunnelHostPickerTags.FIELD).assertIsDisplayed()
        composeTestRule.onNodeWithText("alpha").assertIsDisplayed()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_tunnel_host_moves)).assertDoesNotExist()
    }

    @Test
    fun withOneHostOrNoneThereIsNothingToPick() {
        show(state(listOf(alpha)))
        composeTestRule.onNodeWithTag(TunnelHostPickerTags.FIELD).assertDoesNotExist()
    }

    @Test
    fun pickingAnotherHostReportsItAndSaysThatTheTunnelMoves() {
        show(state(listOf(alpha, beta)))

        composeTestRule.onNodeWithTag(TunnelHostPickerTags.FIELD).performClick()
        composeTestRule.onNodeWithTag(TunnelHostPickerTags.option(beta.id)).performClick()

        assertEquals(listOf(beta.id), picked)
    }

    @Test
    fun theMoveIsExplainedOnceAnotherHostIsSelected() {
        show(state(listOf(alpha, beta), host = beta.id))

        composeTestRule.onNodeWithText("beta").assertIsDisplayed()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_tunnel_host_moves)).assertIsDisplayed()
    }
}
