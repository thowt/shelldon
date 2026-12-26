/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.data.groups.GroupSnapshot
import org.connectbot.shelldon.data.groups.HostGroup
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class TerminalAlertCenterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var settings: AlertSettings
    private var now = 0L
    private var snapshotReads = 0

    private val parent = HostGroup(id = UUID(0, 1), name = "prod")
    private val child = HostGroup(id = UUID(0, 2), parentId = parent.id, name = "web")
    private val loose = Host(id = UUID(0, 10), nickname = "loose", hostname = "a")
    private val inFolder = Host(id = UUID(0, 11), nickname = "inside", hostname = "b", groupId = child.id)

    private lateinit var center: TerminalAlertCenter

    @Before
    fun setUp() {
        context.getSharedPreferences("shelldon_terminal_alerts", Context.MODE_PRIVATE).edit { clear() }
        settings = AlertSettings(context)
        center = TerminalAlertCenter(
            settings,
            snapshot = {
                snapshotReads++
                GroupSnapshot(listOf(parent, child), emptyList(), emptyList(), emptyList())
            },
            limiter = AlertRateLimiter(burst = 2, refillMillis = 10_000, clock = { now }),
        )
    }

    private fun admit(host: Host, text: String = "done", session: String = "s1") = runBlocking {
        center.admit(host, session, TerminalAlert(null, text))
    }

    @Test
    fun nothingIsShownUntilSomebodyTurnsItOn() {
        assertThat(admit(loose)).isNull()
        assertThat(admit(inFolder)).isNull()
    }

    @Test
    fun aHostThatIsOnShowsTheCleanedText() {
        settings.setHost(loose.id, AlertChoice.ON)
        assertThat(admit(loose, "Build\nfinished https://x.example")).isEqualTo("Build finished [link]")
    }

    @Test
    fun aFolderThatIsOnCoversTheHostsInsideAndBelow() {
        settings.setGroup(parent.id, AlertChoice.ON)
        assertThat(admit(inFolder)).isEqualTo("done")
        assertThat(admit(loose)).isNull()
    }

    @Test
    fun aHostCanOptOutOfAFolderThatIsOn() {
        settings.setGroup(parent.id, AlertChoice.ON)
        settings.setHost(inFolder.id, AlertChoice.OFF)
        assertThat(admit(inFolder)).isNull()
    }

    @Test
    fun anAlertWithNothingReadableIsDroppedWithoutUsingTheLimit() {
        settings.setHost(loose.id, AlertChoice.ON)
        repeat(5) { assertThat(admit(loose, "\u200B\u001b")).isNull() }
        assertThat(admit(loose, "one")).isEqualTo("one")
        assertThat(admit(loose, "two")).isEqualTo("two")
    }

    @Test
    fun aSessionIsLimitedAndRecovers() {
        settings.setHost(loose.id, AlertChoice.ON)
        assertThat(admit(loose, "1")).isNotNull()
        assertThat(admit(loose, "2")).isNotNull()
        assertThat(admit(loose, "3")).isNull()
        now += 10_000
        assertThat(admit(loose, "4")).isEqualTo("4")
    }

    @Test
    fun sessionsAreLimitedSeparately() {
        settings.setHost(loose.id, AlertChoice.ON)
        repeat(2) { admit(loose, "x", session = "a") }
        assertThat(admit(loose, "x", session = "a")).isNull()
        assertThat(admit(loose, "x", session = "b")).isEqualTo("x")
    }

    @Test
    fun theFoldersAreOnlyReadWhenTheyCanMatter() {
        assertThat(admit(inFolder)).isNull()
        assertThat(snapshotReads).isEqualTo(0)

        settings.setGroup(parent.id, AlertChoice.ON)
        assertThat(admit(loose)).isNull()
        assertThat(snapshotReads).isEqualTo(0)

        assertThat(admit(inFolder)).isEqualTo("done")
        assertThat(snapshotReads).isEqualTo(1)
    }

    @Test
    fun anEndedSessionStartsFreshIfItsIdIsUsedAgain() {
        settings.setHost(loose.id, AlertChoice.ON)
        repeat(2) { admit(loose) }
        assertThat(admit(loose)).isNull()
        center.sessionEnded("s1")
        assertThat(admit(loose)).isEqualTo("done")
    }
}
