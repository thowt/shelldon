/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.ui.hostlist

import org.connectbot.sshlib.ConnectionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionKeyExchangeTest {
    private fun info(kex: String) = ConnectionInfo(
        kexAlgorithm = kex,
        serverHostKeyAlgorithm = "ssh-ed25519",
        encryptionAlgorithmC2S = "aes256-gcm@openssh.com",
        encryptionAlgorithmS2C = "aes256-gcm@openssh.com",
        macAlgorithmC2S = null,
        macAlgorithmS2C = null,
    )

    @Test
    fun hybridMlKemExchangeIsPostQuantum() {
        assertEquals(SessionKeyExchange.POST_QUANTUM, sessionKeyExchange("ssh", info("mlkem768x25519-sha256")))
    }

    @Test
    fun hybridSntrupExchangeIsPostQuantum() {
        assertEquals(SessionKeyExchange.POST_QUANTUM, sessionKeyExchange("ssh", info("sntrup761x25519-sha512@openssh.com")))
    }

    @Test
    fun curveAndEcdhExchangesAreClassical() {
        assertEquals(SessionKeyExchange.CLASSICAL, sessionKeyExchange("ssh", info("curve25519-sha256")))
        assertEquals(SessionKeyExchange.CLASSICAL, sessionKeyExchange("ssh", info("ecdh-sha2-nistp256")))
    }

    @Test
    fun anExchangeNobodyKnowsIsClassicalNotPostQuantum() {
        // Never claim post-quantum for something that was not recognised.
        assertEquals(SessionKeyExchange.CLASSICAL, sessionKeyExchange("ssh", info("unknown-kex")))
    }

    @Test
    fun beforeTheHandshakeThereIsNothingToSay() {
        assertNull(sessionKeyExchange("ssh", null))
    }

    @Test
    fun onlySshSessionsGetAnAnswer() {
        // Mosh reports the SSH step that starts its server, which says nothing about the Mosh session.
        for (protocol in listOf("mosh", "telnet", "local")) {
            assertNull(protocol, sessionKeyExchange(protocol, info("mlkem768x25519-sha256")))
        }
    }
}
