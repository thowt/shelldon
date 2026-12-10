/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

/**
 * How much mouse input the program in the terminal has asked for with DECSET. Programs such as
 * tmux, herdr, vim and less turn this on so they can handle clicks and scrolling themselves.
 */
enum class MouseTracking {
    /** The program wants no mouse reports; gestures stay local (scrollback, selection). */
    NONE,

    /** DECSET 1000: button press and release. */
    CLICK,

    /** DECSET 1002: as [CLICK], plus motion while a button is held. */
    DRAG,

    /** DECSET 1003: as [CLICK], plus all motion. */
    MOVE,
}

/** How the program wants the reports written (xterm "ctlseqs", mouse tracking). */
enum class MouseEncoding {
    /** The original `ESC [ M` form: one byte per value, so no cell beyond 223. */
    X10,

    /** DECSET 1005. Not sent by this app; gestures stay local while it is on. */
    UTF8,

    /** DECSET 1015 (urxvt). Not sent by this app; gestures stay local while it is on. */
    URXVT,

    /** DECSET 1006: `ESC [ < b ; x ; y M` or `m`. No size limit; what tmux asks for. */
    SGR,
}

/** What the program running in the terminal currently expects. */
data class MouseMode(
    val tracking: MouseTracking = MouseTracking.NONE,
    val encoding: MouseEncoding = MouseEncoding.X10,
) {
    /**
     * Whether this app can answer the program. When it cannot (an encoding it does not write),
     * it leaves the gesture to the terminal rather than send bytes the program would misread.
     */
    val canReport: Boolean
        get() = tracking != MouseTracking.NONE &&
            (encoding == MouseEncoding.X10 || encoding == MouseEncoding.SGR)

    companion object {
        val OFF = MouseMode()
    }
}
