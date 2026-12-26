/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.shelldon.sftp.newTempDir
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** Access to a picked file lasts exactly as long as some saved transfer needs it. */
@RunWith(RobolectricTestRunner::class)
class SftpLedgerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val store = SftpQueueStore(File(newTempDir("shelldon-ledger"), "transfers.json"), scope, Dispatchers.Unconfined)
    private val access = FakeAccess()
    private var now = 1_000_000L
    private val ledger = SftpLedger(store, access) { now }

    @After
    fun stop() {
        scope.cancel()
    }

    private fun keep(entry: SavedTransfer) {
        access.held += entry.localUri
        ledger.keep(entry)
    }

    @Test
    fun forgettingGivesTheAccessBack() {
        keep(savedUpload("a"))

        ledger.forget("a")

        assertThat(store.all()).isEmpty()
        assertThat(access.held).isEmpty()
    }

    @Test
    fun aFileThatAnotherTransferNeedsIsKept() {
        keep(savedUpload("a", local = "content://files/same"))
        keep(savedUpload("b", local = "content://files/same"))

        ledger.forget("a")

        assertThat(access.held).containsExactly("content://files/same")
        ledger.forget("b")
        assertThat(access.held).isEmpty()
    }

    @Test
    fun removingADownloadAlsoRemovesTheEmptyFileMadeForIt() {
        keep(savedDownload("d"))
        keep(savedUpload("u"))
        keep(savedFolder("f"))

        ledger.discard("d")
        ledger.discard("u")
        ledger.discard("f")

        // Only the download: an upload's file and a folder are the person's own.
        assertThat(access.emptied).containsExactly("content://files/d")
        assertThat(access.held).isEmpty()
    }

    @Test
    fun tidyingDropsWhatIsOldOrOfAHostThatIsGoneAndGivesBackTheRestOfTheAccess() = runBlocking<Unit> {
        val gone = UUID.fromString("00000000-0000-0000-0000-000000000002")
        keep(savedUpload("old"))
        now += 1_000
        keep(savedUpload("kept"))
        keep(savedUpload("orphan", host = gone))
        // Left behind by a transfer that was never saved.
        access.held += "content://files/stray"
        now += 500

        val dropped = ledger.tidy(maxAgeMillis = 1_000) { it == TEST_HOST }

        assertThat(dropped).containsExactlyInAnyOrder("old", "orphan")
        assertThat(store.all().map { it.key }).containsExactly("kept")
        assertThat(access.held).containsExactly("content://files/kept")
    }
}
