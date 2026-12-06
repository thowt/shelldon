/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.keys

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.ConnectBotDatabase
import org.connectbot.data.PubkeyRepository
import org.connectbot.data.entity.Pubkey
import org.connectbot.shelldon.vault.KdfParams
import org.connectbot.shelldon.vault.UnlockResult
import org.connectbot.shelldon.vault.Vault
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/**
 * The service reads startup keys when the app starts, before the master password is typed. A key
 * read then has no private key, and asking for its passphrase could only ever fail.
 */
@RunWith(RobolectricTestRunner::class)
class PubkeyRepositoryStartupKeysTest {
    private lateinit var database: ConnectBotDatabase
    private lateinit var repository: PubkeyRepository
    private lateinit var vault: Vault

    private val privateKey = byteArrayOf(9, 8, 7)

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ConnectBotDatabase::class.java).allowMainThreadQueries().build()
        vault = Vault(File(context.cacheDir, "vault-${UUID.randomUUID()}.hdr"))
        vault.create(PASSWORD, KdfParams(8192, 1, 1))
        repository = PubkeyRepository(database.pubkeyDao(), vault)
    }

    @After
    fun tearDown() = database.close()

    private fun saveStartupKey(): Pubkey = runBlocking {
        repository.save(
            Pubkey(
                nickname = "work",
                type = "Ed25519",
                privateKey = privateKey,
                publicKey = byteArrayOf(2),
                encrypted = true,
                startup = true,
                confirmation = false,
                createdDate = 0,
            ),
        )
    }

    @Test
    fun aStartupKeyReadWhileTheVaultIsLockedHasNoPrivateKey() = runBlocking<Unit> {
        saveStartupKey()
        vault.lock()

        assertThat(repository.getStartupKeys().single().privateKey).isNull()
    }

    @Test
    fun waitingForTheKeysEndsWhenTheVaultIsUnlocked_andTheKeyIsThenWhole() = runBlocking<Unit> {
        saveStartupKey()
        vault.lock()

        val waiting = CompletableDeferred<Unit>()
        val job = async(Dispatchers.Default) {
            repository.awaitKeysOpenable()
            waiting.complete(Unit)
        }
        Thread.sleep(200)
        assertThat(waiting.isCompleted).describedAs("still locked").isFalse()

        assertThat(vault.unlock(PASSWORD)).isEqualTo(UnlockResult.OK)
        withTimeout(10_000) { job.await() }

        assertThat(repository.getStartupKeys().single().privateKey).isEqualTo(privateKey)
    }

    @Test
    fun noWaitingIsNeededWhenTheVaultIsAlreadyUnlocked() = runBlocking<Unit> {
        withTimeout(10_000) { repository.awaitKeysOpenable() }
    }

    private companion object {
        const val PASSWORD = "test password"
    }
}
