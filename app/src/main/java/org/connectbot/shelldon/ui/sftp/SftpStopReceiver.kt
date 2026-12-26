/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.sftp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * The Stop button of the transfer notification. Not exported in the manifest, so only this app and the
 * system, which sends the button's intent on its behalf, can reach it. It can only stop transfers.
 */
class SftpStopReceiver : BroadcastReceiver() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Transfers {
        fun transferCenter(): SftpTransferCenter
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        EntryPointAccessors.fromApplication(context.applicationContext, Transfers::class.java).transferCenter().stopAll()
    }

    companion object {
        const val ACTION_STOP = "org.connectbot.shelldon.sftp.STOP_TRANSFERS"
    }
}
