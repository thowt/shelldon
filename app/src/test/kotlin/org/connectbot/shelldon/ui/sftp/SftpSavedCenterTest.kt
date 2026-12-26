/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.shelldon.sftp.FakeSftpClient
import org.connectbot.shelldon.sftp.newTempDir
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** The app-wide side: what comes back when the app starts, what the session cards hear, and Stop. */
@RunWith(RobolectricTestRunner::class)
class SftpSavedCenterTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val file = File(newTempDir("shelldon-center"), "transfers.json")
    private val access = FakeAccess()
    private val published = mutableListOf<TransferSummary>()

    @After
    fun stop() {
        scope.cancel()
    }

    private fun ledger(now: Long = 1_000) = SftpLedger(SftpQueueStore(file, scope, Dispatchers.Unconfined), access) { now }

    private fun center(ledger: SftpLedger, hostExists: (UUID) -> Boolean = { true }) = SftpTransferCenter(
        scope = scope,
        io = Dispatchers.Unconfined,
        publish = { summary, _ -> published += summary },
        watchVisibility = {},
        nanoTime = System::nanoTime,
        ledger = ledger,
        hostExists = { hostExists(it) },
    )

    @Test
    fun whatAnEarlierRunLeftComesBackAsCardsForItsHost() {
        ledger().apply {
            keep(savedDownload("a"))
            keep(savedUpload("b"))
        }

        val center = center(ledger())

        assertThat(center.queueFor(TEST_HOST).state.value.transfers.map { it.status })
            .containsExactly(TransferStatus.INTERRUPTED, TransferStatus.INTERRUPTED)
        assertThat(center.overview.value.keys).containsExactly(TEST_HOST)
        val shown = center.overview.value.getValue(TEST_HOST)
        assertThat(shown.active to shown.unfinished).isEqualTo(0 to 2)
    }

    @Test
    fun whatBelongsToADeletedHostIsDropped() {
        ledger().keep(savedUpload("a"))
        access.held += "content://files/a"

        val center = center(ledger()) { false }

        assertThat(center.queueFor(TEST_HOST).state.value.transfers).isEmpty()
        assertThat(center.overview.value).isEmpty()
        assertThat(center.saved("a")).isNull()
        assertThat(access.held).isEmpty()
    }

    @Test
    fun whatNobodyCameBackForIsDropped() {
        ledger(now = 0).keep(savedUpload("a"))

        val center = center(ledger(now = 8L * 24 * 60 * 60 * 1000))

        assertThat(center.queueFor(TEST_HOST).state.value.transfers).isEmpty()
        assertThat(center.saved("a")).isNull()
    }

    @Test
    fun stopStopsEveryHostAndLosesNothing() {
        val center = center(ledger())
        val other = UUID.fromString("00000000-0000-0000-0000-000000000003")
        val opener = ChannelOpener { FakeSftpClient() }
        listOf(TEST_HOST to "a", other to "b").forEach { (host, key) ->
            val queue = center.queueFor(host)
            val card = TransferUi(queue.nextId(), key, upload = false, total = 100)
            queue.enqueue(opener, card, saved = savedDownload(key, host = host)) { _, _ -> awaitCancellation() }
        }
        assertThat(center.overview.value.values.map { it.active }).containsExactly(1, 1)

        center.stopAll()

        assertThat(center.overview.value.values.map { it.active to it.unfinished }).containsExactly(0 to 1, 0 to 1)
        assertThat(published.last().active).isZero()
        assertThat(center.saved("a")).isNotNull()
        assertThat(center.saved("b")).isNotNull()
    }
}
