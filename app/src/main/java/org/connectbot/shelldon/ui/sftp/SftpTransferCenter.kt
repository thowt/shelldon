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
import org.connectbot.di.CoroutineDispatchers
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the file transfers of every host for as long as the app process lives, so they are not tied to
 * the file screen. While a session is connected the connection service keeps the process in the
 * foreground, so a transfer goes on after the screen is left, after the app is swiped away from the
 * recent apps, and with the screen off. It does not outlive the connection, and nothing is kept on disk,
 * so a transfer that was cut off is started again by hand and continues from the half-finished part.
 */
@Singleton
class SftpTransferCenter internal constructor(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val publish: (summary: TransferSummary, appVisible: Boolean) -> Unit,
    private val watchVisibility: (onChange: (visible: Boolean) -> Unit) -> Unit,
    private val nanoTime: () -> Long,
) {
    @Inject
    constructor(@ApplicationContext context: Context, dispatchers: CoroutineDispatchers) : this(
        scope = CoroutineScope(SupervisorJob() + dispatchers.default),
        io = dispatchers.io,
        publish = SftpTransferNotifier(context)::update,
        watchVisibility = { onChange -> watchProcessVisibility(onChange) },
        nanoTime = System::nanoTime,
    )

    private val queues = ConcurrentHashMap<UUID, SftpTransferQueue>()
    private val watching = AtomicBoolean(false)

    /** Assumed until the process says otherwise, so nothing is posted for an app that is on screen. */
    @Volatile
    private var appVisible = true
    private var lastShape: Triple<Int, Int, Int>? = null
    private var lastPostedAt = 0L

    /** The transfers of [hostId]. The same queue comes back to every screen of that host. */
    fun queueFor(hostId: UUID): SftpTransferQueue {
        if (watching.compareAndSet(false, true)) {
            watchVisibility { visible ->
                appVisible = visible
                refresh(force = true)
            }
        }
        return queues.getOrPut(hostId) { SftpTransferQueue(scope, io, onChange = { refresh(force = false) }) }
    }

    /**
     * Tells the notification about the state of things. Progress is passed on at most once a second; a
     * change in how many transfers are going or over is passed on at once.
     */
    private fun refresh(force: Boolean) {
        val summary = TransferSummary.of(queues.values.map { it.hostName to it.state.value })
        val visible = appVisible
        synchronized(this) {
            val now = nanoTime()
            if (!force && summary.shape == lastShape && now - lastPostedAt < NOTIFY_INTERVAL_NANOS) return
            lastShape = summary.shape
            lastPostedAt = now
        }
        publish(summary, visible)
    }

    private companion object {
        const val NOTIFY_INTERVAL_NANOS = 1_000_000_000L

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
