/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.backup

import android.content.SharedPreferences
import androidx.core.content.edit
import org.connectbot.util.PreferenceConstants
import org.json.JSONObject

/**
 * The app settings that go into a backup.
 *
 * It is a list of what is kept, not of what is left out: a setting added later does not leak into
 * a file by accident. Left out on purpose:
 * - settings that decide how well the device protects secrets (app lock, keeping unlocked keys in
 *   memory, key backup), so that restoring an old file can never loosen them;
 * - state of this device: notification permission answers, the downloaded Mosh release, custom
 *   font files and the position of the floating input window.
 */
internal object BackupSettings {
    enum class Kind { BOOLEAN, STRING, FLOAT }

    /** The preference that holds the default terminal profile; its value is an id that gets remapped. */
    const val DEFAULT_PROFILE = "defaultProfileId"

    private const val MAX_STRING = 8192

    val kept: Map<String, Kind> = mapOf(
        PreferenceConstants.SCROLLBACK to Kind.STRING,
        PreferenceConstants.ROTATION to Kind.STRING,
        PreferenceConstants.FULLSCREEN to Kind.BOOLEAN,
        PreferenceConstants.TITLEBARHIDE to Kind.BOOLEAN,
        PreferenceConstants.PG_UPDN_GESTURE to Kind.BOOLEAN,
        PreferenceConstants.SWIPE_SESSIONS to Kind.BOOLEAN,
        PreferenceConstants.MOUSE_REPORTING to Kind.BOOLEAN,
        PreferenceConstants.KEYMODE to Kind.STRING,
        PreferenceConstants.KEY_ALWAYS_VISIBLE to Kind.BOOLEAN,
        PreferenceConstants.IME_SHORTCUT_INPUT_MODE to Kind.STRING,
        PreferenceConstants.CAMERA to Kind.STRING,
        PreferenceConstants.KEEP_ALIVE to Kind.BOOLEAN,
        PreferenceConstants.WIFI_LOCK to Kind.BOOLEAN,
        PreferenceConstants.BUMPY_ARROWS to Kind.BOOLEAN,
        PreferenceConstants.SORT_BY_COLOR to Kind.BOOLEAN,
        PreferenceConstants.BELL to Kind.BOOLEAN,
        PreferenceConstants.BELL_VOLUME to Kind.FLOAT,
        PreferenceConstants.BELL_VIBRATE to Kind.BOOLEAN,
        PreferenceConstants.BELL_NOTIFICATION to Kind.BOOLEAN,
        PreferenceConstants.CONNECTION_LOST_NOTIFICATION to Kind.BOOLEAN,
        PreferenceConstants.CONNECTION_ALERTS to Kind.BOOLEAN,
        PreferenceConstants.ZMODEM to Kind.BOOLEAN,
        PreferenceConstants.SHIFT_FKEYS to Kind.BOOLEAN,
        PreferenceConstants.CTRL_FKEYS to Kind.BOOLEAN,
        PreferenceConstants.VOLUME_FONT to Kind.BOOLEAN,
        PreferenceConstants.STICKY_MODIFIERS to Kind.STRING,
        PreferenceConstants.FONT_FAMILY to Kind.STRING,
        PreferenceConstants.THEME_MODE to Kind.STRING,
        "customTerminalTypes" to Kind.STRING,
    )

    /** The kept settings that are set on this device, as they are stored. */
    fun export(preferences: SharedPreferences): JSONObject {
        val out = JSONObject()
        val stored = preferences.all
        for ((key, kind) in kept) {
            when (val value = stored[key]) {
                is Boolean -> if (kind == Kind.BOOLEAN) out.put(key, value)
                is String -> if (kind == Kind.STRING) out.put(key, value)
                is Float -> if (kind == Kind.FLOAT) out.put(key, value.toDouble())
            }
        }
        return out
    }

    /**
     * Writes the kept settings found in [saved]. A key that is not on the list, or whose value has
     * the wrong type, is ignored.
     *
     * @return how many settings now have a different value than before
     */
    fun apply(preferences: SharedPreferences, saved: JSONObject?): Int {
        if (saved == null) return 0
        val before = preferences.all
        var changed = 0
        preferences.edit {
            for ((key, kind) in kept) {
                if (!saved.has(key)) continue
                val value = saved.opt(key)
                val differs: Boolean = when {
                    kind == Kind.BOOLEAN && value is Boolean -> {
                        putBoolean(key, value)
                        before[key] != value
                    }

                    kind == Kind.STRING && value is String && value.length <= MAX_STRING -> {
                        putString(key, value)
                        before[key] != value
                    }

                    kind == Kind.FLOAT && value is Number -> {
                        putFloat(key, value.toFloat())
                        before[key] != value.toFloat()
                    }

                    else -> false
                }
                if (differs) changed++
            }
        }
        return changed
    }
}
