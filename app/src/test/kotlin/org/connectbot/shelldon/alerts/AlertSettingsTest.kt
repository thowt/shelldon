/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class AlertSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val host = UUID(0, 1)
    private val group = UUID(0, 2)

    @Before
    fun clean() {
        context.getSharedPreferences("shelldon_terminal_alerts", Context.MODE_PRIVATE).edit { clear() }
    }

    @Test
    fun everythingInheritsAtFirst() {
        val settings = AlertSettings(context)
        assertThat(settings.host(host)).isEqualTo(AlertChoice.INHERIT)
        assertThat(settings.group(group)).isEqualTo(AlertChoice.INHERIT)
        assertThat(settings.choices.value).isEmpty()
    }

    @Test
    fun choicesAreSavedAndShownInTheFlow() {
        val settings = AlertSettings(context)
        settings.setHost(host, AlertChoice.ON)
        settings.setGroup(group, AlertChoice.OFF)

        assertThat(settings.host(host)).isEqualTo(AlertChoice.ON)
        assertThat(settings.group(group)).isEqualTo(AlertChoice.OFF)
        assertThat(settings.choices.value).containsExactlyInAnyOrderEntriesOf(
            mapOf(AlertSettings.hostKey(host) to AlertChoice.ON, AlertSettings.groupKey(group) to AlertChoice.OFF),
        )
    }

    @Test
    fun choicesSurviveANewInstance() {
        AlertSettings(context).setHost(host, AlertChoice.ON)
        assertThat(AlertSettings(context).host(host)).isEqualTo(AlertChoice.ON)
    }

    @Test
    fun inheritRemovesTheEntry() {
        val settings = AlertSettings(context)
        settings.setHost(host, AlertChoice.ON)
        settings.setHost(host, AlertChoice.INHERIT)

        assertThat(settings.choices.value).isEmpty()
        assertThat(context.getSharedPreferences("shelldon_terminal_alerts", Context.MODE_PRIVATE).all).isEmpty()
    }

    @Test
    fun unknownKeysAndValuesAreIgnored() {
        context.getSharedPreferences("shelldon_terminal_alerts", Context.MODE_PRIVATE).edit {
            putString("host.${UUID(0, 5)}", "MAYBE")
            putString("other.${UUID(0, 6)}", "ON")
            putBoolean("host.${UUID(0, 7)}", true)
        }

        assertThat(AlertSettings(context).choices.value).isEmpty()
    }
}
