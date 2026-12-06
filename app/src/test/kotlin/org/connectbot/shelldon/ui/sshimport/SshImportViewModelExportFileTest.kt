/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sshimport

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.HostRepository
import org.connectbot.data.ImportCounts
import org.connectbot.data.JsonImportReader
import org.connectbot.shelldon.sshconfig.SshImporter
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Importing a hosts export file (the JSON that Export hosts writes) from the import chooser. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SshImportViewModelExportFileTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val hosts = mock(HostRepository::class.java)
    private val importer = mock(SshImporter::class.java)
    private lateinit var viewModel: SshImportViewModel
    private lateinit var dir: File

    @Before
    fun setUp() {
        // The view model's scope runs on Main; run it in place so the test only waits for the IO hop.
        Dispatchers.setMain(Dispatchers.Unconfined)
        dir = File(context.cacheDir, "export-file-test").apply { mkdirs() }
        viewModel = SshImportViewModel(context, importer, hosts)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        dir.deleteRecursively()
    }

    private fun fileWith(bytes: ByteArray): Uri = Uri.fromFile(File(dir, "hosts.json").apply { writeBytes(bytes) })

    /** Waits for the import started by [exportFilePicked] to report a result or an error. */
    private fun settled(): SshImportUiState = runBlocking {
        withTimeout(10_000) { viewModel.uiState.first { it.exportFileResult != null || it.error != null } }
    }

    @Test
    fun theFileIsImportedAndTheCountsAreShown() = runBlocking<Unit> {
        whenever(hosts.importHostsFromJson(any())).thenReturn(ImportCounts(3, 1, 2, 0))

        viewModel.exportFilePicked(fileWith("""{"hosts":[]}""".toByteArray()))
        val state = settled()

        val json = argumentCaptor<String>()
        verify(hosts).importHostsFromJson(json.capture())
        assertThat(json.firstValue).isEqualTo("""{"hosts":[]}""")
        assertThat(state.error).isNull()
        assertThat(state.exportFileResult).isEqualTo(ExportFileResult(3, 1, 2, 0))
    }

    @Test
    fun aFileThatCannotBeImportedShowsAnErrorAndNoCounts() = runBlocking<Unit> {
        whenever(hosts.importHostsFromJson(any())).thenThrow(IllegalStateException("not a hosts file"))

        viewModel.exportFilePicked(fileWith("nope".toByteArray()))
        val state = settled()

        assertThat(state.error).isEqualTo(SshImportError.EXPORT_FILE_FAILED)
        assertThat(state.exportFileResult).isNull()
    }

    @Test
    fun aFileOverTheSizeLimitIsRefusedBeforeAnythingIsImported() = runBlocking<Unit> {
        viewModel.exportFilePicked(fileWith(ByteArray(JsonImportReader.MAX_BYTES + 1) { ' '.code.toByte() }))
        val state = settled()

        assertThat(state.error).isEqualTo(SshImportError.EXPORT_FILE_TOO_LARGE)
        verify(hosts, never()).importHostsFromJson(any())
    }

    @Test
    fun aMissingFileShowsAnError() = runBlocking<Unit> {
        viewModel.exportFilePicked(Uri.fromFile(File(dir, "gone.json")))
        val state = settled()

        assertThat(state.error).isEqualTo(SshImportError.EXPORT_FILE_FAILED)
        verify(hosts, never()).importHostsFromJson(any())
    }
}
