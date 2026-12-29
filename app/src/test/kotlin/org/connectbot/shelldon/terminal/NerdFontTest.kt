/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.SystemFonts
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/** Real text layout (Robolectric's native graphics), so these check what the phone's font engine does. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NerdFontTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    // Powerline arrow and branch, a folder, a Material Design icon above U+FFFF, the Rust logo, Starship's prompt.
    private val icons = listOf("\uE0B0", "\uE0A0", "\uF07B", "\uDB80\uDEA2", "\uE7A8", "\u276F")

    private fun paint(typeface: Typeface) = Paint().apply {
        this.typeface = typeface
        textSize = 100f
    }

    @Test
    fun `the font asset is the released Nerd Fonts file`() {
        val bytes = context.assets.open(NerdFont.ASSET).use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        assertEquals("8fd8bf911e16ceb8ba8482c598898eaba29c28cc21142bc2d58dd5cf424e78d3", digest)
    }

    @Test
    fun `the default font has the icons the system font lacks`() {
        val builtIn = paint(NerdFont.builtIn(context))

        assertFalse(paint(Typeface.MONOSPACE).hasGlyph("\uE0B0"))
        icons.forEach { assertTrue("no glyph for $it", builtIn.hasGlyph(it)) }
    }

    @Test
    fun `the default font keeps the system monospace cell, and an icon fills one`() {
        val builtIn = paint(NerdFont.builtIn(context))
        val system = paint(Typeface.MONOSPACE)
        val cell = system.measureText("M")

        assertEquals(cell, builtIn.measureText("M"), 0.5f)
        assertEquals(system.fontMetrics.ascent, builtIn.fontMetrics.ascent, 1f)
        assertEquals(system.fontMetrics.descent, builtIn.fontMetrics.descent, 1f)
        icons.forEach { assertEquals("width of $it", cell, builtIn.measureText(it), 0.5f) }
    }

    @Test
    fun `the default font setting gives the built-in font`() {
        val builtIn = NerdFont.builtIn(context)

        assertSame(builtIn, NerdFont.terminalTypeface(context, null, builtIn))
        assertSame(builtIn, NerdFont.terminalTypeface(context, "SYSTEM_DEFAULT", Typeface.MONOSPACE))
    }

    @Test
    fun `an imported font gets the icons and keeps its own letters and line height`() {
        val builtInWidth = paint(NerdFont.builtIn(context)).measureText("M")
        // Any system font whose M is visibly not the monospace one, imported as a user would have it.
        val source = SystemFonts.getAvailableFonts()
            .mapNotNull { it.file }
            .sortedBy { it.name }
            .first {
                val candidate = paint(Typeface.createFromFile(it))
                candidate.hasGlyph("M") && abs(candidate.measureText("M") - builtInWidth) > 5f
            }
        val imported = File(File(context.filesDir, "fonts").apply { mkdirs() }, "mine.ttf")
        source.copyTo(imported, overwrite = true)
        val own = paint(Typeface.createFromFile(imported))

        val combined = paint(NerdFont.terminalTypeface(context, "local:mine.ttf", Typeface.createFromFile(imported)))

        assertFalse(own.hasGlyph("\uE0B0"))
        icons.forEach { assertTrue("no glyph for $it", combined.hasGlyph(it)) }
        assertEquals(own.measureText("M"), combined.measureText("M"), 0.5f)
        assertEquals(own.fontMetrics.ascent, combined.fontMetrics.ascent, 0.5f)
        assertEquals(own.fontMetrics.descent, combined.fontMetrics.descent, 0.5f)
    }
}
