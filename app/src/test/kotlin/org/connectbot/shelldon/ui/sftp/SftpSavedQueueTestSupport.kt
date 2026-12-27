/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.net.Uri
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

internal val TEST_HOST: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

internal fun savedDownload(key: String, name: String = key, host: UUID = TEST_HOST, local: String = "content://files/$key") = SavedTransfer(key, host, SavedKind.DOWNLOAD, name, "/home/test/$name", local, size = 100, modified = 1_700_000_000)

internal fun savedUpload(key: String, name: String = key, host: UUID = TEST_HOST, local: String = "content://files/$key") = SavedTransfer(key, host, SavedKind.UPLOAD, name, "/home/test/$name", local, size = 100)

internal fun savedFolder(key: String, name: String = key, host: UUID = TEST_HOST, local: String = "content://tree/$key") = SavedTransfer(key, host, SavedKind.FOLDER, name, "/home/test/$name", local, size = 500, files = 5)

/** Writes down what a queue tells it, in order. */
internal class RecordingLedger : TransferLedger {
    val events = CopyOnWriteArrayList<String>()

    override fun keep(entry: SavedTransfer) {
        events += "keep ${entry.key}"
    }

    override fun forget(key: String) {
        events += "forget $key"
    }

    override fun discard(key: String) {
        events += "discard $key"
    }
}

/** Keeps track of which picked files the app still has access to. */
internal class FakeAccess(vararg held: String) : LocalAccess {
    val held = held.toMutableSet()
    val emptied = mutableListOf<String>()

    override fun hold(uri: Uri, write: Boolean): Boolean = held.add(uri.toString()).let { true }

    override fun release(uri: Uri, write: Boolean) {
        held.remove(uri.toString())
    }

    override fun releaseAllBut(needed: (uri: String) -> Boolean) {
        held.retainAll { needed(it) }
    }

    override fun deleteIfEmpty(uri: Uri) {
        emptied += uri.toString()
    }
}
