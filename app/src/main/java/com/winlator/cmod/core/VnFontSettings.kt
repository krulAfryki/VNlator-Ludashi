package com.winlator.cmod.core

import com.winlator.cmod.container.Shortcut

/**
 * Per-game font settings for visual novels that draw text with Windows fonts (GDI / D3DX fonts), applied by the
 * VNnlator gdi32 patch (wine-patches/gdi32): only the text changes, not the picture.
 *  - Text size: WINE_VN_FONT_SCALE, percent. Engines that measure text wrap it at the new size; engines with
 *    fixed line boxes can clip or overlap at large values.
 *  - Game font: WINE_VN_FONT_FACE, a face name used for every font the game creates (symbol fonts excepted).
 * Games with their own font renderer or pre-drawn text are not affected. 32-bit games only for now (the patched
 * gdi32 is built for i386).
 */
object VnFontSettings {
    const val EXTRA_SCALE = "vnTextScale"
    const val EXTRA_FACE = "vnFontFace"
    const val ENV_SCALE = "WINE_VN_FONT_SCALE"
    const val ENV_FACE = "WINE_VN_FONT_FACE"
    const val MIN_SCALE = 50
    const val MAX_SCALE = 250

    @JvmStatic
    fun scale(shortcut: Shortcut): Int =
        shortcut.getExtra(EXTRA_SCALE, "100").toIntOrNull()?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 100

    @JvmStatic
    fun face(shortcut: Shortcut): String = shortcut.getExtra(EXTRA_FACE, "").trim().take(31)

    /** Adds the variables unless the user set them in the shortcut's or container's environment variables. */
    @JvmStatic
    fun apply(shortcut: Shortcut, envVars: EnvVars) {
        val scale = scale(shortcut)
        if (scale != 100 && !envVars.has(ENV_SCALE)) envVars.put(ENV_SCALE, scale.toString())
        val face = face(shortcut)
        // Passed to the guest as an envp entry, so spaces in the face name are fine.
        if (face.isNotEmpty() && !envVars.has(ENV_FACE)) envVars.put(ENV_FACE, face)
    }
}
