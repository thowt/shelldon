/*
 * Shelldon SSH
 * Copyright 2026 the Shelldon SSH contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.connectbot.shelldon.terminal

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import org.connectbot.util.LocalFontProvider
import org.connectbot.util.TerminalTypefaceResult
import org.connectbot.util.rememberTerminalTypefaceResultFromStoredValue
import timber.log.Timber
import java.io.File

/**
 * The terminal's built-in font: Android's own monospace font (Droid Sans Mono) with the icons added by the
 * Nerd Fonts project, so that prompts and tools which use them (Starship, for one) look as they do on a
 * computer with a Nerd Font installed. The file is the released one, unchanged; its licences are in
 * `assets/fonts/LICENSES.txt`.
 */
object NerdFont {
    const val ASSET = "fonts/DroidSansMNerdFontMono-Regular.otf"

    @Volatile
    private var builtIn: Typeface? = null

    /** The default terminal font. The plain system monospace only if the asset cannot be read. */
    fun builtIn(context: Context): Typeface = builtIn ?: synchronized(this) {
        builtIn ?: load(context).also { builtIn = it }
    }

    private fun load(context: Context): Typeface = try {
        Typeface.createFromAsset(context.applicationContext.assets, ASSET)
    } catch (e: RuntimeException) {
        Timber.e(e, "Cannot load the built-in terminal font")
        Typeface.MONOSPACE
    }

    /**
     * What the terminal draws with when the profile's font setting is [storedValue] and loading it gave
     * [loaded]. A font the user imported gets the icons it lacks from the built-in one and keeps its own
     * letters and line height; that needs Android 10, older versions use it as it is.
     */
    fun terminalTypeface(context: Context, storedValue: String?, loaded: Typeface): Typeface {
        val builtIn = builtIn(context)
        // The shared loader answers with the plain system font when it gives up on a downloadable one.
        if (loaded === Typeface.MONOSPACE) return builtIn
        if (loaded === builtIn || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return loaded
        val fileName = LocalFontProvider.getLocalFontFileName(storedValue) ?: return loaded
        return withIcons(context, LocalFontProvider(context).fontFile(fileName)) ?: loaded
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun withIcons(context: Context, own: File): Typeface? = try {
        val font = Font.Builder(own).build()
        val icons = Font.Builder(context.assets, ASSET).build()
        Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
            .addCustomFallback(FontFamily.Builder(icons).build())
            .setSystemFallback("monospace")
            .setStyle(font.style)
            .build()
    } catch (e: Exception) {
        Timber.w(e, "Cannot add the icons to an imported font")
        null
    }
}

/** The font of a session whose profile has [storedValue] as its font setting. */
@Composable
fun rememberShelldonTerminalFont(storedValue: String?): TerminalTypefaceResult {
    val context = LocalContext.current
    val builtIn = remember(context) { NerdFont.builtIn(context) }
    val result = rememberTerminalTypefaceResultFromStoredValue(storedValue, fallback = builtIn)
    val typeface = remember(storedValue, result.typeface) {
        NerdFont.terminalTypeface(context, storedValue, result.typeface)
    }
    return result.copy(typeface = typeface)
}
