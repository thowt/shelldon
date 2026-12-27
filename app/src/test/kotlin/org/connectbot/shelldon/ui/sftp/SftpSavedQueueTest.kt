/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.shelldon.sftp.FakeSftpClient
import org.connectbot.shelldon.sftp.FolderFailure
import org.connectbot.shelldon.sftp.FolderResult
import org.connectbot.shelldon.sftp.SftpProblem
import org.junit.After
import org.junit.Test
import java.io.IOException

/** What the queue saves, shows again, and stops. */
class SftpSavedQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ledger = RecordingLedger()
    private val queue = SftpTransferQueue(scope, Dispatchers.IO, ledger = ledger)
    private val fake = FakeSftpClient()
    private val opener = ChannelOpener { fake }

    @After
    fun stop() {
        scope.cancel()
    }

    private fun card(name: String) = TransferUi(queue.nextId(), name, upload = false, total = 100)

    private fun await(what: String, check: (QueueState) -> Boolean): QueueState = runBlocking {
        try {
            withTimeout(WAIT_MILLIS) { queue.state.first(check) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Gave up waiting for: $what, state is ${queue.state.value}")
        }
    }

    private fun awaitTrue(what: String, check: () -> Boolean) = runBlocking {
        try {
            withTimeout(WAIT_MILLIS) {
                while (!check()) delay(10)
            }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Gave up waiting for: $what, ledger saw ${ledger.events}")
        }
    }

    private fun awaitStatus(id: Long, expected: TransferStatus) = await("transfer $id to be $expected") { s -> s.transfers.any { it.id == id && it.status == expected } }

    private fun awaitFolder(expected: FolderPhase) = await("the folder to be $expected") { it.folder?.phase == expected }

    private fun transferOf(id: Long) = queue.state.value.transfers.single { it.id == id }

    @Test
    fun aSavedTransferIsKeptUntilItHasWorked() {
        val id = queue.enqueue(opener, card("a"), saved = savedDownload("a")) { _, _ -> }

        awaitStatus(id, TransferStatus.DONE)

        assertThat(ledger.events).containsExactly("keep a", "forget a")
        assertThat(transferOf(id).canBeStartedAgain).isFalse()
    }

    @Test
    fun aFailedOneStaysSavedAndCanBeTakenForAnotherTry() {
        val id = queue.enqueue(opener, card("a"), saved = savedDownload("a")) { _, _ -> throw IOException("disk full") }
        awaitStatus(id, TransferStatus.FAILED)

        assertThat(transferOf(id).canBeStartedAgain).isTrue()
        assertThat(queue.take(id)).isEqualTo("a")

        assertThat(queue.state.value.transfers).isEmpty()
        assertThat(ledger.events).containsExactly("keep a")
    }

    @Test
    fun removingAnUnfinishedCardGivesUpWhatWasSaved() {
        val id = queue.enqueue(opener, card("a"), saved = savedDownload("a")) { _, _ -> throw IOException("no") }
        awaitStatus(id, TransferStatus.FAILED)

        queue.dismiss(id)

        assertThat(queue.state.value.transfers).isEmpty()
        assertThat(ledger.events).containsExactly("keep a", "discard a")
    }

    @Test
    fun aTransferThatCannotBeStartedAgainOffersNothing() {
        val id = queue.enqueue(opener, card("a")) { _, _ -> throw IOException("no") }
        awaitStatus(id, TransferStatus.FAILED)

        assertThat(transferOf(id).canBeStartedAgain).isFalse()
        assertThat(queue.take(id)).isNull()
        assertThat(ledger.events).isEmpty()
    }

    @Test
    fun savedEntriesComeBackAsNotFinishedAndNothingRuns() {
        queue.restore(listOf(savedDownload("a"), savedUpload("b"), savedFolder("f")))

        val state = queue.state.value
        assertThat(state.transfers.map { it.name }).containsExactly("a", "b")
        assertThat(state.transfers.map { it.status }).containsOnly(TransferStatus.INTERRUPTED)
        assertThat(state.transfers.map { it.upload }).containsExactly(false, true)
        assertThat(state.transfers.all { it.canBeStartedAgain }).isTrue()
        assertThat(state.folder?.phase).isEqualTo(FolderPhase.INTERRUPTED)
        assertThat(state.folder?.canBeStartedAgain).isTrue()
        assertThat(state.busy).isFalse()
        assertThat(ledger.events).isEmpty()
    }

    @Test
    fun ofTwoSavedFoldersOnlyTheNewerIsKept() {
        queue.restore(listOf(savedFolder("older"), savedFolder("newer")))

        assertThat(queue.state.value.folder?.name).isEqualTo("newer")
        assertThat(ledger.events).containsExactly("discard older")
    }

    @Test
    fun stoppingEverythingStopsTheRunningAndTheWaitingAndKeepsThemSaved() {
        val running = queue.enqueue(opener, card("a"), saved = savedDownload("a")) { _, _ -> awaitCancellation() }
        val waiting = queue.enqueue(opener, card("b"), saved = savedDownload("b")) { _, _ -> }
        awaitStatus(running, TransferStatus.RUNNING)

        queue.stopAll()

        awaitStatus(running, TransferStatus.CANCELLED)
        awaitStatus(waiting, TransferStatus.CANCELLED)
        assertThat(ledger.events).containsExactly("keep a", "keep b")
        assertThat(queue.state.value.transfers.all { it.canBeStartedAgain }).isTrue()
    }

    @Test
    fun stoppingEverythingStopsAFolderDownloadToo() {
        queue.startFolder(opener, "f", 1, 1, saved = savedFolder("f")) { _, _ -> awaitCancellation() }
        awaitFolder(FolderPhase.DOWNLOADING)

        queue.stopAll()

        awaitFolder(FolderPhase.CANCELLED)
        assertThat(queue.state.value.folder?.canBeStartedAgain).isTrue()
        assertThat(ledger.events).containsExactly("keep f")
    }

    @Test
    fun aFolderThatArrivedWholeIsForgotten() {
        queue.startFolder(opener, "f", 1, 1, saved = savedFolder("f")) { _, _ -> FolderResult(1, 0, 0, emptyList(), 0) }

        awaitFolder(FolderPhase.DONE)

        assertThat(queue.state.value.folder?.canBeStartedAgain).isFalse()
        assertThat(ledger.events).containsExactly("keep f", "forget f")
    }

    @Test
    fun aFolderWithFilesLeftOverCanBeStartedAgain() {
        val result = FolderResult(1, 0, 0, listOf(FolderFailure("x", SftpProblem.PERMISSION_DENIED, "")), 0)
        queue.startFolder(opener, "f", 2, 2, saved = savedFolder("f")) { _, _ -> result }

        awaitFolder(FolderPhase.DONE)

        assertThat(queue.state.value.folder?.canBeStartedAgain).isTrue()
        assertThat(ledger.events).containsExactly("keep f")
        assertThat(queue.takeFolder()).isEqualTo("f")
        assertThat(queue.state.value.folder).isNull()
    }

    @Test
    fun aNewFolderDownloadReplacesAnUnfinishedOne() {
        queue.restore(listOf(savedFolder("old")))

        queue.startFolder(opener, "new", 1, 1, saved = savedFolder("new")) { _, _ -> awaitCancellation() }

        // The new one first: both may fill the same folder, and the access to it must not be given back between.
        awaitTrue("both to be told") { ledger.events.size == 2 }
        assertThat(ledger.events).containsExactly("keep new", "discard old")
    }

    private companion object {
        const val WAIT_MILLIS = 10_000L
    }
}
