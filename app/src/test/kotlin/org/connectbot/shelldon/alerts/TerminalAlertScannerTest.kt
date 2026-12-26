/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalAlertScannerTest {
    private val esc = "\u001b"
    private val bel = "\u0007"
    private val st = "\u001b\\"

    /** Feeds [chunks] one after the other to a fresh scanner and returns what it reported. */
    private fun scan(vararg chunks: String): List<TerminalAlert> {
        val found = mutableListOf<TerminalAlert>()
        val scanner = TerminalAlertScanner { found += it }
        chunks.forEach { scanner.accept(it.toByteArray(Charsets.UTF_8)) }
        return found
    }

    private fun body(text: String) = TerminalAlert(title = null, body = text)

    // OSC 9

    @Test
    fun osc9EndedByBellIsAMessage() {
        assertEquals(listOf(body("Build finished")), scan("$esc]9;Build finished$bel"))
    }

    @Test
    fun osc9EndedByStringTerminatorIsAMessage() {
        assertEquals(listOf(body("Build finished")), scan("$esc]9;Build finished$st"))
    }

    @Test
    fun osc9ProgressAndOtherConEmuCommandsAreNotMessages() {
        assertTrue(scan("$esc]9;4;1;50$bel").isEmpty())
        assertTrue(scan("$esc]9;4;0$bel").isEmpty())
        assertTrue(scan("$esc]9;9;/home/user$bel").isEmpty())
        assertTrue(scan("$esc]9;12$bel").isEmpty())
    }

    @Test
    fun osc9TextThatStartsWithANumberIsStillAMessage() {
        assertEquals(listOf(body("123 tests failed")), scan("$esc]9;123 tests failed$bel"))
        assertEquals(listOf(body("5 jobs done")), scan("$esc]9;5 jobs done$bel"))
    }

    @Test
    fun emptyOsc9IsNothing() {
        assertTrue(scan("$esc]9;$bel").isEmpty())
        assertTrue(scan("$esc]9$bel").isEmpty())
    }

    // OSC 777

    @Test
    fun osc777NotifyHasATitleAndABody() {
        assertEquals(
            listOf(TerminalAlert(title = "Claude Code", body = "Needs your permission")),
            scan("$esc]777;notify;Claude Code;Needs your permission$bel"),
        )
    }

    @Test
    fun osc777BodyMayContainSemicolons() {
        assertEquals(
            listOf(TerminalAlert(title = "t", body = "a;b;c")),
            scan("$esc]777;notify;t;a;b;c$bel"),
        )
    }

    @Test
    fun osc777WithOnlyOneFieldIsABody() {
        assertEquals(listOf(body("just text")), scan("$esc]777;notify;just text$bel"))
    }

    @Test
    fun osc777OtherCommandsAreIgnored() {
        assertTrue(scan("$esc]777;preexec$bel").isEmpty())
        assertTrue(scan("$esc]777;precmd;x$bel").isEmpty())
    }

    // OSC 99 (kitty)

    @Test
    fun osc99PlainPayloadIsTheTitleAndShownAsTheMessage() {
        assertEquals(listOf(body("Hello")), scan("$esc]99;;Hello$st"))
    }

    @Test
    fun osc99ChunksAreJoinedUntilDone() {
        assertEquals(
            listOf(TerminalAlert(title = "Title", body = "Body")),
            scan("$esc]99;i=1:d=0;Title$st", "$esc]99;i=1:p=body;Body$st"),
        )
    }

    @Test
    fun osc99ChunksOfOnePartAreConcatenated() {
        assertEquals(
            listOf(body("Hello, world")),
            scan("$esc]99;i=7:d=0;Hello, $st", "$esc]99;i=7;world$st"),
        )
    }

    @Test
    fun osc99Base64PayloadIsDecodedAsUtf8() {
        // "Héllo" in UTF-8, base64.
        assertEquals(listOf(body("H\u00e9llo")), scan("$esc]99;e=1;SMOpbGxv$st"))
    }

    @Test
    fun osc99BadBase64IsDropped() {
        assertTrue(scan("$esc]99;e=1;!!!not base64!!!$st").isEmpty())
    }

    @Test
    fun osc99CriticalUrgencyMarksTheAlertUrgent() {
        assertEquals(
            listOf(TerminalAlert(title = null, body = "Waiting for you", urgent = true)),
            scan("$esc]99;u=2;Waiting for you$st"),
        )
        assertFalse(scan("$esc]99;u=1;Fine$st").single().urgent)
    }

    @Test
    fun osc99CloseQueryAndAliveAreIgnoredAndNeverAnswered() {
        assertTrue(scan("$esc]99;i=1:p=close;$st").isEmpty())
        assertTrue(scan("$esc]99;i=1:p=?;$st").isEmpty())
        assertTrue(scan("$esc]99;i=1:p=alive;$st").isEmpty())
        assertTrue(scan("$esc]99;p=icon;AAAA$st").isEmpty())
    }

    @Test
    fun osc99ANewIdDropsAHalfFinishedNotification() {
        assertEquals(
            listOf(body("second")),
            scan("$esc]99;i=1:d=0;first$st", "$esc]99;i=2;second$st"),
        )
    }

    @Test
    fun osc99WithNothingInItIsNothing() {
        assertTrue(scan("$esc]99;;$st").isEmpty())
    }

    // Framing

    @Test
    fun aSequenceSplitAtEveryByteIsStillFound() {
        val found = mutableListOf<TerminalAlert>()
        val scanner = TerminalAlertScanner { found += it }
        "$esc]777;notify;Build;All green$st".toByteArray().forEach { scanner.accept(byteArrayOf(it)) }

        assertEquals(listOf(TerminalAlert(title = "Build", body = "All green")), found)
    }

    @Test
    fun textAroundASequenceDoesNotMatter() {
        assertEquals(
            listOf(body("done")),
            scan("ls -l\r\ntotal 4\r\n$esc[32mgreen$esc[0m $esc]9;done$bel prompt\$ "),
        )
    }

    @Test
    fun severalSequencesInOneChunkAreAllFound() {
        assertEquals(
            listOf(body("one"), body("two")),
            scan("$esc]9;one$bel...$esc]9;two$st"),
        )
    }

    @Test
    fun aNewSequenceEndsAnUnterminatedOne() {
        assertEquals(listOf(body("found")), scan("$esc]9;lost$esc]9;found$bel"))
    }

    @Test
    fun cancelAbortsTheSequenceInProgress() {
        assertEquals(listOf(body("ok")), scan("$esc]9;abc\u0018 $esc]9;ok$bel"))
        assertEquals(listOf(body("ok")), scan("$esc]9;abc\u001a $esc]9;ok$bel"))
    }

    @Test
    fun aPlainBellIsNotAnAlertHere() {
        assertTrue(scan("hello$bel").isEmpty())
    }

    @Test
    fun anOverlongSequenceIsDroppedWholeAndTheNextOneStillWorks() {
        val long = "x".repeat(TerminalAlertScanner.MAX_STRING_BYTES + 10)
        assertEquals(listOf(body("after")), scan("$esc]9;$long$bel$esc]9;after$bel"))
    }

    @Test
    fun resetForgetsAHalfReceivedSequence() {
        val found = mutableListOf<TerminalAlert>()
        val scanner = TerminalAlertScanner { found += it }
        scanner.accept("$esc]9;half".toByteArray())
        scanner.reset()
        scanner.accept("rest$bel".toByteArray())

        assertTrue(found.isEmpty())
    }

    @Test
    fun invalidUtf8DoesNotBreakAnything() {
        val found = mutableListOf<TerminalAlert>()
        val scanner = TerminalAlertScanner { found += it }
        scanner.accept(byteArrayOf(0x1B, ']'.code.toByte(), '9'.code.toByte(), ';'.code.toByte(), 0xFF.toByte(), 0xC3.toByte(), 0x07))

        assertEquals(1, found.size)
    }

    // Other strings

    @Test
    fun otherDeviceControlStringsAreSkippedWithTheirContent() {
        // Sixel data ends only at ST, and an OSC-looking part inside it (no ESC) is not an alert.
        assertEquals(
            listOf(body("real")),
            scan("${esc}Pq#0;2;0;0;0]9;fake$bel$st$esc]9;real$bel"),
        )
    }

    @Test
    fun applicationCommandStringsAreSkipped() {
        assertEquals(
            listOf(body("real")),
            scan("${esc}_Ga=T,f=100;AAAA$st$esc]9;real$bel"),
        )
    }

    // tmux passthrough

    @Test
    fun tmuxPassthroughIsUnwrapped() {
        assertEquals(
            listOf(body("from tmux")),
            scan("${esc}Ptmux;$esc$esc]9;from tmux$bel$st"),
        )
    }

    @Test
    fun tmuxPassthroughWithAStringTerminatorInside() {
        assertEquals(
            listOf(TerminalAlert(title = "t", body = "b")),
            scan("${esc}Ptmux;$esc$esc]777;notify;t;b$esc$esc\\$st"),
        )
    }

    @Test
    fun tmuxPassthroughSplitAtEveryByte() {
        val found = mutableListOf<TerminalAlert>()
        val scanner = TerminalAlertScanner { found += it }
        "${esc}Ptmux;$esc$esc]9;split$bel$st".toByteArray().forEach { scanner.accept(byteArrayOf(it)) }

        assertEquals(listOf(body("split")), found)
    }

    @Test
    fun anUnwrappedSequenceInsideTmuxOutputStillWorksAfterwards() {
        assertEquals(
            listOf(body("one"), body("two")),
            scan("${esc}Ptmux;$esc$esc]9;one$bel$st$esc]9;two$bel"),
        )
    }

    @Test
    fun tmuxPassthroughOfAnIncompleteSequenceIsDropped() {
        assertEquals(
            listOf(body("later")),
            scan("${esc}Ptmux;$esc$esc]9;never ends$st$esc]9;later$bel"),
        )
    }

    @Test
    fun aDeviceControlStringThatOnlyLooksLikeTmuxIsSkipped() {
        assertEquals(
            listOf(body("real")),
            scan("${esc}Ptmus;]9;fake$bel$st$esc]9;real$bel"),
        )
    }
}
