/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.tunnels

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.connectbot.HiltComponentActivity
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorScreenContent
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorTestTags
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorUiState
import org.connectbot.ui.theme.ConnectBotTheme
import org.connectbot.util.HostConstants
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class SocksLoginScreenTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<HiltComponentActivity>()

    private val switched = mutableListOf<Boolean>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun show(type: String, login: Boolean) {
        composeTestRule.setContent {
            ConnectBotTheme {
                PortForwardEditorScreenContent(
                    uiState = PortForwardEditorUiState(isLoading = false, hasUnsavedChanges = true, type = type, loginEnabled = login),
                    onNavigateBack = {},
                    onNicknameChange = {},
                    onTypeChange = {},
                    onSourcePortChange = {},
                    onSourceAddressOptionChange = {},
                    onSpecificAddressChange = {},
                    onDestinationChange = {},
                    onSave = {},
                    onLoginEnabledChange = { switched.add(it) },
                )
            }
        }
    }

    @Test
    fun aLocalForwardHasNoLoginSwitch() {
        show(HostConstants.PORTFORWARD_LOCAL, login = false)
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_SWITCH).assertDoesNotExist()
    }

    @Test
    fun aProxyOffersALoginAndHidesTheFieldsUntilItIsOn() {
        show(HostConstants.PORTFORWARD_DYNAMIC5, login = false)
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_USER_FIELD).assertDoesNotExist()
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_SWITCH).performScrollTo().performClick()
        assertEquals(listOf(true), switched)
    }

    @Test
    fun withTheLoginOnBothFieldsAreThere() {
        show(HostConstants.PORTFORWARD_DYNAMIC5, login = true)
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_USER_FIELD).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_PASSWORD_FIELD).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag(PortForwardEditorTestTags.LOGIN_GENERATE).performScrollTo().assertIsDisplayed()
    }
}
