/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.session

import org.connectbot.data.entity.Host
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Which saved host an extra session ("New session") belongs to.
 *
 * The extra session is a temporary copy of the host with an id of its own, so that it can be open next
 * to the first one. It is still that host: everything stored about the host (above all the server keys
 * it is checked against, then its saved password, alert choice and file transfers) is looked up under
 * the id noted here, never under the copy's.
 *
 * Sessions live as long as the app's process, and so does this.
 */
object SessionOrigins {
    private val savedHostBySession = ConcurrentHashMap<UUID, UUID>()

    /** Notes that the session [sessionId] is one more session of the saved host [savedHostId]. */
    fun link(sessionId: UUID, savedHostId: UUID) {
        savedHostBySession[sessionId] = savedHostId
    }

    /** The host behind the session id [id]: the saved host of an extra session, else [id] itself. */
    fun savedHostId(id: UUID): UUID = savedHostBySession[id] ?: id

    fun isExtraSession(id: UUID): Boolean = savedHostBySession.containsKey(id)

    /** The ids of the extra sessions opened of the host [savedHostId]. */
    fun extraSessionsOf(savedHostId: UUID): List<UUID> = savedHostBySession.filterValues { it == savedHostId }.keys.toList()

    /**
     * [host] as the saved host it is a session of, so that what a connection learns is stored there.
     * Any other host, a quick connect included, comes back as it is.
     */
    fun savedHost(host: Host): Host = savedHostBySession[host.id]?.let { host.copy(id = it, isTemporary = false) } ?: host
}
