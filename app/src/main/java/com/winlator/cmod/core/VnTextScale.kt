package com.winlator.cmod.core

import com.winlator.cmod.container.Shortcut

/**
 * Per-game text size for visual novels made for PC screens.
 *
 * Most VN engines draw their text with Windows fonts (GDI: CreateFont + TextOut / GetGlyphOutline, also D3DX
 * fonts). Wine's gdi32 (VNnlator patch) reads WINE_VN_FONT_SCALE and creates every font that much larger, so only
 * the text grows: images, UI art and the resolution stay as they are. Engines that measure text wrap it at the new
 * size; engines that place characters on a fixed grid can overlap at large values. Games that render text with their
 * own font engine or from pre-drawn bitmaps are not affected.
 */
object VnTextScale {
    const val EXTRA = "vnTextScale"
    const val ENV = "WINE_VN_FONT_SCALE"

    @JvmStatic
    fun scale(shortcut: Shortcut): Int = shortcut.getExtra(EXTRA, "100").toIntOrNull()?.coerceIn(50, 400) ?: 100

    /** Adds the variable unless the user set it themselves in the shortcut's environment variables. */
    @JvmStatic
    fun apply(shortcut: Shortcut, envVars: EnvVars) {
        val value = scale(shortcut)
        if (value != 100 && !envVars.has(ENV)) envVars.put(ENV, value.toString())
    }
}
