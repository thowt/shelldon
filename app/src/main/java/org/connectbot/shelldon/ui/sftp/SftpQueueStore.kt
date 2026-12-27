/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.util.AtomicFile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID

/** What a saved transfer does. */
enum class SavedKind { DOWNLOAD, UPLOAD, FOLDER }

/** Everything needed to start a transfer again, after the app was closed or the connection lost. */
data class SavedTransfer(
    val key: String,
    val hostId: UUID,
    val kind: SavedKind,
    /** What the card calls it. */
    val name: String,
    /** A download: the file on the server. An upload: where it goes. A folder: the folder that is copied. */
    val remotePath: String,
    /** A download: the file to write. An upload: the file to send. A folder: the folder to fill. */
    val localUri: String,
    /** Bytes; of all files together for a folder. */
    val size: Long? = null,
    /** A download: the time of the file on the server, so a changed file is not mixed with what was fetched. */
    val modified: Long? = null,
    /** A folder: how many files it had. */
    val files: Int = 0,
    /** An upload: it replaces a file on the server. */
    val overwrite: Boolean = false,
    /** When it was last started, in milliseconds. */
    val savedAt: Long = 0,
) {
    /** True if the transfer writes to what was picked on this phone, false if it only reads it. */
    val writesLocal: Boolean get() = kind != SavedKind.UPLOAD
}

/**
 * The unfinished transfers, in a file of this app's own storage that is never backed up. It holds paths and
 * the addresses of picked files, no secrets. The order in which transfers were added is kept.
 *
 * Writes happen on [io], one at a time and always with the latest list, so adding many transfers at once
 * does not write the file once per transfer on the caller's thread. A file that cannot be read is treated
 * as empty: losing the list is better than not starting.
 */
class SftpQueueStore(
    private val file: File,
    scope: CoroutineScope,
    io: CoroutineDispatcher,
) {
    private val entries = LinkedHashMap<String, SavedTransfer>()
    private val dirty = Channel<Unit>(Channel.CONFLATED)

    init {
        read().forEach { entries[it.key] = it }
        scope.launch(io) {
            for (signal in dirty) write(all())
        }
    }

    @Synchronized
    fun all(): List<SavedTransfer> = entries.values.toList()

    @Synchronized
    fun find(key: String): SavedTransfer? = entries[key]

    /** True if some saved transfer needs the picked file or folder [localUri]. */
    @Synchronized
    fun uses(localUri: String): Boolean = entries.values.any { it.localUri == localUri }

    fun put(entry: SavedTransfer) {
        synchronized(this) { entries[entry.key] = entry }
        dirty.trySend(Unit)
    }

    fun remove(key: String): SavedTransfer? {
        val removed = synchronized(this) { entries.remove(key) }
        if (removed != null) dirty.trySend(Unit)
        return removed
    }

    private fun read(): List<SavedTransfer> = try {
        val list = JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8)).getJSONArray(TRANSFERS)
        (0 until list.length()).mapNotNull { parse(list.getJSONObject(it)) }
    } catch (e: FileNotFoundException) {
        emptyList()
    } catch (e: IOException) {
        Timber.w("The saved transfers could not be read")
        emptyList()
    } catch (e: JSONException) {
        // The message of the exception can quote the file, which holds file names, so it is not logged.
        Timber.w("The saved transfers are not readable and are dropped")
        emptyList()
    }

    /** One entry, or null for one this version does not understand. */
    private fun parse(json: JSONObject): SavedTransfer? = try {
        SavedTransfer(
            key = json.getString("key"),
            hostId = UUID.fromString(json.getString("host")),
            kind = SavedKind.valueOf(json.getString("kind")),
            name = json.getString("name"),
            remotePath = json.getString("remote"),
            localUri = json.getString("local"),
            size = if (json.has("size")) json.getLong("size") else null,
            modified = if (json.has("modified")) json.getLong("modified") else null,
            files = json.optInt("files"),
            overwrite = json.optBoolean("overwrite"),
            savedAt = json.optLong("savedAt"),
        )
    } catch (e: JSONException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun write(all: List<SavedTransfer>) {
        val list = JSONArray()
        all.forEach { entry ->
            list.put(
                JSONObject()
                    .put("key", entry.key)
                    .put("host", entry.hostId.toString())
                    .put("kind", entry.kind.name)
                    .put("name", entry.name)
                    .put("remote", entry.remotePath)
                    .put("local", entry.localUri)
                    // A null value leaves the key out.
                    .put("size", entry.size)
                    .put("modified", entry.modified)
                    .put("files", entry.files)
                    .put("overwrite", entry.overwrite)
                    .put("savedAt", entry.savedAt),
            )
        }
        val target = AtomicFile(file)
        try {
            file.parentFile?.mkdirs()
            val out = target.startWrite()
            try {
                out.write(JSONObject().put(TRANSFERS, list).toString().toByteArray(Charsets.UTF_8))
                target.finishWrite(out)
            } catch (e: IOException) {
                target.failWrite(out)
                throw e
            }
        } catch (e: IOException) {
            Timber.w(e, "The transfers could not be saved")
        }
    }

    private companion object {
        const val TRANSFERS = "transfers"
    }
}
