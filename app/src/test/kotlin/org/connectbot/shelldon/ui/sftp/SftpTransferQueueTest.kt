/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.R
import org.connectbot.shelldon.sftp.FakeSftpClient
import org.connectbot.shelldon.sftp.FolderFailure
import org.connectbot.shelldon.sftp.FolderProgress
import org.connectbot.shelldon.sftp.FolderResult
import org.connectbot.shelldon.sftp.SftpFailure
import org.connectbot.shelldon.sftp.SftpProblem
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class SftpTransferQueueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queue = SftpTransferQueue(scope, Dispatchers.IO)
    private val fake = FakeSftpClient()
    private val opens = AtomicInteger()
    private val opener = ChannelOpener {
        opens.incrementAndGet()
        fake
    }

    @After
    fun stop() {
        scope.cancel()
    }

    private fun transfer(name: String = "file", total: Long? = 100) = TransferUi(queue.nextId(), name, upload = false, total = total)

    private fun status(id: Long): TransferStatus? = queue.state.value.transfers.firstOrNull { it.id == id }?.status

    private fun await(what: String, check: (QueueState) -> Boolean): QueueState = runBlocking {
        try {
            withTimeout(WAIT_MILLIS) { queue.state.first(check) }
        } catch (e: TimeoutCancellationException) {
            throw AssertionError("Gave up waiting for: $what, state is ${queue.state.value}")
        }
    }

    private fun awaitStatus(id: Long, expected: TransferStatus) = await("transfer $id to be $expected") { s -> s.transfers.any { it.id == id && it.status == expected } }

    private fun awaitTrue(what: String, check: () -> Boolean) = runBlocking {
        withTimeout(WAIT_MILLIS) {
            while (!check()) delay(10)
        }
    }

    @Test
    fun aTransferRunsAndIsDone() {
        val id = queue.enqueue(opener, transfer(total = 50)) { _, _ -> }
        awaitStatus(id, TransferStatus.DONE)
        val done = queue.state.value.transfers.single()
        assertThat(done.done).isEqualTo(50)
        assertThat(queue.state.value.busy).isFalse()
    }

    @Test
    fun theWorkGetsTheChannelAndItsOwnId() {
        var seenClient: Any? = null
        var seenId = -1L
        val id = queue.enqueue(opener, transfer()) { client, workId ->
            seenClient = client
            seenId = workId
        }
        awaitStatus(id, TransferStatus.DONE)
        assertThat(seenClient).isSameAs(fake)
        assertThat(seenId).isEqualTo(id)
    }

    @Test
    fun transfersRunOneAtATime() {
        val gate = CompletableDeferred<Unit>()
        val first = queue.enqueue(opener, transfer("first")) { _, _ -> gate.await() }
        awaitStatus(first, TransferStatus.RUNNING)
        val second = queue.enqueue(opener, transfer("second")) { _, _ -> }
        // The second one has to wait, however long the first one takes.
        Thread.sleep(200)
        assertThat(status(second)).isEqualTo(TransferStatus.QUEUED)
        assertThat(queue.state.value.busy).isTrue()
        gate.complete(Unit)
        awaitStatus(first, TransferStatus.DONE)
        awaitStatus(second, TransferStatus.DONE)
    }

    @Test
    fun oneChannelServesTheWholeQueueAndIsClosedWhenItIsEmpty() {
        val gate = CompletableDeferred<Unit>()
        val first = queue.enqueue(opener, transfer("first")) { _, _ -> gate.await() }
        val second = queue.enqueue(opener, transfer("second")) { _, _ -> }
        awaitStatus(first, TransferStatus.RUNNING)
        gate.complete(Unit)
        awaitStatus(second, TransferStatus.DONE)
        awaitTrue("the channel to be closed") { !fake.isOpen }
        assertThat(opens.get()).isEqualTo(1)
    }

    @Test
    fun aLaterTransferOpensANewChannel() {
        val first = queue.enqueue(opener, transfer("first")) { _, _ -> }
        awaitStatus(first, TransferStatus.DONE)
        awaitTrue("the channel to be closed") { !fake.isOpen }
        val second = queue.enqueue(opener, transfer("second")) { _, _ -> }
        awaitStatus(second, TransferStatus.DONE)
        assertThat(opens.get()).isEqualTo(2)
    }

    @Test
    fun stoppingARunningTransferCleansUpAndMarksItStopped() {
        val gate = CompletableDeferred<Unit>()
        val cleaned = AtomicInteger()
        val id = queue.enqueue(opener, transfer(), cleanUp = { cleaned.incrementAndGet() }) { _, _ -> gate.await() }
        awaitStatus(id, TransferStatus.RUNNING)
        queue.cancel(id)
        awaitStatus(id, TransferStatus.CANCELLED)
        assertThat(cleaned.get()).isEqualTo(1)
        assertThat(queue.state.value.busy).isFalse()
    }

    @Test
    fun aWaitingTransferCanBeStoppedBeforeItStarts() {
        val gate = CompletableDeferred<Unit>()
        val first = queue.enqueue(opener, transfer("first")) { _, _ -> gate.await() }
        awaitStatus(first, TransferStatus.RUNNING)
        var ran = false
        val second = queue.enqueue(opener, transfer("second")) { _, _ -> ran = true }
        queue.cancel(second)
        awaitStatus(second, TransferStatus.CANCELLED)
        gate.complete(Unit)
        awaitStatus(first, TransferStatus.DONE)
        assertThat(ran).isFalse()
    }

    @Test
    fun aFailureIsReportedAndTheNextTransferStillRuns() {
        val cleaned = AtomicInteger()
        val failing = queue.enqueue(opener, transfer("bad"), cleanUp = { cleaned.incrementAndGet() }) { _, _ ->
            throw SftpFailure(SftpProblem.NOT_FOUND, "no such file")
        }
        val fine = queue.enqueue(opener, transfer("good")) { _, _ -> }
        awaitStatus(failing, TransferStatus.FAILED)
        awaitStatus(fine, TransferStatus.DONE)
        val failed = queue.state.value.transfers.first { it.id == failing }
        assertThat(failed.problem).isEqualTo(R.string.shelldon_sftp_problem_not_found)
        assertThat(failed.problemDetail).isEqualTo("no such file")
        assertThat(cleaned.get()).isEqualTo(1)
    }

    @Test
    fun aLocalFileProblemIsReported() {
        val id = queue.enqueue(opener, transfer()) { _, _ -> throw IOException("disk full") }
        awaitStatus(id, TransferStatus.FAILED)
        val failed = queue.state.value.transfers.single()
        assertThat(failed.problem).isEqualTo(R.string.shelldon_sftp_err_local)
        assertThat(failed.problemDetail).isEqualTo("disk full")
    }

    @Test
    fun aLostConnectionFailsTheTransferTellsTheScreenAndDropsTheChannel() {
        val lostEvents = CopyOnWriteArrayList<Unit>()
        // Undispatched, so it is listening before anything can be sent.
        val collector = scope.launch(start = CoroutineStart.UNDISPATCHED) { queue.lost.collect { lostEvents.add(Unit) } }
        try {
            val id = queue.enqueue(opener, transfer()) { _, _ -> throw SftpFailure(SftpProblem.CONNECTION_LOST) }
            awaitStatus(id, TransferStatus.FAILED)
            awaitTrue("the screen to be told") { lostEvents.isNotEmpty() }
            assertThat(queue.state.value.transfers.single().problem).isEqualTo(R.string.shelldon_sftp_problem_lost)
            awaitTrue("the channel to be closed") { !fake.isOpen }
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun aChannelThatCannotBeOpenedFailsTheTransfer() {
        val broken = ChannelOpener { throw SftpFailure(SftpProblem.CONNECTION_LOST) }
        val id = queue.enqueue(broken, transfer()) { _, _ -> error("not reached") }
        awaitStatus(id, TransferStatus.FAILED)
        assertThat(queue.state.value.transfers.single().problem).isEqualTo(R.string.shelldon_sftp_problem_lost)
    }

    @Test
    fun afterRunsWhenTheTransferWorkedOrFailedButNotWhenItWasStopped() {
        val calls = AtomicInteger()
        val worked = queue.enqueue(opener, transfer("worked"), after = { calls.incrementAndGet() }) { _, _ -> }
        awaitStatus(worked, TransferStatus.DONE)
        val failed = queue.enqueue(opener, transfer("failed"), after = { calls.incrementAndGet() }) { _, _ -> throw SftpFailure(SftpProblem.OTHER, "x") }
        awaitStatus(failed, TransferStatus.FAILED)
        awaitTrue("both to have run after") { calls.get() == 2 }
        val gate = CompletableDeferred<Unit>()
        val stopped = queue.enqueue(opener, transfer("stopped"), after = { calls.incrementAndGet() }) { _, _ -> gate.await() }
        awaitStatus(stopped, TransferStatus.RUNNING)
        queue.cancel(stopped)
        awaitStatus(stopped, TransferStatus.CANCELLED)
        Thread.sleep(200)
        assertThat(calls.get()).isEqualTo(2)
    }

    @Test
    fun releaseRunsWhateverHappenedToTheTransfer() {
        val released = AtomicInteger()
        val worked = queue.enqueue(opener, transfer("worked"), release = { released.incrementAndGet() }) { _, _ -> }
        awaitStatus(worked, TransferStatus.DONE)
        val failed = queue.enqueue(opener, transfer("failed"), release = { released.incrementAndGet() }) { _, _ -> throw SftpFailure(SftpProblem.OTHER, "x") }
        awaitStatus(failed, TransferStatus.FAILED)
        val gate = CompletableDeferred<Unit>()
        val running = queue.enqueue(opener, transfer("running")) { _, _ -> gate.await() }
        awaitStatus(running, TransferStatus.RUNNING)
        // Never started: it was stopped while it waited.
        val waiting = queue.enqueue(opener, transfer("waiting"), release = { released.incrementAndGet() }) { _, _ -> }
        queue.cancel(waiting)
        awaitStatus(waiting, TransferStatus.CANCELLED)
        gate.complete(Unit)
        awaitTrue("all three to have been given back") { released.get() == 3 }
    }

    @Test
    fun aReleaseThatThrowsDoesNotStopTheQueue() {
        val first = queue.enqueue(opener, transfer("first"), release = { error("boom") }) { _, _ -> }
        val second = queue.enqueue(opener, transfer("second")) { _, _ -> }
        awaitStatus(first, TransferStatus.DONE)
        awaitStatus(second, TransferStatus.DONE)
    }

    @Test
    fun dismissingRemovesOnlyTransfersThatAreOver() {
        val gate = CompletableDeferred<Unit>()
        val finished = queue.enqueue(opener, transfer("finished")) { _, _ -> }
        awaitStatus(finished, TransferStatus.DONE)
        val running = queue.enqueue(opener, transfer("running")) { _, _ -> gate.await() }
        awaitStatus(running, TransferStatus.RUNNING)
        queue.dismiss(finished)
        queue.dismiss(running)
        assertThat(queue.state.value.transfers.map { it.id }).containsExactly(running)
        gate.complete(Unit)
    }

    @Test
    fun progressIsReportedAndResumeIsShown() {
        var shown = -1L
        val id = queue.enqueue(opener, transfer(total = 1000)) { _, workId ->
            queue.setResumedFrom(workId, 400)
            queue.progressTo(workId)(700)
            shown = queue.state.value.transfers.single().done
        }
        awaitStatus(id, TransferStatus.DONE)
        assertThat(shown).isEqualTo(700)
        assertThat(queue.state.value.transfers.single().resumedFrom).isEqualTo(400)
    }

    @Test
    fun theQueueTellsWhenSomethingChanged() {
        val changes = AtomicInteger()
        val noisy = SftpTransferQueue(scope, Dispatchers.IO, onChange = { changes.incrementAndGet() })
        val id = noisy.enqueue(opener, TransferUi(noisy.nextId(), "x", upload = false, total = 1)) { _, _ -> }
        runBlocking { withTimeout(WAIT_MILLIS) { noisy.state.first { s -> s.transfers.any { it.id == id && it.status == TransferStatus.DONE } } } }
        // Queued, running, done.
        assertThat(changes.get()).isGreaterThanOrEqualTo(3)
    }

    @Test
    fun aChangeCallbackThatThrowsDoesNotStopATransfer() {
        val grumpy = SftpTransferQueue(scope, Dispatchers.IO, onChange = { error("no notifications today") })
        val id = grumpy.enqueue(opener, TransferUi(grumpy.nextId(), "x", upload = false, total = 1)) { _, _ -> }
        runBlocking { withTimeout(WAIT_MILLIS) { grumpy.state.first { s -> s.transfers.any { it.id == id && it.status == TransferStatus.DONE } } } }
    }

    // --- Folder ---

    private fun folderResult(failures: List<FolderFailure> = emptyList()) = FolderResult(downloaded = 3, alreadyThere = 0, keptDifferent = 0, failures = failures, renamed = 0)

    private fun awaitFolder(phase: FolderPhase) = await("the folder to be $phase") { it.folder?.phase == phase }

    @Test
    fun aFolderDownloadShowsProgressAndItsResult() {
        queue.startFolder(opener, "photos", filesTotal = 3, bytesTotal = 300) { _, progress ->
            progress(FolderProgress(filesDone = 1, filesTotal = 3, bytesDone = 100, bytesTotal = 300, currentName = "a"))
            folderResult()
        }
        val done = awaitFolder(FolderPhase.DONE).folder!!
        assertThat(done.name).isEqualTo("photos")
        assertThat(done.filesDone).isEqualTo(3)
        assertThat(done.bytesDone).isEqualTo(300)
        assertThat(done.firstFailure).isNull()
        assertThat(queue.state.value.busy).isFalse()
    }

    @Test
    fun aFolderDownloadNamesTheFirstFileThatFailed() {
        queue.startFolder(opener, "photos", filesTotal = 3, bytesTotal = 300) { _, _ ->
            folderResult(listOf(FolderFailure("/photos/b.jpg", SftpProblem.PERMISSION_DENIED, "")))
        }
        val done = awaitFolder(FolderPhase.DONE).folder!!
        assertThat(done.firstFailure?.path).isEqualTo("/photos/b.jpg")
        assertThat(done.firstFailure?.problem).isEqualTo(R.string.shelldon_sftp_problem_permission)
    }

    @Test
    fun aFolderDownloadThatLosesTheConnectionFails() {
        queue.startFolder(opener, "photos", filesTotal = 3, bytesTotal = 300) { _, _ -> throw SftpFailure(SftpProblem.CONNECTION_LOST) }
        val failed = awaitFolder(FolderPhase.FAILED).folder!!
        assertThat(failed.problem).isEqualTo(R.string.shelldon_sftp_problem_lost)
    }

    @Test
    fun aFolderDownloadCanBeStopped() {
        val gate = CompletableDeferred<Unit>()
        queue.startFolder(opener, "photos", filesTotal = 3, bytesTotal = 300) { _, _ ->
            gate.await()
            folderResult()
        }
        awaitFolder(FolderPhase.DOWNLOADING)
        queue.cancelFolder()
        awaitFolder(FolderPhase.CANCELLED)
        assertThat(queue.state.value.busy).isFalse()
    }

    @Test
    fun aFolderWaitsForARunningTransferAndAFinishedCardCanBeDismissed() {
        val gate = CompletableDeferred<Unit>()
        val single = queue.enqueue(opener, transfer("single")) { _, _ -> gate.await() }
        awaitStatus(single, TransferStatus.RUNNING)
        var started = false
        queue.startFolder(opener, "photos", filesTotal = 1, bytesTotal = 1) { _, _ ->
            started = true
            folderResult()
        }
        Thread.sleep(200)
        assertThat(started).isFalse()
        assertThat(queue.state.value.folder?.phase).isEqualTo(FolderPhase.DOWNLOADING)
        gate.complete(Unit)
        awaitFolder(FolderPhase.DONE)
        queue.dismissFolder()
        assertThat(queue.state.value.folder).isNull()
    }

    @Test
    fun aSecondFolderDownloadIsNotStartedWhileOneIsActive() {
        val gate = CompletableDeferred<Unit>()
        queue.startFolder(opener, "first", filesTotal = 1, bytesTotal = 1) { _, _ ->
            gate.await()
            folderResult()
        }
        awaitFolder(FolderPhase.DOWNLOADING)
        var secondRan = false
        queue.startFolder(opener, "second", filesTotal = 1, bytesTotal = 1) { _, _ ->
            secondRan = true
            folderResult()
        }
        assertThat(queue.state.value.folder?.name).isEqualTo("first")
        gate.complete(Unit)
        awaitFolder(FolderPhase.DONE)
        assertThat(secondRan).isFalse()
    }

    @Test
    fun dismissingAFolderCardKeepsOneThatIsStillRunning() {
        val gate = CompletableDeferred<Unit>()
        queue.startFolder(opener, "photos", filesTotal = 1, bytesTotal = 1) { _, _ ->
            gate.await()
            folderResult()
        }
        awaitFolder(FolderPhase.DOWNLOADING)
        queue.dismissFolder()
        assertThat(queue.state.value.folder?.phase).isEqualTo(FolderPhase.DOWNLOADING)
        gate.complete(Unit)
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
