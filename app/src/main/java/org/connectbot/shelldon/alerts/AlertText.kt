/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.alerts

/**
 * Turns the text of a [TerminalAlert] into something safe to put in a notification. Anything a remote
 * machine prints can end up here, so the notification gets a short plain line and nothing else:
 *
 *  - control characters are dropped, and line breaks and tabs become spaces;
 *  - invisible and direction-changing characters (zero-width, left-to-right and right-to-left marks,
 *    overrides and isolates) are dropped, so text cannot be made to read differently from how it is
 *    stored, and so are unassigned, private-use and unpaired surrogate characters;
 *  - web addresses and e-mail links are replaced by `[link]`, so a notification never carries one to tap;
 *  - runs of spaces collapse to one, and the result is cut to [MAX_LENGTH] characters with an ellipsis.
 */
object AlertText {
    /** Longest notification text, in characters. A phone shows about two lines of it. */
    const val MAX_LENGTH = 160

    private val LINK = Regex("(?i)\\b(?:[a-z][a-z0-9+.-]*://|www\\.|mailto:)\\S+")
    private val WHITESPACE = Regex("\\s+")

    /** The one line to show for [alert], or null when nothing readable is left. */
    fun compose(alert: TerminalAlert): String? {
        val title = clean(alert.title.orEmpty())
        val body = clean(alert.body)
        val text = when {
            title.isNotEmpty() && body.isNotEmpty() -> "$title: $body"
            body.isNotEmpty() -> body
            else -> title
        }
        return cut(text).ifEmpty { null }
    }

    /** [raw] with everything described above removed, not yet cut to length. */
    internal fun clean(raw: String): String {
        val printable = StringBuilder(raw.length)
        var index = 0
        while (index < raw.length) {
            val codePoint = raw.codePointAt(index)
            index += Character.charCount(codePoint)
            when (Character.getType(codePoint).toByte()) {
                Character.CONTROL -> printable.append(' ')

                Character.FORMAT,
                Character.PRIVATE_USE,
                Character.SURROGATE,
                Character.UNASSIGNED,
                -> Unit

                Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> printable.append(' ')

                else -> printable.appendCodePoint(codePoint)
            }
        }
        return LINK.replace(printable, "[link]")
            .replace(WHITESPACE, " ")
            .trim()
    }

    private fun cut(text: String): String {
        if (text.codePointCount(0, text.length) <= MAX_LENGTH) return text
        val end = text.offsetByCodePoints(0, MAX_LENGTH - 1)
        return text.substring(0, end).trimEnd() + "\u2026"
    }
}
