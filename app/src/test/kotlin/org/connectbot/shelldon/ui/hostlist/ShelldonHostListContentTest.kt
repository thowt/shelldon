/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.connectbot.HiltComponentActivity
import org.connectbot.R
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.data.groups.GroupSnapshot
import org.connectbot.shelldon.data.groups.HostGroup
import org.connectbot.shelldon.data.groups.Rejection
import org.connectbot.ui.screens.hostlist.ConnectionState
import org.connectbot.ui.screens.hostlist.HostListTestTags
import org.connectbot.ui.screens.hostlist.HostListUiState
import org.connectbot.ui.theme.ConnectBotTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ShelldonHostListContentTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<HiltComponentActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun emptyState_addButtonOpensTheEditor() {
        val newHosts = mutableListOf<UUID?>()

        setContent(
            uiState = HostListUiState(hosts = emptyList()),
            onNavigateToNewHost = { newHosts += it },
        )

        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_empty_title))
            .assertIsDisplayed()
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_empty_add))
            .performClick()

        // A new host at the top level: no folder is open.
        assertEquals(listOf<UUID?>(null), newHosts)
    }

    @Test
    fun hostCard_tapConnects() {
        var navigatedHost: Host? = null
        val host = testHost(id = UUID(0, 1), nickname = "prod")

        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            onNavigateToConsole = { navigatedHost = it },
        )

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(host.id)).performClick()

        assertEquals(host, navigatedHost)
    }

    @Test
    fun hostCard_inShortcutMode_selectsInsteadOfConnecting() {
        var selected: Host? = null
        var navigated = false
        val host = testHost(id = UUID(0, 2), nickname = "prod")

        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            makingShortcut = true,
            onNavigateToConsole = { navigated = true },
            onSelectShortcut = { selected = it },
        )

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(host.id)).performClick()

        assertEquals(host, selected)
        assertTrue(!navigated)
    }

    @Test
    fun search_hidesHostsThatDoNotMatch() {
        val web = testHost(id = UUID(0, 3), nickname = "web-01")
        val db = testHost(id = UUID(0, 4), nickname = "db-02")

        setContent(uiState = HostListUiState(hosts = listOf(web, db)))

        composeTestRule.onNodeWithTag("shelldon_search").performTextInput("web")

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(web.id)).assertIsDisplayed()
        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(db.id)).assertDoesNotExist()
    }

    @Test
    fun typingAnAddress_offersQuickConnect() {
        var target: QuickConnectTarget? = null
        val host = testHost(id = UUID(0, 5), nickname = "prod")

        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            onQuickConnect = { target = it },
        )

        composeTestRule.onNodeWithTag("shelldon_search").performTextInput("root@10.0.0.2:2222")
        composeTestRule.onNodeWithTag("shelldon_quick_connect_row").performClick()

        assertEquals(QuickConnectTarget("root", "10.0.0.2", 2222), target)
    }

    @Test
    fun connectedHost_isListedAsAnActiveSession() {
        var navigatedHost: Host? = null
        val host = testHost(id = UUID(0, 6), nickname = "web-01")

        setContent(
            uiState = HostListUiState(
                hosts = listOf(host),
                connectionStates = mapOf(host.id to ConnectionState.CONNECTED),
            ),
            onNavigateToConsole = { navigatedHost = it },
        )

        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_sessions_title).uppercase())
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").performClick()

        assertEquals(host, navigatedHost)
    }

    @Test
    fun lastSessions_unsavedOneCanBeSavedAndReopened() {
        var opened: LastSession? = null
        var saved: LastSession.Unsaved? = null
        var savedFolder: SaveFolder? = null
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.2", 2222), System.currentTimeMillis() - 60_000)

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 7), nickname = "prod"))),
            lastSessions = listOf(unsaved),
            onOpenLastSession = { opened = it },
            onSaveLastSession = { session, folder, done ->
                saved = session
                savedFolder = folder
                done(null)
            },
        )

        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_last_sessions_title).uppercase())
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_last_save_${unsaved.key}").performClick()
        // Saving asks which folder first; nothing is stored until that is confirmed.
        assertNull(saved)
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()
        assertEquals(unsaved, saved)
        assertEquals(SaveFolder.None, savedFolder)
        composeTestRule.onNodeWithTag("save_session_dialog").assertDoesNotExist()
        assertNull(opened)

        composeTestRule.onNodeWithTag("shelldon_last_${unsaved.key}").performClick()
        assertEquals(unsaved, opened)
    }

    @Test
    fun lastSessions_savedHostHasNoSaveButton() {
        val host = testHost(id = UUID(0, 8), nickname = "db")
        val session = LastSession.Saved(host.copy(lastConnect = System.currentTimeMillis()))

        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            lastSessions = listOf(session),
        )

        composeTestRule.onNodeWithTag("shelldon_last_${session.key}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_last_save_${session.key}").assertDoesNotExist()
    }

    @Test
    fun lastSessions_areNarrowedBySearching() {
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.2", 22), System.currentTimeMillis())

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 9), nickname = "prod"))),
            lastSessions = listOf(unsaved),
        )
        composeTestRule.onNodeWithTag("shelldon_last_${unsaved.key}").assertIsDisplayed()

        composeTestRule.onNodeWithTag("shelldon_search").performTextInput("prod")

        composeTestRule.onNodeWithTag("shelldon_last_${unsaved.key}").assertDoesNotExist()
    }

    @Test
    fun runningQuickConnect_isAnActiveSessionWithSaveButton() {
        var saved: Host? = null
        val temp = testHost(id = UUID(0, 10), nickname = "root@10.0.0.9").copy(isTemporary = true)

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 11), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onSaveActiveSession = { host, _, done ->
                saved = host
                done(null)
            },
        )

        composeTestRule.onNodeWithTag("shelldon_session_${temp.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_save_${temp.id}").performClick()
        assertNull(saved)
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()

        assertEquals(temp, saved)
    }

    @Test
    fun saveDialog_startsOnNoFolderAndOffersTheExistingFoldersAndANewOne() {
        val work = HostGroup(id = UUID(5, 1), name = "Work")
        val prod = HostGroup(id = UUID(5, 2), parentId = work.id, name = "Prod")
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.2", 22), System.currentTimeMillis())
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 20), nickname = "web"))),
            lastSessions = listOf(unsaved),
            groupSnapshot = GroupSnapshot(listOf(work, prod), emptyList(), emptyList(), emptyList()),
        )

        composeTestRule.onNodeWithTag("shelldon_last_save_${unsaved.key}").performClick()

        composeTestRule.onNodeWithTag("save_session_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_save_no_folder)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_session_folder").performClick()
        composeTestRule.onNodeWithTag("save_session_option_${work.id}").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work / Prod").assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_session_option_new").assertIsDisplayed()
    }

    @Test
    fun saveDialog_savesIntoAnExistingFolder() {
        val work = HostGroup(id = UUID(5, 1), name = "Work")
        var folder: SaveFolder? = null
        val temp = testHost(id = UUID(0, 21), nickname = "root@10.0.0.9").copy(isTemporary = true)
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 22), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            groupSnapshot = GroupSnapshot(listOf(work), emptyList(), emptyList(), emptyList()),
            onSaveActiveSession = { _, chosen, done ->
                folder = chosen
                done(null)
            },
        )

        composeTestRule.onNodeWithTag("shelldon_session_save_${temp.id}").performClick()
        composeTestRule.onNodeWithTag("save_session_folder").performClick()
        composeTestRule.onNodeWithTag("save_session_option_${work.id}").performClick()
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()

        assertEquals(SaveFolder.Existing(work.id), folder)
    }

    @Test
    fun saveDialog_canCreateTheFolderInTheSameStep() {
        var folder: SaveFolder? = null
        val temp = testHost(id = UUID(0, 23), nickname = "root@10.0.0.9").copy(isTemporary = true)
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 24), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onSaveActiveSession = { _, chosen, done ->
                folder = chosen
                done(null)
            },
        )

        composeTestRule.onNodeWithTag("shelldon_session_save_${temp.id}").performClick()
        composeTestRule.onNodeWithTag("save_session_folder").performClick()
        composeTestRule.onNodeWithTag("save_session_option_new").performClick()
        // A new folder needs a name before it can be saved.
        composeTestRule.onNodeWithTag("save_session_confirm").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("save_session_new_name").performTextInput("Lab")
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()

        assertEquals(SaveFolder.New("Lab"), folder)
    }

    @Test
    fun saveDialog_staysOpenAndSaysWhyWhenTheFolderNameIsRefused() {
        val temp = testHost(id = UUID(0, 25), nickname = "root@10.0.0.9").copy(isTemporary = true)
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 26), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onSaveActiveSession = { _, _, done -> done(Rejection.NAME_TAKEN) },
        )

        composeTestRule.onNodeWithTag("shelldon_session_save_${temp.id}").performClick()
        composeTestRule.onNodeWithTag("save_session_folder").performClick()
        composeTestRule.onNodeWithTag("save_session_option_new").performClick()
        composeTestRule.onNodeWithTag("save_session_new_name").performTextInput("Work")
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()

        composeTestRule.onNodeWithTag("save_session_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("save_session_error").assertIsDisplayed()
    }

    @Test
    fun saveDialog_cancelStoresNothing() {
        var called = false
        val temp = testHost(id = UUID(0, 27), nickname = "root@10.0.0.9").copy(isTemporary = true)
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 28), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onSaveActiveSession = { _, _, done ->
                called = true
                done(null)
            },
        )

        composeTestRule.onNodeWithTag("shelldon_session_save_${temp.id}").performClick()
        composeTestRule.onNodeWithTag("save_session_cancel").performClick()

        assertEquals(false, called)
        composeTestRule.onNodeWithTag("save_session_dialog").assertDoesNotExist()
    }

    @Test
    fun newButton_asksWhetherToCreateAHostOrAFolder() {
        val edits = mutableListOf<Host?>()
        val newHosts = mutableListOf<UUID?>()
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 30), nickname = "web"))),
            onNavigateToEditHost = { edits += it },
            onNavigateToNewHost = { newHosts += it },
        )

        composeTestRule.onNodeWithTag("host_new").performClick()
        // Nothing opens yet: the button only offers the two choices.
        composeTestRule.onNodeWithTag("host_new_host").assertIsDisplayed()
        composeTestRule.onNodeWithTag("host_new_folder").assertIsDisplayed()
        assertTrue(edits.isEmpty() && newHosts.isEmpty())

        composeTestRule.onNodeWithTag("host_new_host").performClick()

        // A new host is the editor with no host, and no folder is open here.
        assertTrue(edits.isEmpty())
        assertEquals(listOf<UUID?>(null), newHosts)
    }

    @Test
    fun newButton_insideAnOpenFolderStartsTheHostInThatFolder() {
        val work = HostGroup(id = UUID(5, 11), name = "Work")
        val newHosts = mutableListOf<UUID?>()
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 32), nickname = "web"))),
            groupSnapshot = GroupSnapshot(listOf(work), emptyList(), emptyList(), emptyList()),
            onNavigateToNewHost = { newHosts += it },
        )

        composeTestRule.onNodeWithTag("group_${work.id}").performClick()
        composeTestRule.onNodeWithTag("host_new").performClick()
        composeTestRule.onNodeWithTag("host_new_host").performClick()

        assertEquals(listOf<UUID?>(work.id), newHosts)
    }

    @Test
    fun newButton_folderChoiceOpensTheFolderEditor() {
        setContent(uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 31), nickname = "web"))))

        composeTestRule.onNodeWithTag("host_new").performClick()
        composeTestRule.onNodeWithTag("host_new_folder").performClick()

        composeTestRule.onNodeWithTag("group_name").assertIsDisplayed()
    }

    @Test
    fun folderChip_isNotBelowTheSearchFieldAnymore() {
        setContent(uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 32), nickname = "web"))))

        composeTestRule.onNodeWithText("+ Folder").assertDoesNotExist()
    }

    @Test
    fun searchField_saysItCanAlsoQuickConnect() {
        setContent(uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 33), nickname = "web"))))

        composeTestRule.onNodeWithText("Search, or quick connect user@host").assertIsDisplayed()
    }

    @Test
    fun quickConnect_keepsTheTextAndTheMatchingLastSessionStaysVisible() {
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.2", 22), System.currentTimeMillis())

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 12), nickname = "prod"))),
            lastSessions = listOf(unsaved),
        )

        composeTestRule.onNodeWithTag("shelldon_search").performTextInput("root@10.0.0.2")
        composeTestRule.onNodeWithTag("shelldon_quick_connect_row").performClick()

        composeTestRule.onNodeWithTag("shelldon_search").assertTextContains("root@10.0.0.2")
        composeTestRule.onNodeWithTag("shelldon_last_${unsaved.key}").assertIsDisplayed()
    }

    @Test
    fun clearButton_emptiesTheSearchField() {
        val web = testHost(id = UUID(0, 13), nickname = "web-01")
        val db = testHost(id = UUID(0, 14), nickname = "db-01")

        setContent(uiState = HostListUiState(hosts = listOf(web, db)))
        composeTestRule.onNodeWithTag("shelldon_search_clear").assertDoesNotExist()

        composeTestRule.onNodeWithTag("shelldon_search").performTextInput("web")
        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(db.id)).assertDoesNotExist()

        composeTestRule.onNodeWithTag("shelldon_search_clear").performClick()

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(db.id)).assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_search_clear").assertDoesNotExist()
    }

    @Test
    fun emptyState_offersTheSshImport() {
        var opened = 0
        setContent(uiState = HostListUiState(hosts = emptyList()), onImportSsh = { opened++ })

        composeTestRule.onNodeWithTag("empty_import_ssh").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }

    @Test
    fun emptyState_hasAddImportAndRestoreButtons_eachOnce() {
        setContent(uiState = HostListUiState(hosts = emptyList()))

        val activity = composeTestRule.activity
        composeTestRule.onAllNodesWithText(activity.getString(R.string.shelldon_empty_add)).assertCountEquals(1)
        composeTestRule.onAllNodesWithText(activity.getString(R.string.shelldon_sshimport_title)).assertCountEquals(1)
        composeTestRule.onAllNodesWithText(activity.getString(R.string.shelldon_empty_restore)).assertCountEquals(1)
    }

    @Test
    fun emptyState_restoreButtonOpensTheBackupRestore() {
        var restores = 0
        setContent(uiState = HostListUiState(hosts = emptyList()), onRestoreBackup = { restores++ })

        composeTestRule.onNodeWithTag("empty_restore_backup").assertIsDisplayed().performClick()

        assertEquals(1, restores)
    }

    @Test
    fun overflowMenu_hasNoSecondImportEntryPoint() {
        val web = testHost(id = UUID(0, 24), nickname = "web-01")
        setContent(uiState = HostListUiState(hosts = listOf(web)))

        composeTestRule.onNodeWithContentDescription(composeTestRule.activity.getString(R.string.button_more_options)).performClick()

        // One "Import hosts" entry, which opens the chooser; the JSON file import lives inside it.
        val chooser = composeTestRule.activity.getString(R.string.shelldon_sshimport_title)
        composeTestRule.onAllNodesWithText(chooser).assertCountEquals(1)
        composeTestRule.onNodeWithTag("host_menu_import_file").assertDoesNotExist()
    }

    @Test
    fun overflowMenu_offersTheSshImport() {
        var opened = 0
        val web = testHost(id = UUID(0, 21), nickname = "web-01")
        setContent(uiState = HostListUiState(hosts = listOf(web)), onImportSsh = { opened++ })

        composeTestRule.onNodeWithContentDescription(composeTestRule.activity.getString(R.string.button_more_options)).performClick()
        composeTestRule.onNodeWithTag("host_menu_import_ssh").assertIsDisplayed().performClick()

        assertEquals(1, opened)
    }

    @Test
    fun filesAction_isOnlyAvailableOnAConnectedHost() {
        val web = testHost(id = UUID(0, 22), nickname = "web-01")
        val db = testHost(id = UUID(0, 23), nickname = "db-01")
        var filesFor: Host? = null
        setContent(
            uiState = HostListUiState(
                hosts = listOf(web, db),
                connectionStates = mapOf(web.id to ConnectionState.CONNECTED, db.id to ConnectionState.DISCONNECTED),
            ),
            onNavigateToFiles = { filesFor = it },
        )

        composeTestRule.onNodeWithTag(HostListTestTags.itemMenuButton(db.id)).performClick()
        composeTestRule.onNodeWithTag("host_files_${db.id}").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("host_files_${db.id}").performClick()
        assertNull(filesFor)
    }

    @Test
    fun filesAction_opensTheFilesOfAConnectedHost() {
        val web = testHost(id = UUID(0, 24), nickname = "web-01")
        var filesFor: Host? = null
        setContent(
            uiState = HostListUiState(hosts = listOf(web), connectionStates = mapOf(web.id to ConnectionState.CONNECTED)),
            onNavigateToFiles = { filesFor = it },
        )

        composeTestRule.onNodeWithTag(HostListTestTags.itemMenuButton(web.id)).performClick()
        composeTestRule.onNodeWithTag("host_files_${web.id}").assertIsEnabled().performClick()

        assertEquals(web.id, filesFor?.id)
    }

    @Test
    fun hostCard_longPressOpensTheThreeDotsMenuAndDoesNotConnect() {
        val host = testHost(id = UUID(0, 40), nickname = "prod")
        val edits = mutableListOf<Host?>()
        var connected = false
        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            onNavigateToConsole = { connected = true },
            onNavigateToEditHost = { edits += it },
        )
        val editLabel = composeTestRule.activity.getString(R.string.list_host_edit)

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(host.id)).performTouchInput { longClick() }

        composeTestRule.onNodeWithText(editLabel).assertIsDisplayed()
        assertTrue(!connected)
        composeTestRule.onNodeWithText(editLabel).performClick()
        assertEquals(listOf<Host?>(host), edits)
    }

    @Test
    fun hostCard_menuOffersANewSession_onlyWhileTheHostIsConnected() {
        val live = testHost(id = UUID(0, 43), nickname = "live")
        val idle = testHost(id = UUID(0, 44), nickname = "idle")
        val opened = mutableListOf<Host>()
        setContent(
            uiState = HostListUiState(
                hosts = listOf(live, idle),
                connectionStates = mapOf(live.id to ConnectionState.CONNECTED, idle.id to ConnectionState.DISCONNECTED),
            ),
            onNewSession = { opened += it },
        )
        val label = composeTestRule.activity.getString(R.string.shelldon_host_new_session)

        // A host that is not connected just connects, so there is nothing to add to.
        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(idle.id)).performTouchInput { longClick() }
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit)).assertIsDisplayed()
        composeTestRule.onNodeWithText(label).assertDoesNotExist()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit)).performClick()

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(live.id)).performTouchInput { longClick() }
        composeTestRule.onNodeWithText(label).assertIsDisplayed()
        composeTestRule.onNodeWithText(label).performClick()
        assertEquals(listOf(live), opened)
    }

    @Test
    fun hostCard_inShortcutMode_longPressOpensNoMenu() {
        val host = testHost(id = UUID(0, 41), nickname = "prod")
        setContent(uiState = HostListUiState(hosts = listOf(host)), makingShortcut = true)

        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(host.id)).performTouchInput { longClick() }

        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit))
            .assertDoesNotExist()
    }

    @Test
    fun folderCard_longPressOpensTheMenuAndDoesNotOpenTheFolder() {
        val work = HostGroup(id = UUID(6, 1), name = "Work")
        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 42), nickname = "web"))),
            groupSnapshot = GroupSnapshot(listOf(work), emptyList(), emptyList(), emptyList()),
        )
        val editLabel = composeTestRule.activity.getString(R.string.shelldon_group_edit)

        composeTestRule.onNodeWithTag("group_${work.id}").performTouchInput { longClick() }

        composeTestRule.onNodeWithText(editLabel).assertIsDisplayed()
        // The folder is still listed, so it was not opened.
        composeTestRule.onNodeWithTag("group_${work.id}").assertIsDisplayed()
        composeTestRule.onNodeWithText(editLabel).performClick()
        composeTestRule.onNodeWithTag("group_name").assertIsDisplayed()
    }

    @Test
    fun lastSessions_savedHostThreeDotsOpenTheHostMenu() {
        val host = testHost(id = UUID(0, 50), nickname = "prod")
        val session = LastSession.Saved(host.copy(lastConnect = System.currentTimeMillis() - 60_000))
        val edits = mutableListOf<Host?>()
        var opened = false
        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            lastSessions = listOf(session),
            onOpenLastSession = { opened = true },
            onNavigateToEditHost = { edits += it },
        )
        val editLabel = composeTestRule.activity.getString(R.string.list_host_edit)

        composeTestRule.onNodeWithTag("shelldon_last_menu_${session.key}").performClick()

        composeTestRule.onNodeWithText(editLabel).assertIsDisplayed()
        assertTrue(!opened)
        composeTestRule.onNodeWithText(editLabel).performClick()
        assertEquals(listOf<Host?>(session.host), edits)
    }

    @Test
    fun lastSessions_savedHostLongPressOpensTheHostMenuAndDoesNotConnect() {
        val host = testHost(id = UUID(0, 51), nickname = "prod")
        val session = LastSession.Saved(host.copy(lastConnect = System.currentTimeMillis() - 60_000))
        var opened = false
        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            lastSessions = listOf(session),
            onOpenLastSession = { opened = true },
        )

        composeTestRule.onNodeWithTag("shelldon_last_${session.key}").performTouchInput { longClick() }

        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit))
            .assertIsDisplayed()
        assertTrue(!opened)
    }

    @Test
    fun lastSessions_savedHostCanBeDeletedFromItsMenuAfterConfirming() {
        val host = testHost(id = UUID(0, 52), nickname = "prod")
        val session = LastSession.Saved(host.copy(lastConnect = System.currentTimeMillis() - 60_000))
        val deleted = mutableListOf<Host>()
        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            lastSessions = listOf(session),
            onDeleteHost = { deleted += it },
        )

        composeTestRule.onNodeWithTag("shelldon_last_menu_${session.key}").performClick()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_delete)).performClick()

        // Destructive items still ask first, exactly like on the host card.
        assertTrue(deleted.isEmpty())
        val yes = composeTestRule.activity.getString(R.string.button_yes)
        composeTestRule.onNodeWithText(yes).assertIsDisplayed()
        composeTestRule.onNodeWithText(yes).performClick()
        assertEquals(listOf(session.host), deleted)
    }

    @Test
    fun lastSessions_unsavedMenuOffersSaveAndRemove() {
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.7", 22), System.currentTimeMillis() - 60_000)
        val forgotten = mutableListOf<LastSession.Unsaved>()
        var opened = false
        setContent(
            lastSessions = listOf(unsaved),
            onOpenLastSession = { opened = true },
            onForgetLastSession = { forgotten += it },
        )

        composeTestRule.onNodeWithTag("shelldon_last_menu_${unsaved.key}").performClick()
        composeTestRule
            .onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_save_session_cd, unsaved.target.nickname))
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_last_forget_${unsaved.key}").performClick()

        assertEquals(listOf(unsaved), forgotten)
        assertTrue(!opened)
    }

    @Test
    fun lastSessions_unsavedLongPressOpensTheMenu() {
        val unsaved = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.8", 22), System.currentTimeMillis() - 60_000)
        var opened = false
        setContent(lastSessions = listOf(unsaved), onOpenLastSession = { opened = true })

        composeTestRule.onNodeWithTag("shelldon_last_${unsaved.key}").performTouchInput { longClick() }

        composeTestRule.onNodeWithTag("shelldon_last_forget_${unsaved.key}").assertIsDisplayed()
        assertTrue(!opened)
    }

    @Test
    fun lastSessions_showTheKeyExchangeSeenLastTime() {
        val seen = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.9", 22), System.currentTimeMillis() - 60_000)
        val never = LastSession.Unsaved(QuickConnectTarget("root", "10.0.0.10", 22), System.currentTimeMillis() - 120_000)

        setContent(lastSessions = listOf(seen, never), lastKeyExchanges = mapOf(seen.key to SessionKeyExchange.CLASSICAL))

        composeTestRule.onNodeWithTag("shelldon_last_kex_${seen.key}", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(composeTestRule.activity.getString(R.string.shelldon_badge_classical_cd))
        composeTestRule.onNodeWithTag("shelldon_last_kex_${never.key}", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun sessionCard_showsThePostQuantumBadge() {
        val host = testHost(id = UUID(0, 30), nickname = "pq-box")

        setContent(
            uiState = connectedUiState(host),
            keyExchanges = mapOf(host.id to SessionKeyExchange.POST_QUANTUM),
        )

        // The words, not the short label, are what TalkBack reads.
        composeTestRule.onNodeWithTag("shelldon_session_kex_${host.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(composeTestRule.activity.getString(R.string.shelldon_badge_pq_cd))
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_badge_pq), useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun sessionCard_showsAQuietClassicalMarkerForAnOtherwiseNormalSession() {
        val host = testHost(id = UUID(0, 31), nickname = "old-box")

        setContent(
            uiState = connectedUiState(host),
            keyExchanges = mapOf(host.id to SessionKeyExchange.CLASSICAL),
        )

        composeTestRule.onNodeWithTag("shelldon_session_kex_${host.id}", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(composeTestRule.activity.getString(R.string.shelldon_badge_classical_cd))
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.shelldon_badge_pq), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun sessionCard_hasNoBadgeUntilTheHandshakeHasAnAnswer() {
        val host = testHost(id = UUID(0, 32), nickname = "connecting")

        setContent(uiState = connectedUiState(host))

        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_kex_${host.id}", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun sessionCard_longPressOpensTheHostMenuAndDoesNotOpenTheSession() {
        var opened: Host? = null
        var edited: Host? = null
        val host = testHost(id = UUID(0, 33), nickname = "web-01")

        setContent(
            uiState = connectedUiState(host),
            onNavigateToConsole = { opened = it },
            onNavigateToEditHost = { edited = it },
        )
        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").performTouchInput { longClick(CARD_CORNER) }

        assertNull(opened)
        // The same menu as the host card, and the old port-forward list is not in it any more.
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_portforwards)).assertDoesNotExist()
        composeTestRule.onNodeWithTag("host_files_${host.id}").assertIsEnabled()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit)).performClick()
        assertEquals(host, edited)
    }

    @Test
    fun sessionCard_tapStillOpensTheSession() {
        var opened: Host? = null
        val host = testHost(id = UUID(0, 34), nickname = "web-02")

        setContent(uiState = connectedUiState(host), onNavigateToConsole = { opened = it })
        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").performClick()

        assertEquals(host, opened)
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit)).assertDoesNotExist()
    }

    @Test
    fun hostCard_menuHasNoPortForwardsItem() {
        val host = testHost(id = UUID(0, 35), nickname = "db-01")

        setContent(uiState = HostListUiState(hosts = listOf(host)))
        composeTestRule.onNodeWithTag(HostListTestTags.itemRow(host.id)).performTouchInput { longClick() }

        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_edit)).assertIsDisplayed()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.list_host_portforwards)).assertDoesNotExist()
    }

    @Test
    fun runningQuickConnect_longPressOffersSaveAndSavesThroughTheDialog() {
        var saved: Host? = null
        val temp = testHost(id = UUID(0, 36), nickname = "root@10.0.0.9").copy(isTemporary = true)

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 37), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onSaveActiveSession = { host, _, done ->
                saved = host
                done(null)
            },
        )
        composeTestRule.onNodeWithTag("shelldon_session_${temp.id}").performTouchInput { longClick(CARD_CORNER) }
        composeTestRule.onNodeWithTag("shelldon_session_menu_save_${temp.id}").performClick()
        assertNull(saved)
        composeTestRule.onNodeWithTag("save_session_confirm").performClick()

        assertEquals(temp, saved)
    }

    @Test
    fun runningQuickConnect_disconnectFromTheMenuAsksFirst() {
        var disconnected: Host? = null
        val temp = testHost(id = UUID(0, 38), nickname = "root@10.0.0.10").copy(isTemporary = true)

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 39), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onDisconnectHost = { disconnected = it },
        )
        composeTestRule.onNodeWithTag("shelldon_session_${temp.id}").performTouchInput { longClick(CARD_CORNER) }
        composeTestRule.onNodeWithTag("shelldon_session_menu_disconnect_${temp.id}").performClick()

        // Nothing happens until the question is answered.
        assertNull(disconnected)
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.button_yes)).performClick()
        assertEquals(temp, disconnected)
    }

    @Test
    fun runningQuickConnect_declineKeepsTheSessionConnected() {
        var disconnected: Host? = null
        val temp = testHost(id = UUID(0, 40), nickname = "root@10.0.0.11").copy(isTemporary = true)

        setContent(
            uiState = HostListUiState(hosts = listOf(testHost(id = UUID(0, 41), nickname = "prod"))),
            unsavedSessions = listOf(temp),
            onDisconnectHost = { disconnected = it },
        )
        composeTestRule.onNodeWithTag("shelldon_session_${temp.id}").performTouchInput { longClick(CARD_CORNER) }
        composeTestRule.onNodeWithTag("shelldon_session_menu_disconnect_${temp.id}").performClick()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.button_no)).performClick()

        assertNull(disconnected)
        composeTestRule.onNodeWithTag("shelldon_session_${temp.id}").assertIsDisplayed()
    }

    @Test
    fun extraSessionOfASavedHost_hasNoSaveAndIsDisconnectedByItself() {
        var disconnected: Host? = null
        val host = testHost(id = UUID(0, 60), nickname = "web")
        val extra = host.copy(id = UUID(0, 61), nickname = "web (2)", isTemporary = true)

        setContent(
            uiState = connectedUiState(host),
            extraSessions = mapOf(host.id to listOf(extra)),
            onDisconnectHost = { disconnected = it },
        )

        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_${extra.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_save_${extra.id}").assertDoesNotExist()
        composeTestRule.onNodeWithTag("shelldon_session_${extra.id}").performTouchInput { longClick(CARD_CORNER) }
        composeTestRule.onNodeWithTag("shelldon_session_menu_save_${extra.id}").assertDoesNotExist()
        composeTestRule.onNodeWithTag("shelldon_session_menu_disconnect_${extra.id}").performClick()
        composeTestRule.onNodeWithText(composeTestRule.activity.getString(R.string.button_yes)).performClick()

        assertEquals(extra, disconnected)
    }

    @Test
    fun extraSession_staysListedWhenTheFirstSessionHasEnded() {
        val host = testHost(id = UUID(0, 62), nickname = "web")
        val extra = host.copy(id = UUID(0, 63), nickname = "web (2)", isTemporary = true)

        setContent(
            uiState = HostListUiState(hosts = listOf(host)),
            extraSessions = mapOf(host.id to listOf(extra)),
        )

        composeTestRule.onNodeWithTag("shelldon_session_${extra.id}").assertIsDisplayed()
        composeTestRule.onNodeWithTag("shelldon_session_${host.id}").assertDoesNotExist()
    }

    private fun connectedUiState(host: Host) = HostListUiState(
        hosts = listOf(host),
        connectionStates = mapOf(host.id to ConnectionState.CONNECTED),
    )

    private fun setContent(
        uiState: HostListUiState = HostListUiState(),
        makingShortcut: Boolean = false,
        onImportSsh: () -> Unit = {},
        onRestoreBackup: () -> Unit = {},
        onNavigateToFiles: (Host) -> Unit = {},
        onNewSession: (Host) -> Unit = {},
        onNavigateToConsole: (Host) -> Unit = {},
        onSelectShortcut: (Host) -> Unit = {},
        onNavigateToEditHost: (Host) -> Unit = {},
        onNavigateToNewHost: (UUID?) -> Unit = {},
        onQuickConnect: (QuickConnectTarget) -> Unit = {},
        unsavedSessions: List<Host> = emptyList(),
        extraSessions: Map<UUID, List<Host>> = emptyMap(),
        lastSessions: List<LastSession> = emptyList(),
        onSaveActiveSession: (Host, SaveFolder, (Rejection?) -> Unit) -> Unit = { _, _, done -> done(null) },
        onOpenLastSession: (LastSession) -> Unit = {},
        onSaveLastSession: (LastSession.Unsaved, SaveFolder, (Rejection?) -> Unit) -> Unit = { _, _, done -> done(null) },
        onForgetLastSession: (LastSession.Unsaved) -> Unit = {},
        onDeleteHost: (Host) -> Unit = {},
        onDisconnectHost: (Host) -> Unit = {},
        keyExchanges: Map<UUID, SessionKeyExchange> = emptyMap(),
        lastKeyExchanges: Map<String, SessionKeyExchange> = emptyMap(),
        groupSnapshot: GroupSnapshot = GroupSnapshot(emptyList(), emptyList(), emptyList(), emptyList()),
    ) {
        composeTestRule.setContent {
            ConnectBotTheme {
                ShelldonHostListContent(
                    uiState = uiState,
                    makingShortcut = makingShortcut,
                    onNavigateToConsole = onNavigateToConsole,
                    onSelectShortcut = onSelectShortcut,
                    onNavigateToEditHost = onNavigateToEditHost,
                    onNavigateToNewHost = onNavigateToNewHost,
                    onNavigateToProfiles = {},
                    onNavigateToHelp = {},
                    onToggleSortOrder = {},
                    onDeleteHost = onDeleteHost,
                    onDuplicateHost = {},
                    onForgetHostKeys = {},
                    onDisconnectHost = onDisconnectHost,
                    onDisconnectAll = {},
                    onQuickConnect = onQuickConnect,
                    onImportSsh = onImportSsh,
                    onRestoreBackup = onRestoreBackup,
                    onNavigateToFiles = onNavigateToFiles,
                    onNewSession = onNewSession,
                    unsavedSessions = unsavedSessions,
                    extraSessions = extraSessions,
                    keyExchanges = keyExchanges,
                    lastKeyExchanges = lastKeyExchanges,
                    lastSessions = lastSessions,
                    onSaveActiveSession = onSaveActiveSession,
                    onOpenLastSession = onOpenLastSession,
                    onSaveLastSession = onSaveLastSession,
                    onForgetLastSession = onForgetLastSession,
                    groupSnapshot = groupSnapshot,
                )
            }
        }
    }

    private fun testHost(id: UUID, nickname: String): Host = Host(
        id = id,
        nickname = nickname,
        protocol = "ssh",
        username = "user",
        hostname = "$nickname.example.com",
        port = 22,
        color = "#2196F3",
    )
}

/**
 * Where a long-press lands on a session card: the top-left padding, away from the Save button that an
 * unsaved session carries in its lower right, because the button takes a press that lands on it.
 */
private val CARD_CORNER = Offset(20f, 20f)
