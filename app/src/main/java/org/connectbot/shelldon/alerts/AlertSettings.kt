/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.data.groups.HostGroup
import org.connectbot.shelldon.session.SessionOrigins
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What a host or a folder says about terminal alerts. [INHERIT] defers to the folder around it. */
enum class AlertChoice { INHERIT, ON, OFF }

/** Which level decided. */
enum class AlertOrigin { HOST, GROUP, DEFAULT }

/**
 * The answer after inheritance. [groupId] is the folder that decided, when [origin] is
 * [AlertOrigin.GROUP]. With no host and no folder saying anything the answer is off: alerts are
 * opt-in, because what they show is text a remote machine chose.
 */
data class ResolvedAlerts(val enabled: Boolean, val origin: AlertOrigin, val groupId: UUID? = null)

/**
 * Which hosts and folders may raise notifications from the terminal (OSC 9, 777 and 99). It lives on
 * this device only: whether this phone buzzes for a host is not something to sync to another one.
 * Nothing is on until somebody turns it on.
 */
@Singleton
class AlertSettings @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(readAll())

    /** Every saved choice, by key. A host or folder that is not in it inherits. */
    val choices: StateFlow<Map<String, AlertChoice>> = state.asStateFlow()

    fun host(id: UUID): AlertChoice = state.value[hostKey(id)] ?: AlertChoice.INHERIT

    fun group(id: UUID): AlertChoice = state.value[groupKey(id)] ?: AlertChoice.INHERIT

    fun setHost(id: UUID, choice: AlertChoice) = set(hostKey(id), choice)

    fun setGroup(id: UUID, choice: AlertChoice) = set(groupKey(id), choice)

    @Synchronized
    private fun set(key: String, choice: AlertChoice) {
        prefs.edit {
            if (choice == AlertChoice.INHERIT) remove(key) else putString(key, choice.name)
        }
        state.value = readAll()
    }

    private fun readAll(): Map<String, AlertChoice> = prefs.all.mapNotNull { (key, value) ->
        val choice = (value as? String)?.let { name -> AlertChoice.entries.firstOrNull { it.name == name } }
        if (choice == null || choice == AlertChoice.INHERIT || !(key.startsWith(HOST_PREFIX) || key.startsWith(GROUP_PREFIX))) {
            null
        } else {
            key to choice
        }
    }.toMap()

    companion object {
        private const val FILE_NAME = "shelldon_terminal_alerts"
        private const val HOST_PREFIX = "host."
        private const val GROUP_PREFIX = "group."

        fun hostKey(id: UUID): String = HOST_PREFIX + id
        fun groupKey(id: UUID): String = GROUP_PREFIX + id
    }
}

/** Works out whether alerts are on for a host: its own choice, then the nearest folder that has one. */
object AlertResolver {
    /** Folders nest at most this deep (the group rules enforce 16); a loop in damaged data stops here. */
    private const val MAX_DEPTH = 32

    fun resolve(host: Host, groupsById: Map<UUID, HostGroup>, choices: Map<String, AlertChoice>): ResolvedAlerts {
        when (choices[AlertSettings.hostKey(SessionOrigins.savedHostId(host.id))]) {
            AlertChoice.ON -> return ResolvedAlerts(true, AlertOrigin.HOST)
            AlertChoice.OFF -> return ResolvedAlerts(false, AlertOrigin.HOST)
            else -> Unit
        }
        return inherited(host.groupId, groupsById, choices)
    }

    /**
     * What applies to something that inherits and sits in folder [startGroupId] (null: no folder):
     * the nearest folder from there upwards that has a choice, else off. Used for a host that
     * inherits, and for a folder, whose parent is where its own inheritance starts.
     */
    fun inherited(startGroupId: UUID?, groupsById: Map<UUID, HostGroup>, choices: Map<String, AlertChoice>): ResolvedAlerts {
        var groupId = startGroupId
        var steps = 0
        while (groupId != null && steps++ < MAX_DEPTH) {
            when (choices[AlertSettings.groupKey(groupId)]) {
                AlertChoice.ON -> return ResolvedAlerts(true, AlertOrigin.GROUP, groupId)
                AlertChoice.OFF -> return ResolvedAlerts(false, AlertOrigin.GROUP, groupId)
                else -> Unit
            }
            groupId = groupsById[groupId]?.parentId
        }
        return ResolvedAlerts(false, AlertOrigin.DEFAULT)
    }
}
