/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi")

package org.connectbot.shelldon.ui.hostlist

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.R
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.ui.sftp.HostTransfers
import org.connectbot.ui.screens.hostlist.ConnectionState
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Files line of a session card. */
@RunWith(AndroidJUnit4::class)
class SessionFilesLineTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = Host.createSshHost("alpha", "alpha.example", 22, "me")
    private var opened = 0
    private var filesOpened = 0

    private fun show(files: HostTransfers?) {
        composeTestRule.setContent {
            ConnectBotTheme {
                SessionCard(host = host, connectionState = ConnectionState.CONNECTED, onClick = { opened++ }, files = files, onFiles = { filesOpened++ })
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun runningTransfersAreCountedWithTheirProgressAndOpenTheFiles() {
        show(HostTransfers(active = 2, percent = 45, unfinished = 0))

        composeTestRule.onNodeWithText(context.getString(R.string.shelldon_session_files_percent, 2, 45)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_files_${host.id}").performClick()

        // The line opens the files, not the terminal behind the rest of the card.
        assertThat(filesOpened).isEqualTo(1)
        assertThat(opened).isZero()
    }

    @Test
    fun unfinishedOnesSayHowManyWait() {
        show(HostTransfers(active = 0, percent = null, unfinished = 3))

        composeTestRule.onNodeWithText(context.resources.getQuantityString(R.plurals.shelldon_session_files_unfinished, 3, 3)).assertIsDisplayed()
    }

    @Test
    fun aSessionWithoutTransfersHasNoSuchLine() {
        show(null)

        composeTestRule.onNodeWithTag("shelldon_session_files_${host.id}").assertDoesNotExist()
    }
}
