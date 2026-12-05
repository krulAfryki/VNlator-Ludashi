package com.winlator.cmod.core

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.util.Log
import androidx.preference.PreferenceManager
import java.io.File

/**
 * Makes text in Windows programs readable: installs CJK-capable fonts into the Wine prefix, maps the usual
 * Windows / Japanese font names onto them, and turns on font anti-aliasing.
 *
 * Visual novels that draw their own text don't care, but many engines hand text to the Windows renderer (GDI)
 * and ask for "MS Gothic" / "MS Mincho", which don't exist in a fresh prefix, so the text comes out as boxes or
 * as jagged unsmoothed glyphs.
 */
object WineFontManager {
    private const val TAG = "WineFontManager"

    const val PREF_SMOOTHING = "font_smoothing_mode"
    const val PREF_INSTALL_FONTS = "install_cjk_fonts"
    const val SMOOTHING_OFF = "off"
    const val SMOOTHING_GRAYSCALE = "grayscale"
    const val SMOOTHING_CLEARTYPE = "cleartype"

    private const val FONTS_KEY = "Software\\Wine\\Fonts\\Replacements"
    private const val DESKTOP_KEY = "Control Panel\\Desktop"

    // The fonts Android ships. The first existing file of each group is used.
    private val SANS_SOURCES = listOf(
        "/system/fonts/NotoSansCJK-Regular.ttc",
        "/system/fonts/NotoSansCJKjp-Regular.otf",
        "/product/fonts/NotoSansCJK-Regular.ttc",
        "/system_ext/fonts/NotoSansCJK-Regular.ttc"
    )
    private val SERIF_SOURCES = listOf(
        "/system/fonts/NotoSerifCJK-Regular.ttc",
        "/system/fonts/NotoSerifCJKjp-Regular.otf",
        "/product/fonts/NotoSerifCJK-Regular.ttc",
        "/system_ext/fonts/NotoSerifCJK-Regular.ttc"
    )
    private const val SANS_FAMILY = "Noto Sans CJK JP"
    private const val SERIF_FAMILY = "Noto Serif CJK JP"

    private val SANS_REPLACES = listOf(
        "MS Gothic", "MS PGothic", "MS UI Gothic", "Meiryo", "Meiryo UI", "Yu Gothic", "Yu Gothic UI",
        "SimHei", "Microsoft YaHei", "Microsoft JhengHei", "Malgun Gothic", "Gulim", "Dotum"
    )
    private val SERIF_REPLACES = listOf("MS Mincho", "MS PMincho", "Yu Mincho", "SimSun", "NSimSun", "MingLiU", "PMingLiU", "Batang")

    private val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")

    /** Folder users can drop their own fonts into; they are installed into every container on launch. */
    @JvmStatic
    fun userFontsDir(): File = File(Environment.getExternalStorageDirectory(), "Winlator/fonts")

    /** Fonts the user installed with the "Install font files" button (kept by the app). */
    @JvmStatic
    fun importedFontsDir(context: Context): File = File(context.filesDir, "fonts")

    /**
     * Copies the picked font files into the app's font folder (only .ttf/.otf/.ttc). Returns how many were added.
     * Run off the UI thread.
     */
    @JvmStatic
    fun importFonts(context: Context, uris: List<Uri>): Int {
        val dir = importedFontsDir(context).apply { mkdirs() }
        var count = 0
        for (uri in uris) {
            try {
                val name = displayName(context, uri)?.substringAfterLast('/')?.replace(Regex("[^A-Za-z0-9._ ()+-]"), "_")
                    ?: continue
                if (name.substringAfterLast('.', "").lowercase() !in FONT_EXTENSIONS || name.startsWith(".")) continue
                val pending = File(dir, "$name.part")
                context.contentResolver.openInputStream(uri)?.use { input -> pending.outputStream().use { input.copyTo(it) } } ?: continue
                if (pending.length() > 0 && pending.renameTo(File(dir, name))) count++ else pending.delete()
            } catch (e: Exception) {
                Log.w(TAG, "Could not import font $uri: ${e.message}")
            }
        }
        return count
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment

    /** Applies the font setup to every container now (it is also applied when a game starts). Returns the count. */
    @JvmStatic
    fun applyToAllContainers(context: Context): Int {
        val containers = com.winlator.cmod.container.ContainerManager(context).containers
        for (container in containers) apply(context, File(container.rootDir, ".wine").path)
        return containers.size
    }

    @JvmStatic
    fun smoothingMode(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_SMOOTHING, SMOOTHING_GRAYSCALE) ?: SMOOTHING_GRAYSCALE

    @JvmStatic
    fun installFontsEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_INSTALL_FONTS, true)

    @JvmStatic
    fun setSmoothingMode(context: Context, mode: String) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_SMOOTHING, mode).apply()
    }

    @JvmStatic
    fun setInstallFontsEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_INSTALL_FONTS, enabled).apply()
    }

    /**
     * Applies the font setup to the prefix at [winePrefix]. Safe to call on every launch: files are only copied
     * when missing or changed, and the registry is only rewritten with the same values. Never throws.
     */
    @JvmStatic
    fun apply(context: Context, winePrefix: String) {
        try {
            val prefix = File(winePrefix)
            val fontsDir = File(prefix, "drive_c/windows/Fonts").apply { mkdirs() }
            val installed = mutableSetOf<String>()

            if (installFontsEnabled(context)) {
                if (install(SANS_SOURCES, fontsDir, "NotoSansCJK-Regular")) installed.add(SANS_FAMILY)
                if (install(SERIF_SOURCES, fontsDir, "NotoSerifCJK-Regular")) installed.add(SERIF_FAMILY)
                installUserFonts(userFontsDir(), fontsDir)
            }
            // Fonts installed with the button are always copied.
            installUserFonts(importedFontsDir(context), fontsDir)

            WineRegistryEditor(File(prefix, "user.reg")).use { registry ->
                registry.setCreateKeyIfNotExist(true)
                applySmoothing(registry, smoothingMode(context))
                // Replacements point at fonts that exist; otherwise the entries are removed so Wine's own fallback stays.
                val replacements = mapOf(SANS_FAMILY to SANS_REPLACES, SERIF_FAMILY to SERIF_REPLACES)
                for ((family, names) in replacements) {
                    for (name in names) {
                        if (family in installed) registry.setStringValue(FONTS_KEY, name, family)
                        else if (registry.getStringValue(FONTS_KEY, name) in replacements.keys) registry.removeValue(FONTS_KEY, name)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Font setup failed: ${e.message}")
        }
    }

    private fun applySmoothing(registry: WineRegistryEditor, mode: String) {
        when (mode) {
            SMOOTHING_OFF -> registry.setStringValue(DESKTOP_KEY, "FontSmoothing", "0")
            SMOOTHING_CLEARTYPE -> {
                registry.setStringValue(DESKTOP_KEY, "FontSmoothing", "2")
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingType", 2)
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingGamma", 1400)
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingOrientation", 1)
            }
            else -> {
                // Grayscale: smooth, but without colour fringes that look wrong once the screen rotates.
                registry.setStringValue(DESKTOP_KEY, "FontSmoothing", "2")
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingType", 1)
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingGamma", 1400)
                registry.setDwordValue(DESKTOP_KEY, "FontSmoothingOrientation", 1)
            }
        }
    }

    /** Copies the first existing system font in [sources] into the prefix as [targetName].(ttc|otf|ttf). */
    private fun install(sources: List<String>, fontsDir: File, targetName: String): Boolean {
        val source = sources.map(::File).firstOrNull { it.isFile && it.canRead() } ?: return false
        val target = File(fontsDir, "$targetName.${source.extension.lowercase()}")
        copyIfChanged(source, target)
        return target.isFile
    }

    private fun installUserFonts(sourceDir: File, fontsDir: File) {
        val files = sourceDir.listFiles { file -> file.isFile && file.extension.lowercase() in FONT_EXTENSIONS } ?: return
        for (source in files) copyIfChanged(source, File(fontsDir, source.name))
    }

    private fun copyIfChanged(source: File, target: File) {
        if (target.isFile && target.length() == source.length()) return
        val pending = File(target.parentFile, target.name + ".part")
        try {
            source.inputStream().use { input -> pending.outputStream().use { input.copyTo(it) } }
            if (!pending.renameTo(target)) Log.w(TAG, "Could not install ${target.name}")
        } catch (e: Exception) {
            Log.w(TAG, "Could not copy ${source.name}: ${e.message}")
        } finally {
            if (pending.exists()) pending.delete()
        }
    }
}
