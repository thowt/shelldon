/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.R
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SftpTransferNotifierTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifier = SftpTransferNotifier(context)

    private val upload = CurrentTransfer(TransferKind.UPLOAD, "report.pdf", "build box")

    @Before
    fun clear() {
        manager.cancelAll()
    }

    private fun posted(): List<Notification> = shadowOf(manager).allNotifications

    private fun title(n: Notification) = n.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun nothingIsPostedWhileTheAppIsOnScreen() {
        notifier.update(TransferSummary(active = 1, bytesDone = 5, bytesTotal = 10, current = upload), appVisible = true)
        assertThat(posted()).isEmpty()
    }

    @Test
    fun aRunningTransferShowsItsNameHostAndProgress() {
        notifier.update(TransferSummary(active = 1, bytesDone = 50, bytesTotal = 200, current = upload), appVisible = false)
        val n = posted().single()
        assertThat(title(n)).isEqualTo(context.getString(R.string.shelldon_transfers_title_upload, "report.pdf"))
        assertThat(n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT).toString()).isEqualTo("build box")
        assertThat(n.extras.getInt(Notification.EXTRA_PROGRESS)).isEqualTo(25)
        assertThat(n.extras.getInt(Notification.EXTRA_PROGRESS_MAX)).isEqualTo(100)
        assertThat(n.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)).isFalse()
        assertThat(n.flags and Notification.FLAG_ONGOING_EVENT).isNotZero()
    }

    @Test
    fun aRunningTransferCanBeStoppedFromTheNotification() {
        notifier.update(TransferSummary(active = 1, current = upload), appVisible = false)
        val action = posted().single().actions.single()

        assertThat(action.title.toString()).isEqualTo(context.getString(R.string.shelldon_transfers_stop))
        val pending = shadowOf(action.actionIntent)
        assertThat(pending.isBroadcastIntent).isTrue()
        assertThat(pending.savedIntent.action).isEqualTo(SftpStopReceiver.ACTION_STOP)
        assertThat(pending.savedIntent.component?.className).isEqualTo(SftpStopReceiver::class.java.name)
        assertThat(pending.flags and PendingIntent.FLAG_IMMUTABLE).isNotZero()

        notifier.update(TransferSummary(active = 2, current = upload), appVisible = false)
        assertThat(posted().single().actions.single().title.toString()).isEqualTo(context.getString(R.string.shelldon_transfers_stop_all))
    }

    @Test
    fun noOtherAppCanPressStop() {
        val receiver = context.packageManager.getReceiverInfo(ComponentName(context, SftpStopReceiver::class.java), 0)

        assertThat(receiver.exported).isFalse()
    }

    @Test
    fun aDownloadAndAFolderAreNamedForWhatTheyAre() {
        notifier.update(TransferSummary(active = 1, current = CurrentTransfer(TransferKind.DOWNLOAD, "a.zip", "h")), appVisible = false)
        assertThat(title(posted().single())).isEqualTo(context.getString(R.string.shelldon_transfers_title_download, "a.zip"))
        notifier.update(TransferSummary(active = 1, current = CurrentTransfer(TransferKind.FOLDER, "photos", "h")), appVisible = false)
        assertThat(title(posted().single())).isEqualTo(context.getString(R.string.shelldon_transfers_title_folder, "photos"))
    }

    @Test
    fun severalTransfersAreCountedInsteadOfNamed() {
        notifier.update(TransferSummary(active = 3, bytesDone = 1, bytesTotal = 3, current = upload), appVisible = false)
        val n = posted().single()
        assertThat(title(n)).isEqualTo(context.resources.getQuantityString(R.plurals.shelldon_transfers_title_many, 3, 3))
        assertThat(title(n)).doesNotContain("report.pdf")
    }

    @Test
    fun anUnknownSizeShowsAnIndeterminateBar() {
        notifier.update(TransferSummary(active = 1, current = upload), appVisible = false)
        assertThat(posted().single().extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)).isTrue()
    }

    @Test
    fun theLockScreenShowsNoNamesAndNothingGoesToAWatch() {
        notifier.update(TransferSummary(active = 1, bytesDone = 1, bytesTotal = 2, current = upload), appVisible = false)
        val n = posted().single()
        assertThat(n.visibility).isEqualTo(Notification.VISIBILITY_PRIVATE)
        val lockScreen = n.publicVersion
        assertThat(lockScreen).isNotNull()
        assertThat(title(lockScreen)).isEqualTo(context.getString(R.string.shelldon_transfers_public))
        assertThat(title(lockScreen)).doesNotContain("report.pdf")
        assertThat(lockScreen.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)).isNull()
        assertThat(n.flags and Notification.FLAG_LOCAL_ONLY).isNotZero()
    }

    @Test
    fun whenEverythingIsOverTheNotificationSaysSoAndGoesAwayByItself() {
        notifier.update(TransferSummary(active = 1, bytesDone = 1, bytesTotal = 2, current = upload), appVisible = false)
        notifier.update(TransferSummary(done = 2), appVisible = false)
        // The same notification, changed: not a second one next to it.
        val n = posted().single()
        assertThat(title(n)).isEqualTo(context.resources.getQuantityString(R.plurals.shelldon_transfers_finished, 2, 2))
        assertThat(n.flags and Notification.FLAG_ONGOING_EVENT).isZero()
        assertThat(n.flags and Notification.FLAG_AUTO_CANCEL).isNotZero()
        assertThat(n.extras.getInt(Notification.EXTRA_PROGRESS_MAX)).isZero()
    }

    @Test
    fun failuresAreCounted() {
        notifier.update(TransferSummary(done = 2, failed = 1), appVisible = false)
        val n = posted().single()
        assertThat(title(n)).isEqualTo(context.getString(R.string.shelldon_transfers_finished_problems))
        assertThat(n.extras.getCharSequence(Notification.EXTRA_TEXT).toString()).isEqualTo(context.getString(R.string.shelldon_transfers_finished_counts, 2, 1))
    }

    @Test
    fun theNotificationGoesWhenThereIsNothingLeftToTellOrTheAppComesBack() {
        notifier.update(TransferSummary(active = 1, current = upload), appVisible = false)
        notifier.update(TransferSummary(), appVisible = false)
        assertThat(posted()).isEmpty()
        notifier.update(TransferSummary(done = 1), appVisible = false)
        assertThat(posted()).hasSize(1)
        notifier.update(TransferSummary(done = 1), appVisible = true)
        assertThat(posted()).isEmpty()
    }
}
