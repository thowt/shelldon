/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.tunnels

import org.connectbot.data.entity.PortForward
import org.connectbot.sshlib.Socks5Authenticator
import org.connectbot.util.HostConstants
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The user name and password a dynamic (`-D`) forward can ask its clients for (SOCKS5, RFC 1929).
 *
 * That a forward needs a login is written on the forward itself, in the destination column a dynamic
 * forward does not otherwise use. Every copy of the forward (duplicated host, export, restored
 * backup) therefore carries the requirement. The password is not in there: it is sealed by the vault
 * in the saved-password store, under the forward's id. A forward that needs a login and has no
 * readable password must not start; it never falls back to being open.
 *
 * What it protects: who may *use* the proxy. SOCKS5 sends the name and password unencrypted, so it
 * does not protect against someone who can read the network between the client and this phone.
 */
object SocksLogin {
    private const val MARK = "socks-login:"

    /** Shorter passwords are refused: the proxy cannot slow down a client that keeps guessing. */
    const val MIN_PASSWORD_LENGTH = 8

    /** RFC 1929 carries each of the two as at most 255 bytes. */
    private const val MAX_BYTES = 255

    private const val GENERATED_LENGTH = 20

    // No 0/O, 1/l/I: the password may have to be typed into another device by hand.
    private const val ALPHABET = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** The value of the destination column of a forward that asks for [user] and a password. */
    fun mark(user: String): String = MARK + user

    /** The user name the forward asks for, or null if it needs no login. */
    fun userOf(forward: PortForward): String? {
        if (forward.type != HostConstants.PORTFORWARD_DYNAMIC5) return null
        val stored = forward.destAddr ?: return null
        return if (stored.startsWith(MARK)) stored.substring(MARK.length) else null
    }

    fun isValidUser(user: String): Boolean = user.isNotBlank() && fits(user)

    fun isValidPassword(password: String): Boolean = password.length >= MIN_PASSWORD_LENGTH && fits(password)

    private fun fits(text: String): Boolean = text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES && text.none { it.isISOControl() }

    /** A random password, about 115 bits. */
    fun generatePassword(random: SecureRandom = SecureRandom()): String = buildString {
        repeat(GENERATED_LENGTH) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    /** Accepts exactly [user] and [password]. Both are always compared, in constant time. */
    fun authenticator(user: String, password: String): Socks5Authenticator {
        val wantedUser = digest(user)
        val wantedPassword = digest(password)
        return object : Socks5Authenticator {
            override fun authenticate(username: String, password: String): Boolean {
                val userMatches = MessageDigest.isEqual(digest(username), wantedUser)
                val passwordMatches = MessageDigest.isEqual(digest(password), wantedPassword)
                return userMatches and passwordMatches
            }
        }
    }

    private fun digest(text: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
}
