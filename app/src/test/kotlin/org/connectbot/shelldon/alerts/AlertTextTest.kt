/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTextTest {
    private fun compose(body: String, title: String? = null) = AlertText.compose(TerminalAlert(title, body))

    @Test
    fun plainTextPassesThrough() {
        assertEquals("Build finished", compose("Build finished"))
    }

    @Test
    fun titleAndBodyAreJoined() {
        assertEquals("Claude Code: Needs your permission", compose("Needs your permission", title = "Claude Code"))
    }

    @Test
    fun aTitleWithoutABodyIsStillShown() {
        assertEquals("Only a title", compose("", title = "Only a title"))
    }

    @Test
    fun controlCharactersAndLineBreaksBecomeSpaces() {
        assertEquals("one two three", compose("one\ntwo\r\n\tthree"))
        assertEquals("a b", compose("a\u0000\u001bb"))
    }

    @Test
    fun invisibleAndDirectionControlsAreRemoved() {
        // Zero-width space, right-to-left override, left-to-right isolate, zero-width joiner.
        assertEquals("abcd", compose("a\u200Bb\u202Ec\u2066\u200Dd"))
    }

    @Test
    fun privateUseAndLoneSurrogatesAreRemoved() {
        assertEquals("ab", compose("a\uE000b\uD800"))
    }

    @Test
    fun emojiAreKept() {
        assertEquals("Done \uD83C\uDF89", compose("Done \uD83C\uDF89"))
    }

    @Test
    fun linksAreReplaced() {
        assertEquals("Open [link] now", compose("Open https://evil.example/login?x=1 now"))
        assertEquals("[link] and [link]", compose("ssh://host/path and www.example.com/x"))
        assertEquals("Mail [link]", compose("Mail mailto:me@example.com"))
    }

    @Test
    fun aLinkSplitByInvisibleCharactersIsStillReplaced() {
        assertEquals("[link]", compose("ht\u200Btps://evil.example"))
    }

    @Test
    fun whitespaceCollapses() {
        assertEquals("a b c", compose("  a    b \t c  "))
    }

    @Test
    fun nothingReadableIsNull() {
        assertNull(compose(""))
        assertNull(compose(" \n\t \u200B "))
        assertNull(AlertText.compose(TerminalAlert(null, "\u001b\u0007")))
    }

    @Test
    fun longTextIsCutWithAnEllipsis() {
        val text = compose("x".repeat(500))!!
        assertEquals(AlertText.MAX_LENGTH, text.codePointCount(0, text.length))
        assertTrue(text.endsWith("\u2026"))
    }

    @Test
    fun textAtTheLimitIsNotCut() {
        val exact = "y".repeat(AlertText.MAX_LENGTH)
        assertEquals(exact, compose(exact))
    }

    @Test
    fun cuttingNeverSplitsASurrogatePair() {
        val party = "\uD83C\uDF89"
        val text = compose(party.repeat(AlertText.MAX_LENGTH + 20))!!
        assertEquals(party.repeat(AlertText.MAX_LENGTH - 1) + "\u2026", text)
    }
}
