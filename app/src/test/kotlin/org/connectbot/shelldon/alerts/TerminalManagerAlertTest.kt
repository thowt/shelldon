/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.entity.Host
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.ConnectionNotifier
import org.connectbot.service.NotificationSession
import org.connectbot.service.TerminalBridge
import org.connectbot.service.TerminalManager
import org.connectbot.shelldon.data.groups.GroupSnapshot
import org.connectbot.util.PreferenceConstants
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.UUID

/** Which terminal alerts become notifications: the routing in [TerminalManager.onTerminalAlert]. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TerminalManagerAlertTest {
    private val dispatcher = StandardTestDispatcher()
    private val hostA = Host(id = UUID(0, 1), nickname = "hostA")
    private val hostB = Host(id = UUID(0, 2), nickname = "hostB")
    private lateinit var manager: TerminalManager
    private lateinit var settings: AlertSettings
    private lateinit var bridgeA: TerminalBridge
    private lateinit var bridgeB: TerminalBridge
    private lateinit var notifier: ConnectionNotifier

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("shelldon_terminal_alerts", Context.MODE_PRIVATE).edit { clear() }
        settings = AlertSettings(context)

        manager = spy(TerminalManager())
        manager.dispatchers = CoroutineDispatchers(default = dispatcher, io = dispatcher, main = dispatcher)
        manager.prefs = context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
        notifier = mock(ConnectionNotifier::class.java)
        manager.connectionNotifier = notifier
        manager.alertCenter = TerminalAlertCenter(
            settings,
            snapshot = { GroupSnapshot(emptyList(), emptyList(), emptyList(), emptyList()) },
            limiter = AlertRateLimiter(),
        )
        // The user is somewhere else in the app unless a test says otherwise.
        doReturn(false).`when`(manager).isUiVisible
        bridgeA = bridge(hostA)
        bridgeB = bridge(hostB)
    }

    private fun session(host: Host) = NotificationSession("session-${host.id}", host, connected = true)

    @Test
    fun anAllowedAlertBecomesANotificationWithTheCleanedText() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)

        manager.onTerminalAlert(bridgeA, TerminalAlert(title = "Claude", body = "needs\nyou https://x.example"))
        advanceUntilIdle()

        verify(notifier).showTerminalAlert(manager, session(hostA), "Claude: needs you [link]", false)
    }

    @Test
    fun urgencyIsPassedOn() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)

        manager.onTerminalAlert(bridgeA, TerminalAlert(title = null, body = "Waiting", urgent = true))
        advanceUntilIdle()

        verify(notifier).showTerminalAlert(manager, session(hostA), "Waiting", true)
    }

    @Test
    fun nothingIsShownForAHostThatHasNotOptedIn() = runTest(dispatcher) {
        manager.onTerminalAlert(bridgeA, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier, never()).showTerminalAlert(manager, session(hostA), "Build finished", false)
    }

    @Test
    fun theOptInOfOneHostDoesNotCoverAnother() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)

        manager.onTerminalAlert(bridgeB, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier, never()).showTerminalAlert(manager, session(hostB), "Build finished", false)
    }

    @Test
    fun anAlertFromTheSessionOnScreenIsDropped() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)
        doReturn(true).`when`(manager).isUiVisible
        manager.setVisibleConsole(Any(), bridgeA)

        manager.onTerminalAlert(bridgeA, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier, never()).showTerminalAlert(manager, session(hostA), "Build finished", false)
    }

    @Test
    fun anAlertFromAnotherSessionIsShownWhileTheAppIsOpen() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)
        doReturn(true).`when`(manager).isUiVisible
        manager.setVisibleConsole(Any(), bridgeB)

        manager.onTerminalAlert(bridgeA, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier).showTerminalAlert(manager, session(hostA), "Build finished", false)
    }

    @Test
    fun theMainNotificationSwitchTurnsAlertsOffToo() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)
        manager.prefs.edit { putBoolean(PreferenceConstants.CONNECTION_ALERTS, false) }

        manager.onTerminalAlert(bridgeA, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier, never()).showTerminalAlert(manager, session(hostA), "Build finished", false)
    }

    @Test
    fun anAlertForASessionThatHasBeenReplacedIsDropped() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)
        val replaced = mock(TerminalBridge::class.java)
        `when`(replaced.host).thenReturn(hostA)
        `when`(replaced.notificationSessionId).thenReturn("session-old", "session-new")

        manager.onTerminalAlert(replaced, TerminalAlert(null, "Build finished"))
        advanceUntilIdle()

        verify(notifier, never()).showTerminalAlert(manager, session(hostA), "Build finished", false)
    }

    @Test
    fun aFloodIsLimited() = runTest(dispatcher) {
        settings.setHost(hostA.id, AlertChoice.ON)

        repeat(20) { manager.onTerminalAlert(bridgeA, TerminalAlert(null, "message $it")) }
        advanceUntilIdle()

        // Counted from the calls themselves: Mockito's matchers hand null to Kotlin parameters that cannot be null.
        val shown = mockingDetails(notifier).invocations.count { it.method.name == "showTerminalAlert" }
        assertThat(shown).isEqualTo(AlertRateLimiter.DEFAULT_BURST)
    }

    private fun bridge(host: Host): TerminalBridge {
        val bridge = mock(TerminalBridge::class.java)
        `when`(bridge.host).thenReturn(host)
        `when`(bridge.notificationSessionId).thenReturn("session-${host.id}")
        return bridge
    }
}
