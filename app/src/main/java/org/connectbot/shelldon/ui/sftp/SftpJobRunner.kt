/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.core.net.toUri
import org.connectbot.shelldon.sftp.ChannelSource
import org.connectbot.shelldon.sftp.FilePartial
import org.connectbot.shelldon.sftp.FolderDownload
import org.connectbot.shelldon.sftp.FolderProgress
import org.connectbot.shelldon.sftp.RemoteTree
import org.connectbot.shelldon.sftp.RemoteVersion
import org.connectbot.shelldon.sftp.SftpPartials
import org.connectbot.shelldon.sftp.SftpPaths
import org.connectbot.shelldon.sftp.SftpResume
import org.connectbot.shelldon.sftp.SftpTransfers
import org.connectbot.shelldon.sftp.SftpTreeScan
import timber.log.Timber
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.UUID

/**
 * Turns a [SavedTransfer] into the work a queue does, the first time it is started and every time it is
 * started again. It lives apart from the file screen, because a transfer goes on without it.
 *
 * @param held for each start: whether lasting access to the picked file was kept. Without it the transfer
 *   cannot be started again, so it is not saved.
 */
class SftpJobRunner(
    private val resolver: ContentResolver,
    cacheDir: File,
    private val access: LocalAccess,
) {
    /** Unfinished downloads. In the cache, so "clear cache" removes them and the system may when space runs out. */
    private val partialFolder = File(cacheDir, PARTIAL_FOLDER)
    private val folderTemp = File(cacheDir, FOLDER_TEMP)

    fun download(queue: SftpTransferQueue, opener: ChannelOpener, entry: SavedTransfer, held: Boolean) {
        val target = entry.localUri.toUri()
        val size = entry.size
        // Without a size there is no telling a finished file from a cut-off one, so there is nothing to continue.
        val resumable = size != null && size > 0
        val saved = entry.takeIf { held && resumable }
        val release: () -> Unit = { if (held && saved == null) access.release(target, write = true) }
        val id = queue.nextId()
        val card = TransferUi(id, entry.name, upload = false, total = size, resumable = resumable)
        // True once the picked file holds part of the copy. Until then it is as empty as when it was picked.
        var writing = false
        val cleanUp: suspend () -> Unit = {
            if (saved == null || writing) {
                deletePartial(target)
                queue.unsave(id)
            }
        }
        queue.enqueue(opener, card, cleanUp = cleanUp, release = release, saved = saved) { files, _ ->
            if (size == null || size <= 0) {
                val out = resolver.openOutputStream(target, "wt") ?: throw IOException("Cannot write to the chosen file")
                out.use { SftpTransfers.download(files, entry.remotePath, it, size, queue.progressTo(id)) }
                return@enqueue
            }
            // The half-finished copy stays in this app's cache when the transfer stops, so the next try continues
            // from it. The file the person chose is only written when the copy is whole.
            val version = RemoteVersion(size, entry.modified)
            val partial = FilePartial(File(partialFolder, SftpResume.partialName(entry.hostId.toString(), entry.remotePath, version)))
            partialFolder.mkdirs()
            val missing = size - partial.length
            if (freeSpace(partialFolder) < missing + FREE_SPACE_MARGIN) throw IOException("Not enough free space on this phone")
            SftpResume.download(files, entry.remotePath, version, partial, onStart = { kept -> queue.setResumedFrom(id, kept) }, onProgress = queue.progressTo(id))
            writing = true
            val out = resolver.openOutputStream(target, "wt") ?: throw IOException("Cannot write to the chosen file")
            out.use { sink -> partial.file.inputStream().use { it.copyTo(sink) } }
            partial.file.delete()
        }
    }

    /** @param after runs once it is over, whether it worked or not, unless it was stopped */
    fun upload(queue: SftpTransferQueue, opener: ChannelOpener, entry: SavedTransfer, held: Boolean, after: () -> Unit = {}) {
        val source = entry.localUri.toUri()
        val saved = entry.takeIf { held }
        val id = queue.nextId()
        val card = TransferUi(id, entry.name, upload = true, total = entry.size, resumable = !entry.overwrite)
        queue.enqueue(opener, card, cleanUp = {}, after = after, saved = saved) { files, _ ->
            val target = entry.remotePath
            // A new file goes up under a hidden name and gets its real one when it is whole, so a stop leaves
            // something to continue from and never a half-written file under the real name. Replacing a file, or a
            // source that cannot be read from any point, is sent straight to the name as before.
            val seekable = if (entry.overwrite) null else ChannelSource.openOrNull { openForUpload(source) }
            if (seekable != null) {
                seekable.use {
                    // Asked for again here: the file may have been changed since the transfer was saved.
                    val part = SftpPaths.child(SftpPaths.parent(target), SftpResume.uploadPartName(entry.name, it.length, lastModifiedOf(source)))
                    SftpResume.upload(files, it, target, part, onStart = { kept -> queue.setResumedFrom(id, kept) }, onProgress = queue.progressTo(id))
                }
            } else {
                val input = resolver.openInputStream(source) ?: throw IOException("Cannot read the chosen file")
                input.use { SftpTransfers.upload(files, it, target, entry.overwrite, queue.progressTo(id)) }
            }
        }
    }

    /** @param scanned what the person just confirmed; when starting again the folder is looked through anew */
    fun folder(queue: SftpTransferQueue, opener: ChannelOpener, entry: SavedTransfer, held: Boolean, scanned: RemoteTree? = null) {
        val destination = entry.localUri.toUri()
        val saved = entry.takeIf { held }
        queue.startFolder(
            opener,
            entry.name,
            filesTotal = scanned?.files?.size ?: entry.files,
            bytesTotal = scanned?.totalBytes ?: entry.size ?: 0,
            saved = saved,
        ) { files, progress ->
            val temp = File(folderTemp, UUID.randomUUID().toString())
            try {
                pruneFolderTemp()
                val listed = scanned ?: SftpTreeScan.scan(files, entry.remotePath, entry.name)
                progress(FolderProgress(0, listed.files.size, 0, listed.totalBytes, ""))
                val tree = SafTree(resolver, destination)
                val kept = FolderDownload.KeptParts(partialFolder, entry.hostId.toString())
                FolderDownload(files, tree, temp, kept).run(entry.remotePath, listed, tree.root, progress)
            } finally {
                temp.deleteRecursively()
            }
        }
    }

    /** Removes unfinished downloads that nobody came back for. */
    fun prunePartials() {
        SftpPartials.prune(partialFolder, System.currentTimeMillis())
    }

    private fun openForUpload(uri: Uri): FileInputStream {
        val descriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot read the chosen file")
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor)
    }

    /**
     * Free space for the check before a download. `usableSpace` is the cautious figure: it leaves out
     * cached files that the system could clear, so the check never promises more room than there is.
     * Lint suggests StorageManager.getAllocatableBytes, which also needs allocateBytes() on the write
     * to be of use, and that needs trying on a phone with a full disk.
     */
    @SuppressLint("UsableSpace")
    private fun freeSpace(folder: File): Long = folder.usableSpace

    private fun deletePartial(target: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, target)
        } catch (e: Exception) {
            Timber.w(e, "Could not remove the unfinished download")
        }
    }

    /** Seconds since 1970 of the last change, if the provider says; only used to tell two versions of a file apart. */
    fun lastModifiedOf(uri: Uri): Long? = try {
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) / 1000 else null
        }
    } catch (e: Exception) {
        Timber.d(e, "The provider does not say when the chosen file changed")
        null
    }

    /** Leftovers of a folder download that was killed with the app. Each job has a folder of its own. */
    private fun pruneFolderTemp() {
        val limit = System.currentTimeMillis() - STALE_TEMP_MILLIS
        folderTemp.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.deleteRecursively() }
    }

    private companion object {
        const val PARTIAL_FOLDER = "sftp-partial"
        const val FOLDER_TEMP = "sftp-folder"
        const val STALE_TEMP_MILLIS = 24L * 60 * 60 * 1000
        const val FREE_SPACE_MARGIN = 8L * 1024 * 1024
    }
}
