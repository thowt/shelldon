/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import org.assertj.core.api.Assertions.assertThat
import org.connectbot.shelldon.sftp.FolderFailure
import org.connectbot.shelldon.sftp.FolderResult
import org.connectbot.shelldon.sftp.SftpProblem
import org.junit.Test

class TransferSummaryTest {
    private fun transfer(
        id: Long,
        status: TransferStatus,
        done: Long = 0,
        total: Long? = 100,
        upload: Boolean = false,
        name: String = "file$id",
    ) = TransferUi(id, name, upload, done = done, total = total, status = status)

    private fun folder(phase: FolderPhase, bytesDone: Long = 0, bytesTotal: Long = 1000, failures: List<FolderFailure> = emptyList()) = FolderJobUi(
        name = "photos",
        phase = phase,
        bytesDone = bytesDone,
        bytesTotal = bytesTotal,
        result = if (phase == FolderPhase.DONE) FolderResult(downloaded = 1, alreadyThere = 0, keptDifferent = 0, failures = failures, renamed = 0) else null,
    )

    private fun summary(vararg hosts: Pair<String, QueueState>) = TransferSummary.of(hosts.toList())

    @Test
    fun nothingGoingOnIsAnEmptySummary() {
        val s = summary("host" to QueueState())
        assertThat(s.active).isZero()
        assertThat(s.done).isZero()
        assertThat(s.failed).isZero()
        assertThat(s.current).isNull()
        assertThat(s.indeterminate).isTrue()
        assertThat(s.percent).isZero()
    }

    @Test
    fun runningAndWaitingCountAsActiveAndStoppedOnesDoNotCountAtAll() {
        val s = summary(
            "host" to QueueState(
                listOf(
                    transfer(1, TransferStatus.RUNNING),
                    transfer(2, TransferStatus.QUEUED),
                    transfer(3, TransferStatus.DONE),
                    transfer(4, TransferStatus.FAILED),
                    transfer(5, TransferStatus.CANCELLED),
                ),
            ),
        )
        assertThat(s.active).isEqualTo(2)
        assertThat(s.done).isEqualTo(1)
        assertThat(s.failed).isEqualTo(1)
    }

    @Test
    fun bytesAddUpOverTheActiveTransfers() {
        val s = summary(
            "host" to QueueState(
                listOf(
                    transfer(1, TransferStatus.RUNNING, done = 50, total = 200),
                    transfer(2, TransferStatus.QUEUED, done = 0, total = 200),
                    // Finished ones are not part of the bar.
                    transfer(3, TransferStatus.DONE, done = 999, total = 999),
                ),
            ),
        )
        assertThat(s.bytesDone).isEqualTo(50)
        assertThat(s.bytesTotal).isEqualTo(400)
        assertThat(s.indeterminate).isFalse()
        assertThat(s.percent).isEqualTo(12)
    }

    @Test
    fun oneUnknownSizeMakesTheBarIndeterminate() {
        val s = summary(
            "host" to QueueState(
                listOf(
                    transfer(1, TransferStatus.RUNNING, done = 50, total = 200),
                    transfer(2, TransferStatus.QUEUED, total = null),
                ),
            ),
        )
        assertThat(s.indeterminate).isTrue()
        assertThat(s.percent).isZero()
    }

    @Test
    fun theBarNeverGoesPastTheEnd() {
        val s = summary("host" to QueueState(listOf(transfer(1, TransferStatus.RUNNING, done = 500, total = 100))))
        assertThat(s.percent).isEqualTo(100)
    }

    @Test
    fun theRunningTransferIsTheOneNamedAndItsDirectionIsKept() {
        val s = summary(
            "alpha" to QueueState(
                listOf(
                    transfer(1, TransferStatus.QUEUED, name = "later.txt"),
                    transfer(2, TransferStatus.RUNNING, name = "now.txt", upload = true),
                ),
            ),
        )
        assertThat(s.current).isEqualTo(CurrentTransfer(TransferKind.UPLOAD, "now.txt", "alpha"))
    }

    @Test
    fun aWaitingTransferIsNamedWhenNothingRuns() {
        val s = summary("alpha" to QueueState(listOf(transfer(1, TransferStatus.QUEUED, name = "later.txt"))))
        assertThat(s.current).isEqualTo(CurrentTransfer(TransferKind.DOWNLOAD, "later.txt", "alpha"))
    }

    @Test
    fun aFolderDownloadCountsAndKeepsItsBytes() {
        val s = summary("alpha" to QueueState(folder = folder(FolderPhase.DOWNLOADING, bytesDone = 250, bytesTotal = 1000)))
        assertThat(s.active).isEqualTo(1)
        assertThat(s.percent).isEqualTo(25)
        assertThat(s.current).isEqualTo(CurrentTransfer(TransferKind.FOLDER, "photos", "alpha"))
    }

    @Test
    fun aFinishedFolderCountsAsDoneOrAsFailedIfAnyFileFailed() {
        val clean = summary("alpha" to QueueState(folder = folder(FolderPhase.DONE)))
        assertThat(clean.done).isEqualTo(1)
        assertThat(clean.failed).isZero()
        val partly = summary("alpha" to QueueState(folder = folder(FolderPhase.DONE, failures = listOf(FolderFailure("/a", SftpProblem.OTHER, "x")))))
        assertThat(partly.done).isZero()
        assertThat(partly.failed).isEqualTo(1)
        val failed = summary("alpha" to QueueState(folder = folder(FolderPhase.FAILED)))
        assertThat(failed.failed).isEqualTo(1)
    }

    @Test
    fun aFolderThatIsStoppedOrStillBeingAskedAboutDoesNotCount() {
        val s = summary(
            "alpha" to QueueState(folder = folder(FolderPhase.CANCELLED)),
            "beta" to QueueState(folder = folder(FolderPhase.CONFIRM)),
        )
        assertThat(s).isEqualTo(TransferSummary(bytesTotal = 0))
    }

    @Test
    fun hostsAreAddedUp() {
        val s = summary(
            "alpha" to QueueState(listOf(transfer(1, TransferStatus.RUNNING, done = 10, total = 100))),
            "beta" to QueueState(listOf(transfer(1, TransferStatus.RUNNING, done = 30, total = 100)), folder = folder(FolderPhase.DONE)),
        )
        assertThat(s.active).isEqualTo(2)
        assertThat(s.done).isEqualTo(1)
        assertThat(s.bytesDone).isEqualTo(40)
        assertThat(s.bytesTotal).isEqualTo(200)
        assertThat(s.current?.host).isEqualTo("alpha")
    }

    @Test
    fun theShapeIgnoresProgressButNotTheCounts() {
        val a = summary("h" to QueueState(listOf(transfer(1, TransferStatus.RUNNING, done = 10))))
        val b = summary("h" to QueueState(listOf(transfer(1, TransferStatus.RUNNING, done = 90))))
        val c = summary("h" to QueueState(listOf(transfer(1, TransferStatus.DONE))))
        assertThat(a.shape).isEqualTo(b.shape)
        assertThat(a.shape).isNotEqualTo(c.shape)
    }
}
