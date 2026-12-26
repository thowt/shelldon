/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import androidx.annotation.StringRes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.connectbot.R
import org.connectbot.shelldon.sftp.FolderProgress
import org.connectbot.shelldon.sftp.FolderResult
import org.connectbot.shelldon.sftp.SftpFailure
import org.connectbot.shelldon.sftp.SftpProblem
import org.connectbot.sshlib.SftpClient
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Where a transfer gets its file channel from. Throws [SftpFailure] when there is no live connection to open one on. */
fun interface ChannelOpener {
    suspend fun open(): SftpClient
}

/** What the transfers of one host look like right now: the single files, and the one folder download. */
data class QueueState(
    val transfers: List<TransferUi> = emptyList(),
    val folder: FolderJobUi? = null,
) {
    /** True while something is running or waiting for its turn. */
    val busy: Boolean
        get() = transfers.any { it.status == TransferStatus.RUNNING || it.status == TransferStatus.QUEUED } || folder?.active == true
}

/** The sentence for a failure, as a string resource the screen and the notification can show. */
@StringRes
internal fun sftpProblemMessage(problem: SftpProblem): Int = when (problem) {
    SftpProblem.NOT_FOUND -> R.string.shelldon_sftp_problem_not_found
    SftpProblem.PERMISSION_DENIED -> R.string.shelldon_sftp_problem_permission
    SftpProblem.ALREADY_EXISTS -> R.string.shelldon_sftp_problem_exists
    SftpProblem.CONNECTION_LOST -> R.string.shelldon_sftp_problem_lost
    SftpProblem.UNSUPPORTED -> R.string.shelldon_sftp_problem_unsupported
    SftpProblem.TRUNCATED -> R.string.shelldon_sftp_problem_truncated
    SftpProblem.CHANGED -> R.string.shelldon_sftp_problem_changed
    SftpProblem.INVALID_NAME -> R.string.shelldon_sftp_problem_name
    SftpProblem.TOO_DEEP -> R.string.shelldon_sftp_problem_deep
    SftpProblem.OTHER -> R.string.shelldon_sftp_problem_other
}

/**
 * The transfers of one host. They do not belong to the file screen: this lives as long as the app
 * process, so a transfer goes on when the person leaves the screen, and the cards are still there
 * when they come back.
 *
 * Transfers run one at a time, since a single one already fills the link. They share one SFTP channel,
 * opened when the first one starts and closed when nothing is left, so a long list of small files does
 * not open a channel for each. A connection that ends fails what is running and what is waiting; the
 * half-finished parts stay where [org.connectbot.shelldon.sftp.SftpResume] keeps them, so starting a
 * transfer again continues where it stopped.
 *
 * Safe to call from any thread.
 */
class SftpTransferQueue(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val onChange: () -> Unit = {},
) {
    private val _state = MutableStateFlow(QueueState())
    val state: StateFlow<QueueState> = _state.asStateFlow()

    private val _lost = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits when a transfer found the connection gone, so a screen that is open can say so. */
    val lost: SharedFlow<Unit> = _lost.asSharedFlow()

    /** Shown in the notification; set by the screen that knows the host. */
    @Volatile
    var hostName: String = ""

    private val lock = Mutex()
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val nextId = AtomicLong(1)
    private val waiting = AtomicInteger(0)

    /** Guarded by [lock]. */
    private var channel: SftpClient? = null

    fun nextId(): Long = nextId.getAndIncrement()

    /**
     * Adds [transfer] to the queue and starts it when its turn comes.
     *
     * @param cleanUp runs when it fails or is stopped, for what the transfer left behind
     * @param after runs once it is over, whether it worked or not, unless it was stopped
     * @param release runs when it is over in any way, even if it never started, to give back what it held
     * @param work does the transfer on the channel; report progress through [progressTo]
     */
    fun enqueue(
        opener: ChannelOpener,
        transfer: TransferUi,
        cleanUp: suspend () -> Unit = {},
        after: () -> Unit = {},
        release: () -> Unit = {},
        work: suspend (client: SftpClient, id: Long) -> Unit,
    ): Long {
        val id = transfer.id
        _state.update { it.copy(transfers = it.transfers + transfer) }
        waiting.incrementAndGet()
        changed()
        // Started only once it is in the map, so a transfer that ends at once cannot leave its entry behind.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                lock.withLock { runTransfer(opener, id, cleanUp, work) }
            } catch (e: CancellationException) {
                // Also reached while still waiting for the lock.
                setStatus(id, TransferStatus.CANCELLED)
                throw e
            }
            after()
        }
        jobs[id] = job
        // Not in the job itself: a job that is stopped before its first line runs never runs a finally.
        job.invokeOnCompletion { cause -> over(id, release, cause) }
        job.start()
        return id
    }

    /** Whatever ended a transfer, even one stopped before it began: take it off the books and give back what it held. */
    private fun over(id: Long, release: () -> Unit, cause: Throwable?) {
        jobs.remove(id)
        if (cause != null) {
            _state.update { s ->
                s.copy(
                    transfers = s.transfers.map {
                        if (it.id != id || (it.status != TransferStatus.QUEUED && it.status != TransferStatus.RUNNING)) {
                            it
                        } else if (cause is CancellationException) {
                            it.copy(status = TransferStatus.CANCELLED)
                        } else {
                            Timber.e(cause, "Transfer ended unexpectedly")
                            it.copy(status = TransferStatus.FAILED, problem = R.string.shelldon_sftp_err_local, problemDetail = cause.message.orEmpty())
                        }
                    },
                )
            }
        }
        waiting.decrementAndGet()
        gaveBack(release)
        scope.launch { releaseWhenIdle() }
        changed()
    }

    /** Stops a transfer that is running or waiting. What it had copied stays, to continue from. */
    fun cancel(id: Long) {
        jobs[id]?.cancel()
    }

    /** Removes the card of a transfer that is over. A running or waiting one stays. */
    fun dismiss(id: Long) {
        _state.update { s -> s.copy(transfers = s.transfers.filterNot { it.id == id && it.status != TransferStatus.RUNNING && it.status != TransferStatus.QUEUED }) }
        changed()
    }

    /**
     * Copies a folder. [body] gets the channel and a function to report progress to, and returns what
     * happened to each file. Waits for a running single transfer first, as single transfers wait for it.
     */
    fun startFolder(
        opener: ChannelOpener,
        name: String,
        filesTotal: Int,
        bytesTotal: Long,
        release: () -> Unit = {},
        body: suspend (client: SftpClient, progress: (FolderProgress) -> Unit) -> FolderResult,
    ) {
        if (_state.value.folder?.active == true) return
        val job = FolderJobUi(name, FolderPhase.DOWNLOADING, filesTotal = filesTotal, bytesTotal = bytesTotal)
        _state.update { it.copy(folder = job) }
        waiting.incrementAndGet()
        changed()
        val running = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = lock.withLock {
                    val client = channel(opener)
                    withContext(io) { body(client) { progress -> folderProgress(progress) } }
                }
                val first = result.failures.firstOrNull()?.let {
                    FolderFailureUi(it.path, sftpProblemMessage(it.problem), if (it.problem == SftpProblem.OTHER) it.detail else "")
                }
                _state.update {
                    it.copy(
                        folder = job.copy(
                            phase = FolderPhase.DONE,
                            filesDone = filesTotal,
                            bytesDone = bytesTotal,
                            result = result,
                            firstFailure = first,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                _state.update { s -> s.copy(folder = s.folder?.copy(phase = FolderPhase.CANCELLED)) }
                throw e
            } catch (e: SftpFailure) {
                folderFailed(name, sftpProblemMessage(e.problem), e.detail, e.problem)
            } catch (e: IOException) {
                folderFailed(name, R.string.shelldon_sftp_err_local, e.message.orEmpty(), null)
            } catch (e: RuntimeException) {
                // Access to the chosen folder taken back, a provider that misbehaves: a failed card, not a crash.
                Timber.w(e, "Folder download failed")
                folderFailed(name, R.string.shelldon_sftp_err_local, e.message.orEmpty(), null)
            }
        }
        jobs[FOLDER_JOB] = running
        running.invokeOnCompletion { cause -> folderOver(release, cause) }
        running.start()
    }

    /** As [over], for the folder download: also covers a stop that came before it began. */
    private fun folderOver(release: () -> Unit, cause: Throwable?) {
        jobs.remove(FOLDER_JOB)
        if (cause is CancellationException) {
            _state.update { s -> s.copy(folder = s.folder?.takeIf { it.phase == FolderPhase.DOWNLOADING }?.copy(phase = FolderPhase.CANCELLED) ?: s.folder) }
        }
        waiting.decrementAndGet()
        gaveBack(release)
        scope.launch { releaseWhenIdle() }
        changed()
    }

    /** Stops the folder download. */
    fun cancelFolder() {
        jobs[FOLDER_JOB]?.cancel()
    }

    /** Removes the card of a folder download that is over. */
    fun dismissFolder() {
        _state.update { s -> s.copy(folder = s.folder?.takeIf { it.active }) }
        changed()
    }

    /** Reports the bytes done so far for [id], at most ten times a second. */
    fun progressTo(id: Long): (Long) -> Unit {
        var last = 0L
        return { done ->
            val now = System.nanoTime()
            if (now - last >= PROGRESS_INTERVAL_NANOS) {
                last = now
                _state.update { s -> s.copy(transfers = s.transfers.map { if (it.id == id) it.copy(done = done) else it }) }
                changed()
            }
        }
    }

    /** Tells the card how much of an earlier try was kept. */
    fun setResumedFrom(id: Long, kept: Long) {
        _state.update { s -> s.copy(transfers = s.transfers.map { if (it.id == id) it.copy(resumedFrom = kept) else it }) }
    }

    private suspend fun runTransfer(
        opener: ChannelOpener,
        id: Long,
        cleanUp: suspend () -> Unit,
        work: suspend (SftpClient, Long) -> Unit,
    ) {
        setStatus(id, TransferStatus.RUNNING)
        try {
            val client = channel(opener)
            withContext(io) { work(client, id) }
            _state.update { s -> s.copy(transfers = s.transfers.map { if (it.id == id) it.copy(status = TransferStatus.DONE, done = it.total ?: it.done) else it }) }
            changed()
        } catch (e: CancellationException) {
            withContext(NonCancellable) { cleanUp() }
            setStatus(id, TransferStatus.CANCELLED)
            throw e
        } catch (e: SftpFailure) {
            withContext(NonCancellable) {
                cleanUp()
                if (e.problem == SftpProblem.CONNECTION_LOST) connectionLost()
            }
            setFailed(id, sftpProblemMessage(e.problem), e.detail)
        } catch (e: IOException) {
            withContext(NonCancellable) { cleanUp() }
            setFailed(id, R.string.shelldon_sftp_err_local, e.message.orEmpty())
        } catch (e: RuntimeException) {
            // Access to the chosen file taken back, a provider that misbehaves: a failed card, not a crash.
            Timber.w(e, "Transfer failed")
            withContext(NonCancellable) { cleanUp() }
            setFailed(id, R.string.shelldon_sftp_err_local, e.message.orEmpty())
        }
    }

    /** The open channel, or a new one. Only called with [lock] held. */
    private suspend fun channel(opener: ChannelOpener): SftpClient {
        channel?.let { return it }
        val opened = try {
            withContext(io) { opener.open() }
        } catch (e: SftpFailure) {
            if (e.problem == SftpProblem.CONNECTION_LOST) _lost.tryEmit(Unit)
            throw e
        }
        channel = opened
        return opened
    }

    /** A connection that is gone takes the channel with it. Only called with [lock] held. */
    private suspend fun connectionLost() {
        _lost.tryEmit(Unit)
        closeChannel()
    }

    /** Only called with [lock] held. */
    private suspend fun closeChannel() {
        val closing = channel ?: return
        channel = null
        withContext(NonCancellable + io) {
            try {
                closing.close()
            } catch (e: Exception) {
                Timber.w(e, "Closing the file channel failed")
            }
        }
    }

    /** Closes the channel when nothing is left to use it. */
    private suspend fun releaseWhenIdle() {
        withContext(NonCancellable) {
            lock.withLock {
                if (waiting.get() == 0) closeChannel()
            }
        }
    }

    private fun folderFailed(name: String, @StringRes problem: Int, detail: String, kind: SftpProblem?) {
        if (kind == SftpProblem.CONNECTION_LOST) _lost.tryEmit(Unit)
        _state.update {
            it.copy(folder = FolderJobUi(name, FolderPhase.FAILED, problem = problem, problemDetail = if (kind == null || kind == SftpProblem.OTHER) detail else ""))
        }
    }

    private var lastFolderUpdate = 0L

    private fun folderProgress(progress: FolderProgress) {
        val now = System.nanoTime()
        if (now - lastFolderUpdate < PROGRESS_INTERVAL_NANOS) return
        lastFolderUpdate = now
        _state.update { s ->
            s.copy(
                folder = s.folder?.takeIf { it.phase == FolderPhase.DOWNLOADING }?.copy(
                    filesDone = progress.filesDone,
                    filesTotal = progress.filesTotal,
                    bytesDone = progress.bytesDone,
                    bytesTotal = progress.bytesTotal,
                ) ?: s.folder,
            )
        }
        changed()
    }

    private fun setStatus(id: Long, status: TransferStatus) {
        _state.update { s -> s.copy(transfers = s.transfers.map { if (it.id == id) it.copy(status = status) else it }) }
        changed()
    }

    private fun setFailed(id: Long, @StringRes problem: Int, detail: String) {
        _state.update { s ->
            s.copy(transfers = s.transfers.map { if (it.id == id) it.copy(status = TransferStatus.FAILED, problem = problem, problemDetail = detail) else it })
        }
        changed()
    }

    private fun gaveBack(release: () -> Unit) {
        try {
            release()
        } catch (e: Exception) {
            Timber.w(e, "Could not give back what a transfer held")
        }
    }

    private fun changed() {
        try {
            onChange()
        } catch (e: Exception) {
            // A notification that cannot be posted must not stop a transfer.
            Timber.w(e, "Could not tell about a transfer change")
        }
    }

    private companion object {
        const val PROGRESS_INTERVAL_NANOS = 100_000_000L
        const val FOLDER_JOB = -1L
    }
}
