/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import org.assertj.core.api.Assertions.assertThat
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.data.groups.HostGroup
import org.connectbot.shelldon.session.SessionOrigins
import org.junit.Test
import java.util.UUID

class AlertResolverTest {
    private fun id(n: Long) = UUID(0, n)

    private fun group(n: Long, parent: Long? = null) = HostGroup(id = id(n), parentId = parent?.let { id(it) }, name = "g$n")

    private fun groups(vararg g: HostGroup) = g.associateBy { it.id }

    private val host = Host(id = id(100), nickname = "h", hostname = "h.lan", groupId = id(3))

    private val tree = groups(group(1), group(2, parent = 1), group(3, parent = 2))

    private fun choices(vararg pairs: Pair<String, AlertChoice>) = mapOf(*pairs)

    @Test
    fun anExtraSessionKeepsItsHostsOwnChoice() {
        val extra = host.copy(id = UUID.randomUUID(), isTemporary = true)
        SessionOrigins.link(extra.id, host.id)

        val resolved = AlertResolver.resolve(extra, tree, choices(AlertSettings.hostKey(host.id) to AlertChoice.ON))

        assertThat(resolved).isEqualTo(ResolvedAlerts(true, AlertOrigin.HOST))
    }

    @Test
    fun nothingSetMeansOff() {
        val r = AlertResolver.resolve(host, tree, emptyMap())
        assertThat(r.enabled).isFalse()
        assertThat(r.origin).isEqualTo(AlertOrigin.DEFAULT)
    }

    @Test
    fun theHostsOwnChoiceBeatsEveryGroup() {
        val on = choices(AlertSettings.hostKey(host.id) to AlertChoice.ON, AlertSettings.groupKey(id(3)) to AlertChoice.OFF)
        assertThat(AlertResolver.resolve(host, tree, on).enabled).isTrue()
        assertThat(AlertResolver.resolve(host, tree, on).origin).isEqualTo(AlertOrigin.HOST)

        val off = choices(AlertSettings.hostKey(host.id) to AlertChoice.OFF, AlertSettings.groupKey(id(3)) to AlertChoice.ON)
        assertThat(AlertResolver.resolve(host, tree, off).enabled).isFalse()
    }

    @Test
    fun theNearestFolderWithAChoiceDecides() {
        val c = choices(AlertSettings.groupKey(id(1)) to AlertChoice.ON, AlertSettings.groupKey(id(2)) to AlertChoice.OFF)
        val r = AlertResolver.resolve(host, tree, c)
        assertThat(r.enabled).isFalse()
        assertThat(r.origin).isEqualTo(AlertOrigin.GROUP)
        assertThat(r.groupId).isEqualTo(id(2))
    }

    @Test
    fun aFolderFurtherUpCanTurnItOn() {
        val c = choices(AlertSettings.groupKey(id(1)) to AlertChoice.ON)
        val r = AlertResolver.resolve(host, tree, c)
        assertThat(r.enabled).isTrue()
        assertThat(r.groupId).isEqualTo(id(1))
    }

    @Test
    fun aHostWithoutAFolderOnlyHasItself() {
        val loose = host.copy(groupId = null)
        val c = choices(AlertSettings.groupKey(id(1)) to AlertChoice.ON)
        assertThat(AlertResolver.resolve(loose, tree, c).enabled).isFalse()
    }

    @Test
    fun aLoopInTheFoldersStopsInsteadOfHanging() {
        val loop = groups(group(1, parent = 2), group(2, parent = 1))
        val r = AlertResolver.resolve(host.copy(groupId = id(1)), loop, emptyMap())
        assertThat(r.enabled).isFalse()
        assertThat(r.origin).isEqualTo(AlertOrigin.DEFAULT)
    }

    @Test
    fun aMissingFolderEndsTheSearch() {
        val r = AlertResolver.resolve(host, emptyMap(), choices(AlertSettings.groupKey(id(1)) to AlertChoice.ON))
        assertThat(r.enabled).isFalse()
    }
}
