/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.tunnels

import org.connectbot.data.entity.PortForward
import org.connectbot.util.HostConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SocksLoginTest {
    private fun forward(type: String, destAddr: String?) = PortForward(hostId = UUID(0, 1), nickname = "proxy", type = type, sourcePort = 1080, destAddr = destAddr, destPort = 0)

    @Test
    fun onlyAMarkedDynamicForwardAsksForALogin() {
        assertEquals("alice", SocksLogin.userOf(forward(HostConstants.PORTFORWARD_DYNAMIC5, SocksLogin.mark("alice"))))
        assertNull(SocksLogin.userOf(forward(HostConstants.PORTFORWARD_DYNAMIC5, null)))
        // What older versions and imports left in the unused column.
        assertNull(SocksLogin.userOf(forward(HostConstants.PORTFORWARD_DYNAMIC5, "")))
        assertNull(SocksLogin.userOf(forward(HostConstants.PORTFORWARD_DYNAMIC5, "localhost")))
        // A local forward to a host with an odd name is a destination, never a login.
        assertNull(SocksLogin.userOf(forward(HostConstants.PORTFORWARD_LOCAL, SocksLogin.mark("alice"))))
    }

    @Test
    fun namesAndPasswordsHaveLimits() {
        assertTrue(SocksLogin.isValidUser("alice"))
        assertFalse(SocksLogin.isValidUser(""))
        assertFalse(SocksLogin.isValidUser("   "))
        assertFalse(SocksLogin.isValidUser("a\nb"))
        assertFalse(SocksLogin.isValidUser("a".repeat(256)))
        // 128 two-byte characters are 256 bytes.
        assertFalse(SocksLogin.isValidUser("é".repeat(128)))
        assertFalse(SocksLogin.isValidPassword("1234567"))
        assertTrue(SocksLogin.isValidPassword("12345678"))
        assertFalse(SocksLogin.isValidPassword("x".repeat(256)))
    }

    @Test
    fun onlyTheExactPairIsAccepted() {
        val check = SocksLogin.authenticator("alice", "correct horse")
        assertTrue(check.authenticate("alice", "correct horse"))
        assertFalse(check.authenticate("alice", "correct hors"))
        assertFalse(check.authenticate("alice", "correct horse "))
        assertFalse(check.authenticate("Alice", "correct horse"))
        assertFalse(check.authenticate("", ""))
    }

    @Test
    fun generatedPasswordsAreLongAndDifferent() {
        val first = SocksLogin.generatePassword()
        assertEquals(20, first.length)
        assertTrue(SocksLogin.isValidPassword(first))
        assertTrue(first.all { it.isLetterOrDigit() })
        assertFalse(first.any { it in "0O1lI" })
        assertNotEquals(first, SocksLogin.generatePassword())
    }
}
