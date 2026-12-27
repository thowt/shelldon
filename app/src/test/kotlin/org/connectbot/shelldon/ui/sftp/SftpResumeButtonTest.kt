/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

@file:Suppress("NewApi")

package org.connectbot.shelldon.ui.sftp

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
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Resume button on the cards of unfinished transfers. */
@RunWith(AndroidJUnit4::class)
class SftpResumeButtonTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val interrupted = TransferUi(1, "a.bin", upload = false, total = 100, status = TransferStatus.INTERRUPTED, resumable = true, savedKey = "a")

    @Test
    fun anUnfinishedTransferSaysSoAndCanBeResumed() {
        var resumed = 0
        composeTestRule.setContent {
            ConnectBotTheme { TransferCard(transfer = interrupted, onCancel = {}, onDismiss = {}, onResume = { resumed++ }) }
        }

        composeTestRule.onNodeWithText(context.getString(R.string.shelldon_sftp_interrupted)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("sftp_transfer_resume_a.bin").performClick()

        assertThat(resumed).isEqualTo(1)
    }

    @Test
    fun withoutAConnectionThereIsNoButton() {
        composeTestRule.setContent { ConnectBotTheme { TransferCard(transfer = interrupted, onCancel = {}, onDismiss = {}) } }

        composeTestRule.onNodeWithTag("sftp_transfer_resume_a.bin").assertDoesNotExist()
        composeTestRule.onNodeWithTag("sftp_transfer_close_a.bin").assertIsDisplayed()
    }

    @Test
    fun anUnfinishedFolderCanBeResumed() {
        var resumed = 0
        val job = FolderJobUi("proj", FolderPhase.INTERRUPTED, filesTotal = 3, bytesTotal = 10, savedKey = "f")
        composeTestRule.setContent {
            ConnectBotTheme { FolderCard(job = job, onCancel = {}, onDismiss = {}, onResume = { resumed++ }) }
        }

        composeTestRule.onNodeWithTag("sftp_folder_resume").performClick()

        assertThat(resumed).isEqualTo(1)
    }
}
