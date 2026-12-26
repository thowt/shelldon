/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

import kotlin.io.encoding.Base64

/**
 * One notification a program asked the terminal to show. The text is whatever the remote side sent:
 * it is untrusted, and [AlertText] cleans it before anything is displayed.
 *
 * @property title The remote's own title, if it sent one. It is never used as the notification title
 *   (that is always the host's nickname, which the remote cannot choose); it is only part of the text.
 * @property body The message.
 * @property urgent The program marked it critical (kitty `u=2`): it is waiting for you.
 */
data class TerminalAlert(
    val title: String?,
    val body: String,
    val urgent: Boolean = false,
)

/**
 * Finds desktop-notification escape sequences in the bytes a session prints, by reading the same
 * stream the terminal emulator gets. The emulator library drops these sequences, so nothing reaches
 * the app any other way. Recognised, all ended by BEL or `ESC \`:
 *
 *  - `OSC 9 ; text` (iTerm2). Not the Windows Terminal and ConEmu commands that also use 9, which
 *    start with a number and a semicolon (`9;4;1;50` is a progress report, not a message).
 *  - `OSC 777 ; notify ; title ; body` (urxvt, VTE, Ghostty). Other 777 commands are ignored.
 *  - `OSC 99 ; metadata ; payload` (kitty): `p=title` and `p=body` payloads, chunks joined by `i=`
 *    and `d=0`, base64 text with `e=1`, urgency `u=2`. Queries, closing, buttons and icons are
 *    ignored, and nothing is ever answered, so a program cannot make the app write to the session.
 *  - The same sequences inside tmux's passthrough, `ESC P tmux ; ... ESC \` with every inner ESC
 *    doubled, which tmux forwards only when `allow-passthrough` is on.
 *
 * A bell (BEL on its own) is not handled here: the terminal already reports it. A sequence may be
 * split over any number of calls to [accept]. Anything longer than [MAX_STRING_BYTES] is dropped
 * whole, and a sequence is cancelled by CAN or SUB, as in a real terminal.
 *
 * [accept] is meant for the thread that feeds the emulator; [onAlert] runs on that thread.
 */
class TerminalAlertScanner private constructor(
    private val onAlert: (TerminalAlert) -> Unit,
    private val allowTmux: Boolean,
) {
    constructor(onAlert: (TerminalAlert) -> Unit) : this(onAlert, allowTmux = true)

    private enum class Parse { GROUND, ESC, OSC, OSC_ESC, DCS_START, DCS_ESC, TMUX, TMUX_ESC, SKIP, SKIP_ESC }

    private var parse = Parse.GROUND
    private val buffer = ByteArray(MAX_STRING_BYTES)
    private var length = 0
    private var overflow = false

    /** The first bytes of a DCS string, until we know whether it is tmux's passthrough. */
    private var dcsPrefix = 0

    private val inner: TerminalAlertScanner? = if (allowTmux) TerminalAlertScanner(onAlert, allowTmux = false) else null

    /** A kitty notification that is still arriving in chunks (`d=0`). */
    private var pending: PendingKitty? = null

    private class PendingKitty(val id: String) {
        val title = StringBuilder()
        val body = StringBuilder()
        var urgent = false
    }

    /** Reads output bytes. Safe to call with partial sequences; the scanner keeps its place. */
    @Synchronized
    fun accept(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size - offset) {
        for (i in offset until offset + count) consume(bytes[i].toInt() and 0xFF)
    }

    /** Forgets everything: a new connection, or a session that has ended. */
    @Synchronized
    fun reset() {
        parse = Parse.GROUND
        length = 0
        overflow = false
        pending = null
        inner?.reset()
    }

    private fun consume(b: Int) {
        // CAN and SUB abort any sequence in progress, in every state.
        if (b == CAN || b == SUB) {
            abort()
            return
        }
        when (parse) {
            Parse.GROUND -> if (b == ESC) parse = Parse.ESC

            Parse.ESC -> escape(b)

            Parse.OSC -> when (b) {
                BEL -> finishOsc()
                ESC -> parse = Parse.OSC_ESC
                else -> store(b)
            }

            Parse.OSC_ESC -> if (b == BACKSLASH) {
                finishOsc()
            } else {
                // Any other byte after ESC ends the string unterminated and starts a new sequence.
                dropString()
                parse = Parse.ESC
                escape(b)
            }

            Parse.DCS_START -> dcsStart(b)

            Parse.DCS_ESC, Parse.SKIP_ESC -> if (b == BACKSLASH) {
                parse = Parse.GROUND
            } else if (b != ESC) {
                parse = Parse.ESC
                escape(b)
            }

            Parse.SKIP -> if (b == ESC) parse = Parse.SKIP_ESC

            Parse.TMUX -> if (b == ESC) parse = Parse.TMUX_ESC else inner?.consume(b)

            Parse.TMUX_ESC -> when (b) {
                // A doubled ESC is one ESC of the wrapped sequence.
                ESC -> {
                    inner?.consume(ESC)
                    parse = Parse.TMUX
                }

                BACKSLASH -> {
                    inner?.abort()
                    parse = Parse.GROUND
                }

                else -> {
                    inner?.abort()
                    parse = Parse.ESC
                    escape(b)
                }
            }
        }
    }

    private fun escape(b: Int) {
        when (b) {
            ESC -> Unit

            ']'.code -> {
                length = 0
                overflow = false
                parse = Parse.OSC
            }

            'P'.code -> {
                dcsPrefix = 0
                parse = if (allowTmux) Parse.DCS_START else Parse.SKIP
            }

            // APC, PM and SOS strings are skipped to their terminator, like the emulator does.
            '_'.code, '^'.code, 'X'.code -> parse = Parse.SKIP

            else -> parse = Parse.GROUND
        }
    }

    /** Compares the start of a DCS string with `tmux;`; if it matches, the rest is passthrough. */
    private fun dcsStart(b: Int) {
        if (b == ESC) {
            parse = Parse.DCS_ESC
            return
        }
        if (b != TMUX_PREFIX[dcsPrefix].code) {
            parse = Parse.SKIP
            return
        }
        dcsPrefix++
        if (dcsPrefix == TMUX_PREFIX.length) {
            inner?.reset()
            parse = Parse.TMUX
        }
    }

    private fun store(b: Int) {
        if (length < buffer.size) {
            buffer[length++] = b.toByte()
        } else {
            overflow = true
        }
    }

    private fun dropString() {
        length = 0
        overflow = false
    }

    private fun abort() {
        dropString()
        inner?.abort()
        parse = Parse.GROUND
    }

    private fun finishOsc() {
        parse = Parse.GROUND
        if (!overflow) dispatch(String(buffer, 0, length, Charsets.UTF_8))
        dropString()
    }

    private fun dispatch(text: String) {
        val semicolon = text.indexOf(';')
        val command = (if (semicolon < 0) text else text.substring(0, semicolon)).toIntOrNull() ?: return
        val rest = if (semicolon < 0) "" else text.substring(semicolon + 1)
        when (command) {
            9 -> osc9(rest)
            777 -> osc777(rest)
            99 -> osc99(rest)
        }
    }

    private fun osc9(text: String) {
        if (text.isEmpty() || CONEMU_COMMAND.containsMatchIn(text)) return
        onAlert(TerminalAlert(title = null, body = text))
    }

    private fun osc777(text: String) {
        if (!text.startsWith("notify;")) return
        val fields = text.removePrefix("notify;")
        val split = fields.indexOf(';')
        if (split < 0) {
            if (fields.isNotEmpty()) onAlert(TerminalAlert(title = null, body = fields))
            return
        }
        val title = fields.substring(0, split)
        val body = fields.substring(split + 1)
        if (title.isEmpty() && body.isEmpty()) return
        onAlert(TerminalAlert(title = title.ifEmpty { null }, body = body))
    }

    private fun osc99(text: String) {
        val split = text.indexOf(';')
        val metadata = if (split < 0) text else text.substring(0, split)
        val payload = if (split < 0) "" else text.substring(split + 1)
        val keys = HashMap<String, String>()
        for (pair in metadata.split(':')) {
            val eq = pair.indexOf('=')
            if (eq > 0) keys[pair.substring(0, eq)] = pair.substring(eq + 1)
        }
        val kind = keys["p"] ?: "title"
        // Closing, queries, icons and buttons need an answer or a picture; they are ignored.
        if (kind != "title" && kind != "body") return

        val content = if (keys["e"] == "1") {
            try {
                String(Base64.Default.decode(payload), Charsets.UTF_8)
            } catch (_: IllegalArgumentException) {
                return
            }
        } else {
            payload
        }

        val id = keys["i"].orEmpty()
        val current = pending?.takeIf { it.id == id } ?: PendingKitty(id)
        pending = current
        val target = if (kind == "title") current.title else current.body
        if (current.title.length + current.body.length + content.length > MAX_KITTY_CHARS) {
            pending = null
            return
        }
        target.append(content)
        if (keys["u"] == "2") current.urgent = true
        if (keys["d"] == "0") return

        pending = null
        val title = current.title.toString()
        val body = current.body.toString()
        when {
            title.isEmpty() && body.isEmpty() -> Unit
            body.isEmpty() -> onAlert(TerminalAlert(title = null, body = title, urgent = current.urgent))
            title.isEmpty() -> onAlert(TerminalAlert(title = null, body = body, urgent = current.urgent))
            else -> onAlert(TerminalAlert(title = title, body = body, urgent = current.urgent))
        }
    }

    companion object {
        /** Longest OSC string that is kept; a notification is a short line, and kitty chunks are 2 KiB. */
        const val MAX_STRING_BYTES = 4096

        private const val MAX_KITTY_CHARS = 4096
        private const val TMUX_PREFIX = "tmux;"

        private const val ESC = 0x1B
        private const val BEL = 0x07
        private const val CAN = 0x18
        private const val SUB = 0x1A
        private const val BACKSLASH = '\\'.code

        /** `9;4;1;50`, `9;9;/path` and the like: ConEmu and Windows Terminal commands, not text. */
        private val CONEMU_COMMAND = Regex("^\\d{1,2}(;|\$)")
    }
}
