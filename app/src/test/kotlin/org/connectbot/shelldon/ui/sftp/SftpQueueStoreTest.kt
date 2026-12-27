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
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.shelldon.sftp.newTempDir
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The saved queue: what survives the app. */
@RunWith(RobolectricTestRunner::class)
class SftpQueueStoreTest {
    // Unconfined, so a change is on disk when the call that made it returns.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val file = File(newTempDir("shelldon-queue"), "transfers.json")

    private fun store() = SftpQueueStore(file, scope, Dispatchers.Unconfined)

    @After
    fun stop() {
        scope.cancel()
    }

    @Test
    fun whatIsSavedComesBackInOrderWithEveryField() {
        val all = listOf(
            savedDownload("a", name = "ünï \"code\".bin").copy(savedAt = 7),
            savedUpload("b").copy(overwrite = true, size = null),
            savedFolder("c"),
        )
        val store = store()
        all.forEach(store::put)

        assertThat(store().all()).containsExactlyElementsOf(all)
    }

    @Test
    fun aRemovedEntryStaysRemoved() {
        val store = store()
        store.put(savedDownload("a"))
        store.put(savedDownload("b"))

        assertThat(store.remove("a")?.key).isEqualTo("a")
        assertThat(store.remove("a")).isNull()

        assertThat(store().all().map { it.key }).containsExactly("b")
    }

    @Test
    fun savingAnEntryAgainKeepsItsPlace() {
        val store = store()
        store.put(savedDownload("a"))
        store.put(savedDownload("b"))

        store.put(savedDownload("a").copy(savedAt = 99))

        assertThat(store().all().map { it.key }).containsExactly("a", "b")
        assertThat(store().find("a")?.savedAt).isEqualTo(99)
    }

    @Test
    fun itKnowsWhetherAPickedFileIsStillNeeded() {
        val store = store()
        store.put(savedUpload("a", local = "content://files/same"))

        assertThat(store.uses("content://files/same")).isTrue()
        assertThat(store.uses("content://files/other")).isFalse()
    }

    @Test
    fun aDamagedFileCountsAsEmptyAndIsWrittenOver() {
        file.writeText("{\"transfers\": [ {")

        val store = store()
        assertThat(store.all()).isEmpty()
        store.put(savedDownload("a"))

        assertThat(store().all().map { it.key }).containsExactly("a")
    }

    @Test
    fun anEntryThatIsNotUnderstoodIsLeftOutAndTheRestKept() {
        store().put(savedDownload("a"))
        val host = TEST_HOST.toString()
        file.writeText(
            file.readText().replace(
                "\"transfers\":[",
                "\"transfers\":[{\"key\":\"x\",\"host\":\"$host\",\"kind\":\"TELEPORT\",\"name\":\"x\",\"remote\":\"/x\",\"local\":\"content://x\"},{\"key\":\"y\"},",
            ),
        )

        assertThat(store().all().map { it.key }).containsExactly("a")
    }
}
