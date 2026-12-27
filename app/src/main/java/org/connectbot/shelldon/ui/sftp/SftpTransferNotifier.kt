/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import org.connectbot.R

/** What one transfer notification is about, for the title. */
enum class TransferKind { UPLOAD, DOWNLOAD, FOLDER }

/** The transfer the notification names when there is only one, or the one that is running now. */
data class CurrentTransfer(val kind: TransferKind, val name: String, val host: String)

/**
 * The transfers of every host in one picture, for the notification: how many are going, how many ended
 * well or badly, and how far along the running ones are. Stopped transfers do not count: the person
 * stopped them and knows. Nor do those saved from an earlier run that were not started again.
 */
data class TransferSummary(
    val active: Int = 0,
    val done: Int = 0,
    val failed: Int = 0,
    val bytesDone: Long = 0,
    /** Zero when the size of something that is running is not known. */
    val bytesTotal: Long = 0,
    val current: CurrentTransfer? = null,
) {
    val indeterminate: Boolean get() = bytesTotal <= 0

    /** 0 to 100. */
    val percent: Int get() = if (bytesTotal <= 0) 0 else (bytesDone.coerceIn(0, bytesTotal) * 100 / bytesTotal).toInt()

    /** What matters for whether the notification has to be redone at once, not progress along the way. */
    val shape: Triple<Int, Int, Int> get() = Triple(active, done, failed)

    companion object {
        /** @param hosts the name of each host, with its transfers */
        fun of(hosts: List<Pair<String, QueueState>>): TransferSummary {
            var active = 0
            var done = 0
            var failed = 0
            var bytesDone = 0L
            var bytesTotal = 0L
            var unknownSize = false
            var running: CurrentTransfer? = null
            var waiting: CurrentTransfer? = null
            for ((host, state) in hosts) {
                for (transfer in state.transfers) {
                    when (transfer.status) {
                        TransferStatus.RUNNING, TransferStatus.QUEUED -> {
                            active++
                            bytesDone += transfer.done
                            val total = transfer.total
                            if (total == null || total <= 0) unknownSize = true else bytesTotal += total
                            val current = CurrentTransfer(if (transfer.upload) TransferKind.UPLOAD else TransferKind.DOWNLOAD, transfer.name, host)
                            if (transfer.status == TransferStatus.RUNNING) running = running ?: current else waiting = waiting ?: current
                        }

                        TransferStatus.DONE -> done++

                        TransferStatus.FAILED -> failed++

                        TransferStatus.CANCELLED, TransferStatus.INTERRUPTED -> Unit
                    }
                }
                val folder = state.folder
                if (folder != null) {
                    when (folder.phase) {
                        FolderPhase.DOWNLOADING -> {
                            active++
                            bytesDone += folder.bytesDone
                            if (folder.bytesTotal <= 0) unknownSize = true else bytesTotal += folder.bytesTotal
                            running = running ?: CurrentTransfer(TransferKind.FOLDER, folder.name, host)
                        }

                        FolderPhase.DONE -> if (folder.result?.failures?.isNotEmpty() == true) failed++ else done++

                        FolderPhase.FAILED -> failed++

                        else -> Unit
                    }
                }
            }
            return TransferSummary(
                active = active,
                done = done,
                failed = failed,
                bytesDone = bytesDone,
                bytesTotal = if (unknownSize) 0 else bytesTotal,
                current = running ?: waiting,
            )
        }
    }
}

/**
 * The notification for transfers that go on after the file screen is left. It shows only while the app
 * is out of sight: with the app open, the cards on the file screen say the same. File names are private:
 * the lock screen shows that something is being transferred, nothing more.
 */
class SftpTransferNotifier(private val context: Context) {
    private val manager: NotificationManager get() = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun update(summary: TransferSummary, appVisible: Boolean) {
        when {
            appVisible -> manager.cancel(TAG, ID)
            summary.active > 0 -> post(running(summary))
            summary.done + summary.failed > 0 -> post(finished(summary))
            else -> manager.cancel(TAG, ID)
        }
    }

    private fun post(notification: Notification) {
        createChannel()
        manager.notify(TAG, ID, notification)
    }

    private fun running(summary: TransferSummary): Notification {
        val current = summary.current
        val title = if (summary.active == 1 && current != null) {
            context.getString(
                when (current.kind) {
                    TransferKind.UPLOAD -> R.string.shelldon_transfers_title_upload
                    TransferKind.DOWNLOAD -> R.string.shelldon_transfers_title_download
                    TransferKind.FOLDER -> R.string.shelldon_transfers_title_folder
                },
                current.name,
            )
        } else {
            context.resources.getQuantityString(R.plurals.shelldon_transfers_title_many, summary.active, summary.active)
        }
        val progress = if (summary.indeterminate) {
            null
        } else {
            context.getString(
                R.string.shelldon_transfers_progress,
                Formatter.formatShortFileSize(context, summary.bytesDone),
                Formatter.formatShortFileSize(context, summary.bytesTotal),
            )
        }
        return base()
            .setContentTitle(title)
            .setContentText(progress)
            .setSubText(current?.host?.takeIf { it.isNotBlank() })
            .setProgress(100, summary.percent, summary.indeterminate)
            .setOngoing(true)
            .addAction(stopAction(summary.active))
            .build()
    }

    private fun finished(summary: TransferSummary): Notification {
        val title = if (summary.failed == 0) {
            context.resources.getQuantityString(R.plurals.shelldon_transfers_finished, summary.done, summary.done)
        } else {
            context.getString(R.string.shelldon_transfers_finished_problems)
        }
        val text = if (summary.failed == 0) null else context.getString(R.string.shelldon_transfers_finished_counts, summary.done, summary.failed)
        return base()
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(FINISHED_TIMEOUT_MILLIS)
            .build()
    }

    private fun base(): NotificationCompat.Builder = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.notification_icon)
        .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setSilent(true)
        .setOnlyAlertOnce(true)
        // Names of files and hosts stay off the lock screen and off a paired watch.
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setPublicVersion(
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.notification_icon)
                .setContentTitle(context.getString(R.string.shelldon_transfers_public))
                .build(),
        )
        .setLocalOnly(true)
        .setContentIntent(openApp())

    /** Stopping loses nothing: each transfer keeps its card and can be started again. */
    private fun stopAction(active: Int): NotificationCompat.Action {
        val intent = Intent(context, SftpStopReceiver::class.java).setAction(SftpStopReceiver.ACTION_STOP)
        val stop = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = context.getString(if (active > 1) R.string.shelldon_transfers_stop_all else R.string.shelldon_transfers_stop)
        return NotificationCompat.Action.Builder(0, label, stop)
            // Not from a locked phone that someone else picked up.
            .setAuthenticationRequired(true)
            .build()
    }

    private fun openApp(): PendingIntent? {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return null
        return PendingIntent.getActivity(context, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.shelldon_transfers_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    companion object {
        const val CHANNEL = "shelldon_file_transfers"
        private const val TAG = "shelldon.transfers"
        private const val ID = 1
        private const val FINISHED_TIMEOUT_MILLIS = 10L * 60 * 1000
    }
}
