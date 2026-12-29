/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.R
import org.connectbot.data.EntityIds
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.session.SessionOrigins
import org.connectbot.shelldon.sftp.EditOpen
import org.connectbot.shelldon.sftp.EditRefusal
import org.connectbot.shelldon.sftp.EditSave
import org.connectbot.shelldon.sftp.EditSnapshot
import org.connectbot.shelldon.sftp.EditableText
import org.connectbot.shelldon.sftp.RemoteTree
import org.connectbot.shelldon.sftp.SftpBrowser
import org.connectbot.shelldon.sftp.SftpChmod
import org.connectbot.shelldon.sftp.SftpEdit
import org.connectbot.shelldon.sftp.SftpEditText
import org.connectbot.shelldon.sftp.SftpFailure
import org.connectbot.shelldon.sftp.SftpItem
import org.connectbot.shelldon.sftp.SftpKind
import org.connectbot.shelldon.sftp.SftpMode
import org.connectbot.shelldon.sftp.SftpPaths
import org.connectbot.shelldon.sftp.SftpProblem
import org.connectbot.shelldon.sftp.SftpTreeScan
import org.connectbot.shelldon.sftp.orFail
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpResult
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject

enum class SftpUnavailable { NO_SESSION, NOT_SUPPORTED, LOST, OPEN_FAILED }

enum class TransferStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED,

    /** Saved from before the app was closed, and not started again yet. */
    INTERRUPTED,
}

data class TransferUi(
    val id: Long,
    val name: String,
    val upload: Boolean,
    val done: Long = 0,
    val total: Long? = null,
    val status: TransferStatus = TransferStatus.QUEUED,
    /** Starting it again continues where it stopped, so the card says so when it did not finish. */
    val resumable: Boolean = false,
    /** Bytes kept from an earlier try, once the transfer has checked them. */
    val resumedFrom: Long = 0,
    /** Why it failed, as a message the screen can show. */
    @param:StringRes val problem: Int? = null,
    val problemDetail: String = "",
    /** Under which key it is saved, so it can be started again; null if it cannot. */
    val savedKey: String? = null,
) {
    val active: Boolean get() = status == TransferStatus.RUNNING || status == TransferStatus.QUEUED

    /** Over without having worked, with all that is needed to try again. */
    val canBeStartedAgain: Boolean get() = savedKey != null && !active && status != TransferStatus.DONE
}

/** Files the user picked for upload, some of which are already on the server. */
data class UploadConflict(val names: List<String>, val targets: List<UploadTarget>)

data class UploadTarget(val uri: Uri, val name: String, val size: Long?, val path: String)

/** Something to tell the user once: what was being done, to what, and why it failed. [serial] makes two equal notices distinct. */
data class SftpNotice(
    val serial: Long,
    @param:StringRes val what: Int,
    val subject: String,
    @param:StringRes val problem: Int,
    val detail: String,
)

data class SftpUiState(
    val connecting: Boolean = true,
    val unavailable: SftpUnavailable? = null,
    val unavailableDetail: String = "",
    val hostName: String = "",
    val path: String = SftpPaths.ROOT,
    val items: List<SftpItem> = emptyList(),
    val loading: Boolean = false,
    val showHidden: Boolean = false,
    val transfers: List<TransferUi> = emptyList(),
    val conflict: UploadConflict? = null,
    val editor: EditorUi? = null,
    val folder: FolderJobUi? = null,
) {
    val visibleItems: List<SftpItem> get() = if (showHidden) items else items.filterNot { it.isHidden }
    val hiddenCount: Int get() = items.count { it.isHidden }
}

@HiltViewModel
class SftpViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    @ApplicationContext context: Context,
    private val dispatchers: CoroutineDispatchers,
    private val transfers: SftpTransferCenter,
) : ViewModel() {
    private val hostId: UUID = EntityIds.parse(savedStateHandle.get<String>("hostId"))
    private val resolver: ContentResolver = context.contentResolver

    /**
     * The host the transfers belong to. [hostId] names the session, which for an extra session of a saved
     * host is not the host: transfers are kept under the host, so that they are found again later.
     */
    private val transferHostId = SessionOrigins.savedHostId(hostId)

    /** The transfers of this host. They live outside this screen, so they go on when it is left. */
    private val queue = transfers.queueFor(transferHostId)
    private val access = SafAccess(resolver)
    private val runner = SftpJobRunner(resolver, context.cacheDir, access)

    /** What this screen knows by itself: the folder, the editor, the question. The transfers are added to it. */
    private val _state = MutableStateFlow(SftpUiState())
    val uiState: StateFlow<SftpUiState> = combine(_state, queue.state) { local, queued ->
        // A folder that is being looked through or asked about covers the card of an earlier download.
        local.copy(transfers = queued.transfers, folder = local.folder ?: queued.folder)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SftpUiState())

    private val _notice = MutableStateFlow<SftpNotice?>(null)
    val notice: StateFlow<SftpNotice?> = _notice.asStateFlow()

    private var client: SftpClient? = null
    private var browser: SftpBrowser? = null
    private var started = false
    private var listJob: Job? = null
    private var opener: ChannelOpener? = null
    private var editJob: Job? = null
    private var editSession: EditSession? = null
    private var folderJob: Job? = null
    private var scanned: ScannedFolder? = null
    private var lastFolderUpdate = 0L

    init {
        viewModelScope.launch { queue.lost.collect { unavailable(SftpUnavailable.LOST) } }
    }

    /** Called by the screen once the connection service is bound. Opens the file channel once. */
    fun setTerminalManager(manager: TerminalManager) {
        if (started) return
        started = true
        viewModelScope.launch { connect(manager) }
    }

    private suspend fun connect(manager: TerminalManager) {
        val bridge = manager.bridgesFlow.value.find { it.host.id == hostId }
        val transport = bridge?.transport
        if (bridge == null || transport == null || !transport.isConnected()) {
            return unavailable(SftpUnavailable.NO_SESSION)
        }
        val name = bridge.host.nickname.ifBlank { bridge.host.hostname }
        queue.hostName = name
        _state.update { it.copy(hostName = name) }
        if (!transport.canOpenSftp()) return unavailable(SftpUnavailable.NOT_SUPPORTED)
        val opened = try {
            withContext(dispatchers.io) { transport.openSftp() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Opening SFTP failed")
            return unavailable(SftpUnavailable.OPEN_FAILED, e.message.orEmpty())
        }
        when (opened) {
            null -> unavailable(SftpUnavailable.NOT_SUPPORTED)

            is SftpResult.Success -> {
                client = opened.value
                // Transfers open channels of their own, so they do not depend on this screen.
                opener = ChannelOpener {
                    if (!transport.isConnected()) throw SftpFailure(SftpProblem.CONNECTION_LOST)
                    (transport.openSftp() ?: throw SftpFailure(SftpProblem.UNSUPPORTED)).orFail()
                }
                viewModelScope.launch(dispatchers.io) { runner.prunePartials() }
                val files = SftpBrowser(opened.value)
                browser = files
                try {
                    val home = withContext(dispatchers.io) { files.home() }
                    _state.update { it.copy(connecting = false) }
                    navigate(home)
                } catch (e: SftpFailure) {
                    unavailable(SftpUnavailable.OPEN_FAILED, e.detail)
                }
            }

            is SftpResult.ServerError -> unavailable(SftpUnavailable.OPEN_FAILED, opened.message)

            is SftpResult.ProtocolError -> unavailable(SftpUnavailable.OPEN_FAILED, opened.message)

            is SftpResult.IoError -> unavailable(SftpUnavailable.OPEN_FAILED, opened.cause.message.orEmpty())
        }
    }

    private fun unavailable(reason: SftpUnavailable, detail: String = "") {
        _state.update { it.copy(connecting = false, loading = false, unavailable = reason, unavailableDetail = detail) }
    }

    // --- Browsing ---

    fun navigate(path: String) {
        val files = browser ?: return
        listJob?.cancel()
        val target = SftpPaths.normalize(path)
        listJob = viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val items = withContext(dispatchers.io) { files.list(target) }
                _state.update { it.copy(path = target, items = items, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpFailure) {
                _state.update { it.copy(loading = false) }
                fail(e, R.string.shelldon_sftp_err_list, SftpPaths.printable(target))
            }
        }
    }

    fun open(item: SftpItem) {
        if (item.opensAsFolder) navigate(item.path)
    }

    /** @return false if already at the top, so the screen can leave instead */
    fun up(): Boolean {
        val current = _state.value.path
        if (current == SftpPaths.ROOT) return false
        navigate(SftpPaths.parent(current))
        return true
    }

    fun refresh() = navigate(_state.value.path)

    fun toggleHidden() = _state.update { it.copy(showHidden = !it.showHidden) }

    // --- Changing things on the server ---

    fun createFolder(name: String) = change(R.string.shelldon_sftp_err_create) { it.createFolder(_state.value.path, name) }

    fun rename(item: SftpItem, newName: String) = change(R.string.shelldon_sftp_err_rename) { it.rename(item, newName) }

    fun delete(item: SftpItem) = change(R.string.shelldon_sftp_err_delete) { it.delete(item) }

    /** Gives [item] the permissions [mode]; with [recursive] on a folder, everything inside it too. */
    fun changePermissions(item: SftpItem, mode: SftpMode, recursive: Boolean) {
        val files = client ?: return
        val subject = SftpPaths.printable(item.name)
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val result = withContext(dispatchers.io) { SftpChmod(files).apply(item, mode, recursive) }
                result.firstFailure?.let { first ->
                    // Some items could not be changed: say why the first one failed and how many there were.
                    _notice.value = SftpNotice(
                        serial = System.nanoTime(),
                        what = R.string.shelldon_sftp_err_chmod,
                        subject = subject,
                        problem = if (first.problem == SftpProblem.OTHER) R.string.shelldon_sftp_problem_chmod_partial else problemMessage(first.problem),
                        detail = "${result.failed} / ${result.changed + result.failed}",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpFailure) {
                fail(e, R.string.shelldon_sftp_err_chmod, subject)
            }
            refresh()
        }
    }

    private fun change(@StringRes errorRes: Int, block: suspend (SftpBrowser) -> Unit) {
        val files = browser ?: return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                withContext(dispatchers.io) { block(files) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpFailure) {
                fail(e, errorRes)
            }
            refresh()
        }
    }

    // --- Transfers ---

    fun download(item: SftpItem, target: Uri) {
        val open = opener ?: return
        val held = access.hold(target, write = true)
        val entry = SavedTransfer(newKey(), transferHostId, SavedKind.DOWNLOAD, item.name, item.path, target.toString(), size = item.size, modified = item.modified)
        runner.download(queue, open, entry, held)
    }

    /** Picked files go to the folder that is open now. Names that already exist are asked about first. */
    fun upload(uris: List<Uri>) {
        val files = browser ?: return
        val folder = _state.value.path
        viewModelScope.launch {
            val targets = withContext(dispatchers.io) {
                uris.map { uri ->
                    val (name, size) = describe(uri)
                    val remote = SftpPaths.remoteFileName(name)
                    UploadTarget(uri, remote, size, SftpPaths.child(folder, remote))
                }
            }
            val existing = try {
                withContext(dispatchers.io) { targets.filter { files.exists(it.path) } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpFailure) {
                return@launch fail(e, R.string.shelldon_sftp_err_upload)
            }
            if (existing.isEmpty()) {
                targets.forEach { startUpload(it, overwrite = false) }
            } else {
                _state.update { it.copy(conflict = UploadConflict(existing.map { t -> t.name }, targets)) }
            }
        }
    }

    /** @param replace true to overwrite the files that exist, false to skip them */
    fun resolveConflict(replace: Boolean) {
        val conflict = _state.value.conflict ?: return
        _state.update { it.copy(conflict = null) }
        val existing = conflict.names.toSet()
        conflict.targets.forEach { target ->
            val exists = target.name in existing
            if (!exists) {
                startUpload(target, overwrite = false)
            } else if (replace) {
                startUpload(target, overwrite = true)
            }
        }
    }

    fun dismissConflict() = _state.update { it.copy(conflict = null) }

    private fun startUpload(target: UploadTarget, overwrite: Boolean) {
        val open = opener ?: return
        val held = access.hold(target.uri, write = false)
        val entry = SavedTransfer(newKey(), transferHostId, SavedKind.UPLOAD, target.name, target.path, target.uri.toString(), size = target.size, overwrite = overwrite)
        runner.upload(queue, open, entry, held, refreshAfterUpload(target.path))
    }

    /** The screen may be gone by then: the list is only refreshed if it is still on the folder uploaded to. */
    private fun refreshAfterUpload(path: String): () -> Unit {
        val folder = SftpPaths.parent(path)
        return { viewModelScope.launch { if (_state.value.path == folder) refresh() } }
    }

    fun cancelTransfer(id: Long) = queue.cancel(id)

    fun dismissTransfer(id: Long) = queue.dismiss(id)

    /** Starts an unfinished transfer again, from what was saved of it. */
    fun resumeTransfer(id: Long) {
        if (opener == null) return
        queue.take(id)?.let(::startAgain)
    }

    fun resumeFolder() {
        // Not under a folder that is being looked through or asked about: there is room for one.
        if (opener == null || _state.value.folder != null) return
        queue.takeFolder()?.let(::startAgain)
    }

    /** Starts everything that is unfinished, in the order it was in. */
    fun resumeAll() {
        queue.state.value.transfers.filter { it.canBeStartedAgain }.forEach { resumeTransfer(it.id) }
        if (queue.state.value.folder?.canBeStartedAgain == true) resumeFolder()
    }

    /** A transfer that was saved had its access kept, so it is still there. */
    private fun startAgain(key: String) {
        val open = opener ?: return
        val entry = transfers.saved(key) ?: return
        when (entry.kind) {
            SavedKind.DOWNLOAD -> runner.download(queue, open, entry, held = true)
            SavedKind.UPLOAD -> runner.upload(queue, open, entry, held = true, after = refreshAfterUpload(entry.remotePath))
            SavedKind.FOLDER -> runner.folder(queue, open, entry, held = true)
        }
    }

    private fun newKey(): String = UUID.randomUUID().toString()

    private fun describe(uri: Uri): Pair<String, Long?> {
        var name: String? = null
        var size: Long? = null
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not read the name of the chosen file")
        }
        return (name ?: uri.lastPathSegment ?: "upload") to size
    }

    // --- Editing a text file ---

    /** Opens a regular text file in the editor. Only one file is edited at a time. */
    fun edit(item: SftpItem) {
        val files = client ?: return
        if (item.kind != SftpKind.FILE || _state.value.editor != null) return
        _state.update { it.copy(editor = EditorUi(item.name, item.path)) }
        editJob = viewModelScope.launch {
            try {
                when (val opened = withContext(dispatchers.io) { SftpEdit.open(files, item.path) }) {
                    is EditOpen.Refused -> updateEditor { it.copy(phase = EditorPhase.REFUSED, problem = refusalMessage(opened.reason)) }

                    is EditOpen.Opened -> {
                        editSession = EditSession(opened.snapshot, opened.file)
                        updateEditor { it.copy(phase = EditorPhase.EDITING, text = opened.file.text, original = opened.file.text) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SftpFailure) {
                if (e.problem == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
                updateEditor { it.copy(phase = EditorPhase.FAILED, problem = problemMessage(e.problem), problemDetail = failureDetail(e)) }
            }
        }
    }

    // --- Folder download ---

    /** Looks through a folder, then asks (the screen shows [FolderPhase.CONFIRM]) before anything is copied. */
    fun scanFolder(item: SftpItem) {
        val files = client ?: return
        if (item.kind != SftpKind.FOLDER || uiState.value.folder?.active == true) return
        scanned = null
        // The card of an earlier download that is finished makes way. An unfinished one stays until this one starts.
        if (queue.state.value.folder?.canBeStartedAgain != true) queue.dismissFolder()
        _state.update { it.copy(folder = FolderJobUi(item.name, FolderPhase.SCANNING)) }
        folderJob = viewModelScope.launch {
            try {
                val tree = withContext(dispatchers.io) { SftpTreeScan.scan(files, item.path, item.name, onFound = ::folderFound) }
                scanned = ScannedFolder(tree, item.path)
                _state.update { it.copy(folder = FolderJobUi(item.name, FolderPhase.CONFIRM, summary = FolderSummary.of(tree, SftpTreeScan.MAX_ENTRIES))) }
            } catch (e: CancellationException) {
                _state.update { it.copy(folder = null) }
                throw e
            } catch (e: SftpFailure) {
                folderFailed(item.name, problemMessage(e.problem), e.detail, e.problem)
            }
        }
    }

    /**
     * Copies the scanned folder into the folder the user picked. Nothing there is overwritten. The copy
     * belongs to the transfer queue, so it goes on when this screen is left.
     */
    fun downloadFolder(destination: Uri) {
        val open = opener ?: return
        val plan = scanned ?: return
        val job = _state.value.folder?.takeIf { it.phase == FolderPhase.CONFIRM } ?: return
        scanned = null
        // From here the queue shows the card.
        _state.update { it.copy(folder = null) }
        val held = access.hold(destination, write = true)
        val entry = SavedTransfer(
            newKey(),
            transferHostId,
            SavedKind.FOLDER,
            job.name,
            plan.path,
            destination.toString(),
            size = plan.tree.totalBytes,
            files = plan.tree.files.size,
        )
        runner.folder(queue, open, entry, held, plan.tree)
    }

    fun editText(text: String) {
        updateEditor { if (it.phase == EditorPhase.EDITING) it.copy(text = text, saved = false, interruptedCopy = null, savedCopy = null, problem = null, problemDetail = "") else it }
    }

    /** @param overwrite true after the user chose to replace a file that changed on the server */
    fun saveEdit(overwrite: Boolean = false) {
        val files = client ?: return
        val session = editSession ?: return
        val editor = _state.value.editor?.takeIf { it.phase == EditorPhase.EDITING && (it.dirty || overwrite) } ?: return
        updateEditor { it.copy(phase = EditorPhase.SAVING, conflict = false, problem = null, problemDetail = "", interruptedCopy = null, savedCopy = null) }
        val bytes = SftpEditText.encode(editor.text, session.file)
        editJob = viewModelScope.launch {
            try {
                when (val saved = withContext(dispatchers.io) { SftpEdit.save(files, session.snapshot, bytes, overwrite) }) {
                    is EditSave.Saved -> {
                        editSession = EditSession(saved.snapshot, session.file)
                        updateEditor { it.copy(phase = EditorPhase.EDITING, original = editor.text, saved = true) }
                    }

                    EditSave.ChangedOnServer -> updateEditor { it.copy(phase = EditorPhase.EDITING, conflict = true) }

                    is EditSave.Interrupted -> {
                        if (saved.failure.problem == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
                        updateEditor {
                            it.copy(
                                phase = EditorPhase.EDITING,
                                problem = problemMessage(saved.failure.problem),
                                problemDetail = failureDetail(saved.failure),
                                interruptedCopy = saved.completeCopy,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                updateEditor { it.copy(phase = EditorPhase.EDITING) }
                throw e
            } catch (e: SftpFailure) {
                if (e.problem == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
                updateEditor { it.copy(phase = EditorPhase.EDITING, problem = problemMessage(e.problem), problemDetail = failureDetail(e)) }
            }
        }
    }

    /** Saves the text as a new file next to the original, which stays as it is. */
    fun saveEditCopy() {
        val files = client ?: return
        val session = editSession ?: return
        val editor = _state.value.editor?.takeIf { it.phase == EditorPhase.EDITING } ?: return
        updateEditor { it.copy(phase = EditorPhase.SAVING, conflict = false, problem = null, problemDetail = "") }
        val bytes = SftpEditText.encode(editor.text, session.file)
        editJob = viewModelScope.launch {
            try {
                val copy = withContext(dispatchers.io) { SftpEdit.saveCopy(files, session.snapshot, bytes) }
                // What was typed is now safe on the server, so closing the editor needs no question.
                updateEditor { it.copy(phase = EditorPhase.EDITING, original = editor.text, savedCopy = copy) }
                if (SftpPaths.parent(copy) == _state.value.path) refresh()
            } catch (e: CancellationException) {
                updateEditor { it.copy(phase = EditorPhase.EDITING) }
                throw e
            } catch (e: SftpFailure) {
                if (e.problem == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
                updateEditor { it.copy(phase = EditorPhase.EDITING, problem = problemMessage(e.problem), problemDetail = failureDetail(e)) }
            }
        }
    }

    fun keepEditing() = updateEditor { it.copy(conflict = false) }

    /** Closes the editor and forgets the text. The screen asks first if there is something unsaved. */
    fun closeEditor() {
        editJob?.cancel()
        editJob = null
        editSession = null
        _state.update { it.copy(editor = null) }
    }

    private fun updateEditor(change: (EditorUi) -> EditorUi) {
        _state.update { s -> s.copy(editor = s.editor?.let(change)) }
    }

    private fun failureDetail(failure: SftpFailure): String = if (failure.problem == SftpProblem.OTHER) failure.detail else ""

    @StringRes
    private fun refusalMessage(reason: EditRefusal): Int = when (reason) {
        EditRefusal.TOO_LARGE -> R.string.shelldon_sftp_edit_too_large
        EditRefusal.BINARY -> R.string.shelldon_sftp_edit_binary
        EditRefusal.NOT_UTF8 -> R.string.shelldon_sftp_edit_not_utf8
        EditRefusal.LINE_ENDINGS -> R.string.shelldon_sftp_edit_line_endings
    }

    /** Stops a running folder job, or drops the question if it is still waiting for an answer. */
    fun cancelFolder() {
        val local = _state.value.folder
        when {
            local?.phase == FolderPhase.CONFIRM -> {
                scanned = null
                _state.update { it.copy(folder = null) }
            }

            local?.active == true -> folderJob?.cancel()

            else -> queue.cancelFolder()
        }
    }

    fun dismissFolder() {
        val local = _state.value.folder
        // Only the card that is on screen: an earlier, unfinished download under it stays.
        if (local == null) queue.dismissFolder() else _state.update { s -> s.copy(folder = s.folder?.takeIf { it.active }) }
    }

    private fun folderFailed(name: String, @StringRes problem: Int, detail: String, kind: SftpProblem?) {
        if (kind == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
        _state.update { it.copy(folder = FolderJobUi(name, FolderPhase.FAILED, problem = problem, problemDetail = if (kind == null || kind == SftpProblem.OTHER) detail else "")) }
    }

    private fun folderFound(count: Int) {
        if (!folderTick()) return
        _state.update { s -> s.copy(folder = s.folder?.takeIf { it.phase == FolderPhase.SCANNING }?.copy(found = count) ?: s.folder) }
    }

    /** True at most every [PROGRESS_INTERVAL_NANOS], so a fast scan does not flood the screen with updates. */
    private fun folderTick(): Boolean {
        val now = System.nanoTime()
        if (now - lastFolderUpdate < PROGRESS_INTERVAL_NANOS) return false
        lastFolderUpdate = now
        return true
    }

    // --- Messages ---

    @StringRes
    private fun problemMessage(problem: SftpProblem): Int = sftpProblemMessage(problem)

    /** One notice: what was being done, then why it failed. */
    private fun fail(failure: SftpFailure, @StringRes whatRes: Int, subject: String = "") {
        if (failure.problem == SftpProblem.CONNECTION_LOST) unavailable(SftpUnavailable.LOST)
        _notice.value = SftpNotice(
            serial = System.nanoTime(),
            what = whatRes,
            subject = subject,
            problem = problemMessage(failure.problem),
            detail = if (failure.problem == SftpProblem.OTHER) failure.detail else "",
        )
    }

    fun clearNotice() {
        _notice.value = null
    }

    override fun onCleared() {
        val closing = client
        client = null
        browser = null
        if (closing != null) {
            // The scope of this ViewModel is already cancelled.
            CoroutineScope(SupervisorJob() + dispatchers.io).launch {
                try {
                    closing.close()
                } catch (e: Exception) {
                    Timber.w(e, "Closing the file channel failed")
                }
            }
        }
    }

    private class EditSession(val snapshot: EditSnapshot, val file: EditableText)
    private class ScannedFolder(val tree: RemoteTree, val path: String)

    private companion object {
        const val PROGRESS_INTERVAL_NANOS = 100_000_000L
    }
}
