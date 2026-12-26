/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.connectbot.data.HostRepository
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.shelldon.sftp.SftpPartials
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** What the session card of a host says about its files. */
data class HostTransfers(
    /** Running or waiting. */
    val active: Int,
    /** How far the active ones are, 0 to 100, or null if the size of one is not known. */
    val percent: Int?,
    /** Over without having worked, and ready to be started again. */
    val unfinished: Int,
) {
    companion object {
        /** @return null when there is nothing worth saying */
        fun of(state: QueueState): HostTransfers? {
            val summary = TransferSummary.of(listOf("" to state))
            val unfinished = state.transfers.count { it.canBeStartedAgain } + if (state.folder?.canBeStartedAgain == true) 1 else 0
            if (summary.active == 0 && unfinished == 0) return null
            return HostTransfers(summary.active, summary.percent.takeUnless { summary.indeterminate }, unfinished)
        }
    }
}

/**
 * Keeps the file transfers of every host for as long as the app process lives, so they are not tied to
 * the file screen. While a session is connected the connection service keeps the process in the
 * foreground, so a transfer goes on after the screen is left, after the app is swiped away from the
 * recent apps, and with the screen off. It does not outlive the connection.
 *
 * What is not finished is also saved ([SftpLedger]). When the app starts again it is shown as cards on
 * the file screen of its host, and nothing starts by itself: the person starts it again, over a
 * connection they have opened themselves. What nobody comes back for is dropped after a week.
 */
@Singleton
class SftpTransferCenter internal constructor(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val publish: (summary: TransferSummary, appVisible: Boolean) -> Unit,
    private val watchVisibility: (onChange: (visible: Boolean) -> Unit) -> Unit,
    private val nanoTime: () -> Long,
    private val ledger: SftpLedger?,
    hostExists: suspend (UUID) -> Boolean,
) {
    @Inject
    constructor(@ApplicationContext context: Context, dispatchers: CoroutineDispatchers, hosts: HostRepository) : this(
        scope = CoroutineScope(SupervisorJob() + dispatchers.default),
        io = dispatchers.io,
        publish = SftpTransferNotifier(context)::update,
        watchVisibility = { onChange -> watchProcessVisibility(onChange) },
        nanoTime = System::nanoTime,
        ledger = SftpLedger(
            SftpQueueStore(File(context.noBackupFilesDir, SAVED_FILE), CoroutineScope(SupervisorJob()), dispatchers.io),
            SafAccess(context.contentResolver),
        ),
        hostExists = { hosts.findHostById(it) != null },
    )

    private val queues = ConcurrentHashMap<UUID, SftpTransferQueue>()
    private val watching = AtomicBoolean(false)
    private val _overview = MutableStateFlow<Map<UUID, HostTransfers>>(emptyMap())

    /** The hosts that have something to show about their files. */
    val overview: StateFlow<Map<UUID, HostTransfers>> = _overview.asStateFlow()

    /** Assumed until the process says otherwise, so nothing is posted for an app that is on screen. */
    @Volatile
    private var appVisible = true
    private var lastShape: Triple<Int, Int, Int>? = null
    private var lastPostedAt = 0L

    // Below the fields it uses: restoring a queue reports a change.
    init {
        if (ledger != null) {
            ledger.all().groupBy { it.hostId }.forEach { (hostId, saved) -> queue(hostId).restore(saved) }
            scope.launch(io) {
                val dropped = ledger.tidy(SftpPartials.MAX_AGE_MILLIS, hostExists)
                if (dropped.isNotEmpty()) queues.values.forEach { it.drop(dropped) }
            }
        }
        // Also takes down a notification that an earlier run of the app left behind.
        refresh(force = true)
    }

    /** The saved entry under [key], if it is still there. */
    fun saved(key: String): SavedTransfer? = ledger?.find(key)

    /** The transfers of [hostId]. The same queue comes back to every screen of that host. Call on the main thread. */
    fun queueFor(hostId: UUID): SftpTransferQueue {
        if (watching.compareAndSet(false, true)) {
            watchVisibility { visible ->
                appVisible = visible
                refresh(force = true)
            }
        }
        return queue(hostId)
    }

    /** Stops every transfer of every host. Each can be started again from its card. */
    fun stopAll() {
        queues.values.forEach { it.stopAll() }
        refresh(force = true)
    }

    private fun queue(hostId: UUID): SftpTransferQueue = queues.getOrPut(hostId) {
        SftpTransferQueue(scope, io, onChange = { refresh(force = false) }, ledger = ledger ?: TransferLedger.NONE)
    }

    /**
     * Tells the notification and the overview about the state of things. Progress is passed to the
     * notification at most once a second; a change in how many transfers are going or over at once.
     */
    @Synchronized
    private fun refresh(force: Boolean) {
        // Read and passed on under one lock, so that several transfers ending at once cannot leave an older
        // picture on top of a newer one.
        val states = queues.entries.map { it.key to it.value }
        _overview.value = states.mapNotNull { (hostId, queue) -> HostTransfers.of(queue.state.value)?.let { hostId to it } }.toMap()
        val summary = TransferSummary.of(states.map { (_, queue) -> queue.hostName to queue.state.value })
        val now = nanoTime()
        if (!force && summary.shape == lastShape && now - lastPostedAt < NOTIFY_INTERVAL_NANOS) return
        lastShape = summary.shape
        lastPostedAt = now
        publish(summary, appVisible)
    }

    private companion object {
        const val NOTIFY_INTERVAL_NANOS = 1_000_000_000L
        const val SAVED_FILE = "shelldon-transfers.json"

        /** Calls [onChange] with true while the app has something on screen, and with false once it has not. */
        fun watchProcessVisibility(onChange: (visible: Boolean) -> Unit) {
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) = onChange(true)

                    override fun onStop(owner: LifecycleOwner) = onChange(false)
                },
            )
        }
    }
}
