/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import org.connectbot.data.entity.Host
import org.connectbot.shelldon.data.groups.GroupSnapshot
import org.connectbot.shelldon.data.groups.ShelldonGroupRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether an alert a session printed becomes a notification, and with which text. Three
 * things must all hold: alerts are on for the host (its own choice or its folder's, see
 * [AlertResolver]), something readable is left after [AlertText] has cleaned the text, and the
 * session is not over its limit ([AlertRateLimiter]).
 */
@Singleton
class TerminalAlertCenter internal constructor(
    private val settings: AlertSettings,
    private val snapshot: suspend () -> GroupSnapshot,
    private val limiter: AlertRateLimiter,
) {
    @Inject
    constructor(settings: AlertSettings, groups: ShelldonGroupRepository) :
        this(settings, groups::snapshot, AlertRateLimiter())

    /** The text to show for [alert] from [host]'s session [sessionId], or null to show nothing. */
    suspend fun admit(host: Host, sessionId: String, alert: TerminalAlert): String? {
        val choices = settings.choices.value
        // Most hosts have nothing set anywhere: answer without reading the folders.
        if (choices.isEmpty()) return null
        val groups = if (host.groupId != null) snapshot().groupsById else emptyMap()
        if (!AlertResolver.resolve(host, groups, choices).enabled) return null
        val text = AlertText.compose(alert) ?: return null
        return if (limiter.tryAcquire(sessionId)) text else null
    }

    /** A session that has ended no longer needs its limit remembered. */
    fun sessionEnded(sessionId: String) = limiter.forget(sessionId)
}
