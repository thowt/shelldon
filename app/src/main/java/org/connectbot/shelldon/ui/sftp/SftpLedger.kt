/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import androidx.core.net.toUri
import java.util.UUID

/** What a queue tells about transfers that are saved, so they can be started again. */
interface TransferLedger {
    /** [entry] is waiting or running. */
    fun keep(entry: SavedTransfer)

    /** It is over for good: it worked, or there is nothing left to go on from. */
    fun forget(key: String)

    /** The person removed an unfinished one. */
    fun discard(key: String)

    companion object {
        /** For a queue that saves nothing. */
        val NONE: TransferLedger = object : TransferLedger {
            override fun keep(entry: SavedTransfer) = Unit

            override fun forget(key: String) = Unit

            override fun discard(key: String) = Unit
        }
    }
}

/**
 * Keeps the saved transfers together with the access to the picked files: the access lasts exactly as long
 * as some saved transfer needs it.
 */
class SftpLedger(
    private val store: SftpQueueStore,
    private val access: LocalAccess,
    private val now: () -> Long = System::currentTimeMillis,
) : TransferLedger {
    fun find(key: String): SavedTransfer? = store.find(key)

    fun all(): List<SavedTransfer> = store.all()

    override fun keep(entry: SavedTransfer) = store.put(entry.copy(savedAt = now()))

    override fun forget(key: String) {
        val entry = store.remove(key) ?: return
        if (!store.uses(entry.localUri)) access.release(entry.localUri.toUri(), entry.writesLocal)
    }

    override fun discard(key: String) {
        val entry = store.find(key) ?: return
        // The empty file that was made when the download was asked for would otherwise stay behind.
        val sharedWithAnother = store.all().any { it.key != key && it.localUri == entry.localUri }
        if (entry.kind == SavedKind.DOWNLOAD && !sharedWithAnother) access.deleteIfEmpty(entry.localUri.toUri())
        forget(key)
    }

    /**
     * Drops the transfers that nobody is coming back for: older than [maxAgeMillis], or of a host that is
     * not there any more. Then gives back the access that no saved transfer needs.
     *
     * @return the keys that were dropped
     */
    suspend fun tidy(maxAgeMillis: Long, hostExists: suspend (UUID) -> Boolean): Set<String> {
        val oldest = now() - maxAgeMillis
        val dropped = store.all().filter { it.savedAt < oldest || !hostExists(it.hostId) }.map { it.key }
        dropped.forEach(::discard)
        access.releaseAllBut { uri -> store.uses(uri) }
        return dropped.toSet()
    }
}
