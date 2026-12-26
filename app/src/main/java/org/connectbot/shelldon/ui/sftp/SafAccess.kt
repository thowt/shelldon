/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import timber.log.Timber

/** Lasting access to what the person picked, for transfers that go on, or start again, after the screen is gone. */
interface LocalAccess {
    /** @return true if the access was kept */
    fun hold(uri: Uri, write: Boolean): Boolean

    fun release(uri: Uri, write: Boolean)

    /** Gives back all lasting access except to what [needed] says yes to. */
    fun releaseAllBut(needed: (uri: String) -> Boolean)

    /** Removes the file [uri] if nothing was ever written to it. */
    fun deleteIfEmpty(uri: Uri)
}

/**
 * Keeps a file or folder the person picked usable while a transfer goes on in the background, or waits to
 * be started again.
 *
 * A pick gives the app access for as long as the screen it was picked on lives. A transfer that goes on
 * after the app is swiped away from the recent apps would lose it half way, so the access is made
 * lasting until the transfer is over or removed, and given back then. The access is to that one file or
 * folder, which the person chose, and nothing else.
 */
class SafAccess(private val resolver: ContentResolver) : LocalAccess {
    /** @return true if the access was kept; false when the provider does not allow it, and then it ends with the screen as before */
    override fun hold(uri: Uri, write: Boolean): Boolean = try {
        resolver.takePersistableUriPermission(uri, flags(write))
        true
    } catch (e: SecurityException) {
        Timber.d(e, "The provider does not allow keeping access to the chosen file")
        false
    } catch (e: IllegalArgumentException) {
        Timber.d(e, "The chosen file cannot be kept")
        false
    }

    override fun release(uri: Uri, write: Boolean) {
        try {
            resolver.releasePersistableUriPermission(uri, flags(write))
        } catch (e: SecurityException) {
            Timber.d(e, "Access to the chosen file was already given back")
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "Access to the chosen file was already given back")
        }
    }

    /**
     * Gives back what a transfer kept when the app was killed before it ended. The app keeps lasting access
     * for transfers and nothing else.
     */
    override fun releaseAllBut(needed: (uri: String) -> Boolean) {
        resolver.persistedUriPermissions
            .filterNot { needed(it.uri.toString()) }
            .forEach { release(it.uri, write = it.isWritePermission) }
    }

    override fun deleteIfEmpty(uri: Uri) {
        try {
            val size = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
            }
            // Only a file that is known to be empty: a size that cannot be read is no reason to delete.
            if (size == 0L) DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: Exception) {
            Timber.d(e, "Could not remove the unused file of a download")
        }
    }

    private fun flags(write: Boolean): Int = if (write) Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else Intent.FLAG_GRANT_READ_URI_PERMISSION
}
