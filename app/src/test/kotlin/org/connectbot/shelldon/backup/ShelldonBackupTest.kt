/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.ConnectBotDatabase
import org.connectbot.data.HostConfigJson
import org.connectbot.data.PubkeyRepository
import org.connectbot.data.entity.Host
import org.connectbot.data.entity.KnownHost
import org.connectbot.data.entity.PortForward
import org.connectbot.data.entity.Profile
import org.connectbot.data.entity.Pubkey
import org.connectbot.data.keyboard.KeyboardLayout
import org.connectbot.data.keyboard.KeyboardSettings
import org.connectbot.data.sync.SyncDatabase
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.shelldon.data.groups.Outcome
import org.connectbot.shelldon.data.groups.ShelldonGroupRepository
import org.connectbot.shelldon.tunnels.SocksLogin
import org.connectbot.shelldon.vault.KdfParams
import org.connectbot.shelldon.vault.Vault
import org.connectbot.util.HostConstants
import org.connectbot.util.SecurePasswordStorage
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

/** Backs up one phone and restores onto another, each with its own database and vault. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ShelldonBackupTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fast = KdfParams(memoryKib = 8 * 1024, iterations = 1, parallelism = 1)
    private val dispatcher = UnconfinedTestDispatcher()
    private val privateBytes = "-----BEGIN OPENSSH PRIVATE KEY-----\nfake key\n".toByteArray()
    private val backupPassword = "backup passphrase"
    private val devices = mutableListOf<Device>()

    private inner class Device(name: String) {
        val database: ConnectBotDatabase = Room.inMemoryDatabaseBuilder(context, ConnectBotDatabase::class.java).allowMainThreadQueries().build()
        val vault = Vault(File(context.cacheDir, "$name-${UUID.randomUUID()}.hdr")).also { it.create("master password", fast) }
        val passwords = SecurePasswordStorage(context, vault)
        val pubkeys = PubkeyRepository(database.pubkeyDao(), vault)
        val groups = ShelldonGroupRepository(database)
        val preferences: SharedPreferences = context.getSharedPreferences("prefs-$name-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        val backup = ShelldonBackup(context, database, passwords, pubkeys, preferences, CoroutineDispatchers(dispatcher, dispatcher, dispatcher)).also { it.kdfParams = fast }

        init {
            SyncDatabase.install(database.openHelper.writableDatabase)
            devices.add(this)
        }

        suspend fun host(nickname: String, hostname: String = "$nickname.lan", configure: (Host) -> Host = { it }): Host = configure(Host(nickname = nickname, hostname = hostname, username = "")).also { database.hostDao().insert(it) }

        suspend fun hostByName(nickname: String): Host = database.hostDao().getAll().single { it.nickname == nickname }
    }

    @Before
    fun clearPasswords() {
        context.getSharedPreferences("secure_host_passwords", Context.MODE_PRIVATE).edit(commit = true) { clear() }
    }

    @After
    fun closeDatabases() {
        devices.forEach { it.database.close() }
    }

    private class Source(val router: Host, val key: Pubkey)

    /** A small estate: nested folders, a tag, an identity with a key, one host using all of it, one plain host. */
    private suspend fun Device.populate(): Source {
        val key = Pubkey(nickname = "work", type = "ssh-ed25519", privateKey = privateBytes, publicKey = byteArrayOf(2), encrypted = false, startup = false, confirmation = false, createdDate = 7)
        pubkeys.save(key)
        val identity = (groups.createIdentity("admin", "root", key.id) as Outcome.Ok).value
        val lab = (groups.createGroup("Lab", null) as Outcome.Ok).value
        val switches = (groups.createGroup("Switches", lab.id) as Outcome.Ok).value
        val tag = (groups.createTag("prod") as Outcome.Ok).value
        val router = host("router") { it.copy(pubkeyId = key.id, groupId = switches.id, identityId = identity.id) }
        groups.setHostTags(router.id, setOf(tag.id))
        host("plain")
        passwords.savePassword(router.id, "hunter2")
        return Source(router, key)
    }

    @Test
    fun restoresTheWholeEstateOntoAnotherPhoneWithNewIds() = runTest {
        val source = Device("source")
        val original = source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))

        val target = Device("target")
        val result = target.backup.import(file, backupPassword)

        assertThat(result).isEqualTo(BackupImportResult(hostsImported = 2, hostsSkipped = 0, keysImported = 1, keysSkipped = 0, foldersImported = 2, tagsImported = 1, identitiesImported = 1, passwordsRestored = 1))

        val router = target.hostByName("router")
        assertThat(router.id).isNotEqualTo(original.router.id)
        val snapshot = target.groups.snapshot()
        val switches = snapshot.groups.single { it.name == "Switches" }
        assertThat(router.groupId).isEqualTo(switches.id)
        assertThat(snapshot.groupsById.getValue(switches.parentId!!).name).isEqualTo("Lab")
        assertThat(snapshot.groupsById.getValue(switches.parentId!!).parentId).isNull()

        val identity = snapshot.identities.single()
        assertThat(router.identityId).isEqualTo(identity.id)
        assertThat(identity.username).isEqualTo("root")

        val key = target.pubkeys.getAll().single()
        assertThat(key.id).isNotEqualTo(original.key.id)
        assertThat(key.privateKey).isEqualTo(privateBytes)
        assertThat(router.pubkeyId).isEqualTo(key.id)
        assertThat(identity.keyId).isEqualTo(key.id)

        assertThat(snapshot.tagIdsByHost[router.id]).containsExactly(snapshot.tags.single().id)
        assertThat(target.passwords.getPassword(router.id)).isEqualTo("hunter2")
        assertThat(target.hostByName("plain").groupId).isNull()
    }

    private suspend fun Device.proxyWithLogin(host: Host): PortForward {
        val forward = PortForward(hostId = host.id, nickname = "proxy", type = HostConstants.PORTFORWARD_DYNAMIC5, sourcePort = 1080, destAddr = SocksLogin.mark("alice"), destPort = 0)
        database.portForwardDao().insert(forward)
        passwords.savePassword(forward.id, "correct horse")
        return forward
    }

    @Test
    fun aProxyLoginComesAcrossWithItsPassword() = runTest {
        val source = Device("source")
        val original = source.proxyWithLogin(source.populate().router)
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))

        val target = Device("target")
        val result = target.backup.import(file, backupPassword)

        val forward = target.database.portForwardDao().getByHost(target.hostByName("router").id).single()
        assertThat(forward.id).isNotEqualTo(original.id)
        assertThat(SocksLogin.userOf(forward)).isEqualTo("alice")
        assertThat(target.passwords.getPassword(forward.id)).isEqualTo("correct horse")
        // The host password and the proxy password.
        assertThat(result.passwordsRestored).isEqualTo(2)
    }

    @Test
    fun withoutPasswordsARestoredProxyStillAsksForALogin() = runTest {
        val source = Device("source")
        source.proxyWithLogin(source.populate().router)
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false, includePasswords = false))

        val target = Device("target")
        target.backup.import(file, backupPassword)

        val forward = target.database.portForwardDao().getByHost(target.hostByName("router").id).single()
        assertThat(SocksLogin.userOf(forward)).isEqualTo("alice")
        assertThat(target.passwords.hasPassword(forward.id)).isFalse()
    }

    @Test
    fun restoringTwiceAddsNothing() = runTest {
        val source = Device("source")
        source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))
        val target = Device("target")
        target.backup.import(file, backupPassword)

        val again = target.backup.import(file, backupPassword)

        assertThat(again).isEqualTo(BackupImportResult(hostsImported = 0, hostsSkipped = 2, keysImported = 0, keysSkipped = 1, foldersImported = 0, tagsImported = 0, identitiesImported = 0, passwordsRestored = 0))
        assertThat(target.database.hostDao().getAll()).hasSize(2)
        assertThat(target.groups.snapshot().groups).hasSize(2)
        assertThat(target.pubkeys.getAll()).hasSize(1)
    }

    @Test
    fun aHostYouAlreadyHaveIsNeverChanged() = runTest {
        val source = Device("source")
        source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))

        val target = Device("target")
        val mine = target.host("router", hostname = "mine.example")
        target.passwords.savePassword(mine.id, "my own password")
        val result = target.backup.import(file, backupPassword)

        assertThat(result.hostsSkipped).isEqualTo(1)
        assertThat(result.passwordsRestored).isEqualTo(0)
        val router = target.hostByName("router")
        assertThat(router.id).isEqualTo(mine.id)
        assertThat(router.hostname).isEqualTo("mine.example")
        assertThat(router.groupId).isNull()
        assertThat(router.identityId).isNull()
        assertThat(router.pubkeyId).isEqualTo(HostConstants.PUBKEYID_ANY)
        assertThat(target.groups.snapshot().tagIdsByHost[router.id]).isNull()
        assertThat(target.passwords.getPassword(router.id)).isEqualTo("my own password")
    }

    @Test
    fun keysAndPasswordsAreLeftOutUnlessAskedFor() = runTest {
        val source = Device("source")
        source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false, includePasswords = false))

        val target = Device("target")
        val result = target.backup.import(file, backupPassword)

        assertThat(result.keysImported).isEqualTo(0)
        assertThat(result.passwordsRestored).isEqualTo(0)
        assertThat(target.pubkeys.getAll()).isEmpty()
        val router = target.hostByName("router")
        assertThat(router.pubkeyId).isEqualTo(HostConstants.PUBKEYID_ANY)
        assertThat(target.passwords.hasPassword(router.id)).isFalse()
        assertThat(target.groups.snapshot().identities.single().keyId).isNull()
        // Folders, tags and the host's place in them still come across.
        assertThat(router.groupId).isNotNull()
    }

    @Test
    fun theFileIsEncryptedAndNeedsTheRightPassword() = runTest {
        val source = Device("source")
        source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))
        val text = String(file, Charsets.ISO_8859_1)
        assertThat(text).doesNotContain("router").doesNotContain("hunter2").doesNotContain("Switches")

        val target = Device("target")
        val failure = runCatching { target.backup.import(file, "not the passphrase") }.exceptionOrNull()
        assertThat(failure).isInstanceOf(BackupException::class.java)
        assertThat((failure as BackupException).problem).isEqualTo(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
        assertThat(target.database.hostDao().getAll()).isEmpty()
    }

    @Test
    fun aLockedVaultRefusesToExportKeysOrRestoreThem() = runTest {
        val source = Device("source")
        source.populate()
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = true, includePasswords = true))

        val target = Device("target")
        target.vault.lock()
        val failure = runCatching { target.backup.import(file, backupPassword) }.exceptionOrNull()

        assertThat(failure).isNotNull()
        // The restore is one transaction: nothing was left behind.
        assertThat(target.database.hostDao().getAll()).isEmpty()
        assertThat(target.groups.snapshot().groups).isEmpty()
    }

    private suspend fun Device.trust(host: Host, algo: String, key: ByteArray) {
        database.knownHostDao().insert(KnownHost(hostId = host.id, hostname = host.hostname, port = 22, hostKeyAlgo = algo, hostKey = key))
    }

    // --- host keys that were trusted ------------------------------------------------------------

    @Test
    fun trustedHostKeysComeAcrossForTheHostsTheRestoreAdds() = runTest {
        val source = Device("source")
        val router = source.populate().router
        source.trust(router, "ssh-ed25519", byteArrayOf(1, 2, 3))
        source.trust(router, "rsa-sha2-512", byteArrayOf(4, 5, 6))
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false))

        val target = Device("target")
        val result = target.backup.import(file, backupPassword)

        assertThat(result.knownHostsRestored).isEqualTo(2)
        val restored = target.database.knownHostDao().getByHostId(target.hostByName("router").id)
        assertThat(restored.map { it.hostKeyAlgo }).containsExactlyInAnyOrder("ssh-ed25519", "rsa-sha2-512")
        assertThat(restored.map { it.hostKey.toList() }).containsExactlyInAnyOrder(listOf<Byte>(1, 2, 3), listOf<Byte>(4, 5, 6))
        assertThat(restored.map { it.hostname }.distinct()).containsExactly("router.lan")
        assertThat(target.database.knownHostDao().getAll().map { it.hostId }.distinct()).doesNotContain(router.id)
    }

    @Test
    fun aHostYouAlreadyHaveTrustsNoNewKeys() = runTest {
        val source = Device("source")
        val router = source.populate().router
        source.trust(router, "ssh-ed25519", byteArrayOf(1, 2, 3))
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false))

        val target = Device("target")
        target.host("router")
        val result = target.backup.import(file, backupPassword)

        assertThat(result.knownHostsRestored).isEqualTo(0)
        assertThat(target.database.knownHostDao().getAll()).isEmpty()
    }

    @Test
    fun restoringTwiceDoesNotDoubleTheHostKeys() = runTest {
        val source = Device("source")
        source.trust(source.populate().router, "ssh-ed25519", byteArrayOf(1, 2, 3))
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false))
        val target = Device("target")
        target.backup.import(file, backupPassword)

        val again = target.backup.import(file, backupPassword)

        assertThat(again.knownHostsRestored).isEqualTo(0)
        assertThat(target.database.knownHostDao().getAll()).hasSize(1)
    }

    // --- app settings ---------------------------------------------------------------------------

    @Test
    fun appSettingsComeAcross_butTheSecurityOnesAndThisDevicesStateDoNot() = runTest {
        val source = Device("source")
        source.populate()
        source.preferences.edit(commit = true) {
            putString("scrollback", "5000")
            putString("keymode", "Use right-side keys")
            putBoolean("bell", false)
            putFloat("bellVolume", 0.75f)
            putString("themeMode", "DARK")
            // Security and device state: never written to the file.
            putBoolean("authOnLaunch", false)
            putBoolean("memkeys", true)
            putBoolean("backupkeys", true)
            putString("moshReleaseTag", "old-release")
            putBoolean("notificationPermissionDenied", true)
            putString("customFonts", "font.ttf")
        }
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false))

        val target = Device("target")
        target.preferences.edit(commit = true) {
            putBoolean("authOnLaunch", true)
            putBoolean("memkeys", false)
            putString("scrollback", "140")
        }
        val result = target.backup.import(file, backupPassword)

        with(target.preferences) {
            assertThat(getString("scrollback", null)).isEqualTo("5000")
            assertThat(getString("keymode", null)).isEqualTo("Use right-side keys")
            assertThat(getBoolean("bell", true)).isFalse()
            assertThat(getFloat("bellVolume", 0f)).isEqualTo(0.75f)
            assertThat(getString("themeMode", null)).isEqualTo("DARK")
            // The stricter settings of this phone stay as they are.
            assertThat(getBoolean("authOnLaunch", false)).isTrue()
            assertThat(getBoolean("memkeys", true)).isFalse()
            assertThat(contains("backupkeys")).isFalse()
            assertThat(contains("moshReleaseTag")).isFalse()
            assertThat(contains("notificationPermissionDenied")).isFalse()
            assertThat(contains("customFonts")).isFalse()
        }
        assertThat(result.settingsRestored).isEqualTo(5)
    }

    @Test
    fun theBackupFileNeverNamesASecuritySetting() = runTest {
        val source = Device("source")
        source.preferences.edit(commit = true) {
            putBoolean("authOnLaunch", true)
            putBoolean("memkeys", true)
            putString("scrollback", "5000")
        }

        val settings = BackupSettings.export(source.preferences)

        assertThat(settings.keys().asSequence().toList()).containsExactly("scrollback")
    }

    @Test
    fun aSettingWithTheWrongTypeOrAnUnknownNameIsIgnored() = runTest {
        val target = Device("target")
        val saved = JSONObject()
            .put("bell", "yes")
            .put("scrollback", 5)
            .put("authOnLaunch", false)
            .put("somethingNew", "x")
            .put("keymode", "x".repeat(10_000))

        assertThat(BackupSettings.apply(target.preferences, saved)).isEqualTo(0)
        assertThat(target.preferences.all.keys).isEmpty()
    }

    @Test
    fun theDefaultKeyboardLayoutAndProfileFollowTheRowsTheyPointAt() = runTest {
        val source = Device("source")
        val citrus = KeyboardLayout(name = "Citrus", presetKey = "citrus")
        source.database.keyboardDao().saveLayout(citrus)
        source.database.keyboardDao().saveSettings(KeyboardSettings(defaultLayoutId = citrus.id))
        val profile = Profile(name = "Wide")
        source.database.profileDao().insert(profile)
        source.preferences.edit(commit = true) { putString("defaultProfileId", profile.id.toString()) }
        val file = source.backup.export(backupPassword, BackupOptions(includeKeys = false))

        val target = Device("target")
        val result = target.backup.import(file, backupPassword)

        val restoredLayout = target.database.keyboardDao().layouts().single { it.name == "Citrus" }
        assertThat(target.database.keyboardDao().settings()?.defaultLayoutId).isEqualTo(restoredLayout.id)
        val restoredProfile = target.database.profileDao().getAll().single { it.name == "Wide" }
        assertThat(target.preferences.getString("defaultProfileId", null)).isEqualTo(restoredProfile.id.toString())
        assertThat(result.settingsRestored).isEqualTo(2)
    }

    // --- older and newer files ------------------------------------------------------------------

    private suspend fun Device.documentWith(format: Int): ByteArray {
        val document = JSONObject()
            .put("app", "shelldon")
            .put("format", format)
            .put("config", JSONObject(HostConfigJson.exportToJson(context, database, pretty = false).first))
        return BackupCrypto.encrypt(document.toString().toByteArray(), backupPassword, fast)
    }

    @Test
    fun anOlderBackupWithoutHostKeysOrSettingsStillRestores_andLeavesSettingsAlone() = runTest {
        val source = Device("source")
        source.host("router")
        val file = source.documentWith(format = 1)

        val target = Device("target")
        target.preferences.edit(commit = true) { putString("scrollback", "140") }
        val result = target.backup.import(file, backupPassword)

        assertThat(result.hostsImported).isEqualTo(1)
        assertThat(result.knownHostsRestored).isEqualTo(0)
        assertThat(result.settingsRestored).isEqualTo(0)
        assertThat(target.preferences.getString("scrollback", null)).isEqualTo("140")
    }

    @Test
    fun aBackupFromANewerFormatIsRefusedInsteadOfHalfRestored() = runTest {
        val source = Device("source")
        val file = source.documentWith(format = 3)

        val target = Device("target")
        val failure = runCatching { target.backup.import(file, backupPassword) }.exceptionOrNull()

        assertThat((failure as BackupException).problem).isEqualTo(BackupProblem.UNSUPPORTED_VERSION)
    }
}
