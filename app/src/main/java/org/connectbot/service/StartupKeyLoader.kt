/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025-2026 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.connectbot.service

import org.connectbot.data.entity.Pubkey
import java.security.KeyPair

/**
 * Outcome of attempting to load a key marked as "unlock at startup" without user interaction.
 */
sealed class StartupKeyLoadOutcome {
    data class Loaded(val pubkey: Pubkey, val pair: KeyPair) : StartupKeyLoadOutcome()
    data class NeedsPassphrase(val pubkey: Pubkey) : StartupKeyLoadOutcome()
    data class Failed(val pubkey: Pubkey, val reason: String) : StartupKeyLoadOutcome()
}

/**
 * Classify a startup key into whether it can be loaded silently, needs a passphrase prompt,
 * or has failed to load for other reasons. Extracted from TerminalManager so it can be unit
 * tested without the Android service lifecycle.
 *
 * Encrypted keys are never attempted with a null password; the caller is expected to surface
 * a prompt via the returned [StartupKeyLoadOutcome.NeedsPassphrase] outcome.
 */
fun classifyStartupKey(
    pubkey: Pubkey,
    convert: (Pubkey, String?) -> KeyPair?,
): StartupKeyLoadOutcome {
    // A key read while the vault is locked comes back without its private key. Asking for a
    // passphrase then can never work, so report what is really wrong.
    if (pubkey.privateKey == null) {
        return StartupKeyLoadOutcome.Failed(pubkey, KEY_LOCKED_REASON)
    }
    if (pubkey.encrypted) {
        return StartupKeyLoadOutcome.NeedsPassphrase(pubkey)
    }
    return try {
        val pair = convert(pubkey, null)
        if (pair == null) {
            StartupKeyLoadOutcome.Failed(pubkey, "Failed to convert key to KeyPair")
        } else {
            StartupKeyLoadOutcome.Loaded(pubkey, pair)
        }
    } catch (e: Exception) {
        StartupKeyLoadOutcome.Failed(pubkey, e.message ?: "Unknown error loading key")
    }
}

internal const val KEY_LOCKED_REASON = "the key is locked; unlock the vault first"

/** Result of trying a passphrase on a startup key that is waiting for one. */
sealed class StartupKeyUnlockOutcome {
    data class Unlocked(val pubkey: Pubkey, val pair: KeyPair) : StartupKeyUnlockOutcome()

    /** The key was opened from storage but the passphrase did not decrypt it. */
    data object WrongPassphrase : StartupKeyUnlockOutcome()

    /** The stored key could not be opened at all (vault locked, or the key is gone). */
    data object KeyUnavailable : StartupKeyUnlockOutcome()
}

/**
 * Try [passphrase] on [stored], the key as it is stored and opened right now. The copy that was
 * queued at startup is not used: it may predate the vault unlock and then has no private key, which
 * would otherwise be reported as a wrong passphrase.
 */
fun unlockStartupKey(
    stored: Pubkey?,
    passphrase: String,
    convert: (Pubkey, String?) -> KeyPair?,
): StartupKeyUnlockOutcome {
    if (stored == null || stored.privateKey == null) {
        return StartupKeyUnlockOutcome.KeyUnavailable
    }
    val pair = try {
        convert(stored, passphrase)
    } catch (_: Exception) {
        null
    }
    return if (pair == null) {
        StartupKeyUnlockOutcome.WrongPassphrase
    } else {
        StartupKeyUnlockOutcome.Unlocked(stored, pair)
    }
}
