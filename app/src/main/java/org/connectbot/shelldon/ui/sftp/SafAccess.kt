/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import timber.log.Timber

/**
 * Keeps a file or folder the person picked usable while a transfer goes on in the background.
 *
 * A pick gives the app access for as long as the screen it was picked on lives. A transfer that goes on
 * after the app is swiped away from the recent apps would lose it half way, so the access is made
 * lasting for the time of the transfer and given back when it is over. The access is to that one file or
 * folder, which the person chose, and nothing else.
 */
class SafAccess(private val resolver: ContentResolver) {
    /** @return true if the access was kept; false when the provider does not allow it, and then it ends with the screen as before */
    fun hold(uri: Uri, write: Boolean): Boolean = try {
        resolver.takePersistableUriPermission(uri, flags(write))
        true
    } catch (e: SecurityException) {
        Timber.d(e, "The provider does not allow keeping access to the chosen file")
        false
    } catch (e: IllegalArgumentException) {
        Timber.d(e, "The chosen file cannot be kept")
        false
    }

    fun release(uri: Uri, write: Boolean) {
        try {
            resolver.releasePersistableUriPermission(uri, flags(write))
        } catch (e: SecurityException) {
            Timber.d(e, "Access to the chosen file was already given back")
        } catch (e: IllegalArgumentException) {
            Timber.d(e, "Access to the chosen file was already given back")
        }
    }

    /**
     * Gives back what a transfer kept when the app was killed before it ended. Only called once when the
     * app starts, before any transfer has kept something: the app keeps access for nothing else.
     */
    fun releaseAll() {
        resolver.persistedUriPermissions.forEach { permission ->
            release(permission.uri, write = permission.isWritePermission)
        }
    }

    private fun flags(write: Boolean): Int = if (write) Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION else Intent.FLAG_GRANT_READ_URI_PERMISSION
}
