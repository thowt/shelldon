/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.connectbot.R
import org.connectbot.data.entity.Host
import org.connectbot.di.CoroutineDispatchers
import org.connectbot.service.ConnectionNotifier
import org.connectbot.service.DisconnectReason
import org.connectbot.service.NotificationSession
import org.connectbot.service.NotificationTestService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** The notification a session gets when it asks for one (OSC 9, 777, 99) and the host allows it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ConnectionNotifierAlertTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var notifier: ConnectionNotifier
    private lateinit var service: NotificationTestService
    private lateinit var manager: NotificationManager
    private val first = NotificationSession("session-1", Host(id = UUID(0, 1), nickname = "production"), connected = true)
    private val second = NotificationSession("session-2", Host(id = UUID(0, 2), nickname = "staging"), connected = true)

    @Before
    fun setUp() {
        service = Robolectric.buildService(NotificationTestService::class.java).create().get()
        manager = service.getSystemService(NotificationManager::class.java)
        notifier = ConnectionNotifier(CoroutineDispatchers(dispatcher, dispatcher, dispatcher))
    }

    private fun summary(): Notification = manager.activeNotifications.single { it.id == ConnectionNotifier.ONLINE_NOTIFICATION }.notification

    private fun posted(id: String): Notification = manager.activeNotifications.single { it.tag == id }.notification

    private fun text(notification: Notification): String = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun title(notification: Notification): String = notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    @Test
    fun theTitleIsTheHostAndTheBodyIsTheCleanedText() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "Build finished", urgent = false)
        advanceUntilIdle()

        assertEquals("production", title(posted(first.id)))
        assertEquals("Build finished", text(posted(first.id)))
        assertEquals("1 session connected · 1 needs attention", title(summary()))
        assertEquals(Notification.VISIBILITY_PRIVATE, posted(first.id).visibility)
    }

    @Test
    fun theLockScreenVersionShowsNeitherTheTextNorTheHost() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "rm -rf finished", urgent = true)
        advanceUntilIdle()

        val public = posted(first.id).publicVersion
        assertFalse(public.extras.toString().contains("rm -rf"))
        assertFalse(public.extras.toString().contains("production"))
    }

    @Test
    fun anAlertOnlyOffersMarkSeen() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "done", urgent = false)
        advanceUntilIdle()

        val actions = posted(first.id).actions.map { it.title.toString() }
        assertEquals(listOf(service.getString(R.string.notification_mark_seen)), actions)
    }

    @Test
    fun urgentAlertsPopUpTheRestDoNotAndBothFollowThePhone() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first, second))
        notifier.showTerminalAlert(service, first, "Waiting for you", urgent = true)
        notifier.showTerminalAlert(service, second, "Finished", urgent = false)
        advanceUntilIdle()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals(ConnectionNotifier.ALERT_INPUT_CHANNEL, posted(first.id).channelId)
            assertEquals(ConnectionNotifier.ALERT_MESSAGE_CHANNEL, posted(second.id).channelId)
            val input = manager.getNotificationChannel(ConnectionNotifier.ALERT_INPUT_CHANNEL)
            val message = manager.getNotificationChannel(ConnectionNotifier.ALERT_MESSAGE_CHANNEL)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, input.importance)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, message.importance)
            listOf(input, message).forEach {
                assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, it.sound)
                assertTrue(it.shouldVibrate())
            }
        }
    }

    @Test
    fun theSilentChannelsOfEarlierBuildsAreRemoved() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val earlier = listOf(ConnectionNotifier.SILENT_ALERT_INPUT_CHANNEL, ConnectionNotifier.SILENT_ALERT_MESSAGE_CHANNEL)
            earlier.forEach {
                manager.createNotificationChannel(NotificationChannel(it, "old", NotificationManager.IMPORTANCE_DEFAULT))
            }

            ConnectionNotifier.createNotificationChannels(service)

            earlier.forEach { assertNull(manager.getNotificationChannel(it)) }
        }
    }

    @Test
    @Config(sdk = [24])
    fun preChannelAndroidUsesTheSamePriorities() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first, second))
        notifier.showTerminalAlert(service, first, "Waiting for you", urgent = true)
        notifier.showTerminalAlert(service, second, "Finished", urgent = false)
        advanceUntilIdle()

        assertEquals(NotificationCompat.PRIORITY_HIGH, posted(first.id).priority)
        assertEquals(NotificationCompat.PRIORITY_DEFAULT, posted(second.id).priority)
        val phoneDefaults = Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE
        listOf(first, second).forEach { assertEquals(phoneDefaults, posted(it.id).defaults and phoneDefaults) }
    }

    @Test
    fun aSessionThatIsNotConnectedGetsNoAlert() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first.copy(connected = false)))
        notifier.showTerminalAlert(service, first.copy(connected = false), "late", urgent = false)
        notifier.showTerminalAlert(service, second, "unknown session", urgent = false)
        advanceUntilIdle()

        assertTrue(manager.activeNotifications.none { it.tag == first.id || it.tag == second.id })
    }

    @Test
    fun aBellDoesNotReplaceAnAlertButAnAlertReplacesABell() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "Needs your permission", urgent = true)
        notifier.showActivityNotification(service, first)
        advanceUntilIdle()
        assertEquals("Needs your permission", text(posted(first.id)))

        notifier.handleAction(service, ConnectionNotifier.ACTION_SEEN, first.id)
        notifier.showActivityNotification(service, first)
        advanceUntilIdle()
        assertEquals("Terminal bell", text(posted(first.id)))

        notifier.showTerminalAlert(service, first, "Now it is an alert", urgent = false)
        advanceUntilIdle()
        assertEquals("Now it is an alert", text(posted(first.id)))
    }

    @Test
    fun muteBellsDoesNotSilenceAlerts() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showActivityNotification(service, first)
        notifier.handleAction(service, ConnectionNotifier.ACTION_MUTE, first.id)
        notifier.showTerminalAlert(service, first, "still shown", urgent = false)
        advanceUntilIdle()

        assertEquals("still shown", text(posted(first.id)))
    }

    @Test
    fun aNewerAlertReplacesTheOlderOneForTheSameSession() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "one", urgent = false)
        notifier.showTerminalAlert(service, first, "two", urgent = false)
        advanceUntilIdle()

        assertEquals(1, manager.activeNotifications.count { it.tag == first.id })
        assertEquals("two", text(posted(first.id)))
    }

    @Test
    fun anEndedSessionLosesItsAlertToTheConnectionNotice() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "Waiting for you", urgent = true)
        notifier.sessionEnded(
            service,
            first.copy(connected = false),
            DisconnectReason.NETWORK_LOST,
            alert = true,
        )
        advanceUntilIdle()

        assertTrue(text(posted(first.id)) != "Waiting for you")
    }

    @Test
    fun alertsSurviveANewNotifierAndKeepTheirChannel() = runTest(dispatcher) {
        notifier.updateSessions(service, listOf(first))
        notifier.showTerminalAlert(service, first, "Waiting for you", urgent = true)
        advanceUntilIdle()

        val afterRestart = ConnectionNotifier(CoroutineDispatchers(dispatcher, dispatcher, dispatcher))
        afterRestart.updateSessions(service, listOf(first))
        advanceUntilIdle()

        assertEquals("1 session connected · 1 needs attention", title(summary()))
        assertEquals("Waiting for you", text(posted(first.id)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals(ConnectionNotifier.ALERT_INPUT_CHANNEL, posted(first.id).channelId)
        }

        afterRestart.handleAction(service, ConnectionNotifier.ACTION_SEEN_ALL, "")
        advanceUntilIdle()
        assertTrue(manager.activeNotifications.none { it.tag == first.id })
    }
}
