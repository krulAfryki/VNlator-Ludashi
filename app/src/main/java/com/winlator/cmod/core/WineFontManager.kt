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

    // The MS Japanese fonts by their English and Japanese names (games ask for either).
    private val MS_GOTHIC = listOf("MS Gothic", "\uFF2D\uFF33 \u30B4\u30B7\u30C3\u30AF")                  // ＭＳ ゴシック
    private val MS_PGOTHIC = listOf("MS PGothic", "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF", "MS UI Gothic") // ＭＳ Ｐゴシック
    private val MS_MINCHO = listOf("MS Mincho", "\uFF2D\uFF33 \u660E\u671D")                                // ＭＳ 明朝
    private val MS_PMINCHO = listOf("MS PMincho", "\uFF2D\uFF33 \uFF30\u660E\u671D")                       // ＭＳ Ｐ明朝

    // Fonts that are tall on Windows too (Meiryo ~1.5 em line height, Yu ~1.3), plus Chinese/Korean faces: Noto CJK.
    private val SANS_REPLACES = listOf(
        "Meiryo", "\u30E1\u30A4\u30EA\u30AA", "Meiryo UI", "Yu Gothic", "\u6E38\u30B4\u30B7\u30C3\u30AF", "Yu Gothic UI",
        "SimHei", "Microsoft YaHei", "Microsoft JhengHei", "Malgun Gothic", "Gulim", "Dotum"
    )
    private val SERIF_REPLACES = listOf("Yu Mincho", "\u6E38\u660E\u671D", "SimSun", "NSimSun", "MingLiU", "PMingLiU", "Batang")

    /*
     * IPA fonts (bundled as assets/fonts/ipafont.txz by CI) are metric-compatible with the MS fonts: 1 em line
     * height and half-width Latin, like MS Gothic. Noto CJK has a ~1.45 em line and full-width average width, so
     * an engine that asks for a cell height or spaces characters by tmAveCharWidth got ~30% smaller glyphs with
     * wide gaps (Subarashiki Hibi). Without the asset the MS names fall back to Noto CJK.
     */
    private const val IPA_ASSET = "fonts/ipafont.txz"
    private val IPA_FONTS = linkedMapOf(
        "ipag.ttf" to ("IPAGothic" to MS_GOTHIC),
        "ipagp.ttf" to ("IPAPGothic" to MS_PGOTHIC),
        "ipam.ttf" to ("IPAMincho" to MS_MINCHO),
        "ipamp.ttf" to ("IPAPMincho" to MS_PMINCHO)
    )
    private val OUR_FAMILIES = setOf(SANS_FAMILY, SERIF_FAMILY) + IPA_FONTS.values.map { it.first }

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

            val mapping = linkedMapOf<String, String>() // replaced name -> family
            if (installFontsEnabled(context)) {
                if (install(SANS_SOURCES, fontsDir, "NotoSansCJK-Regular")) installed.add(SANS_FAMILY)
                if (install(SERIF_SOURCES, fontsDir, "NotoSerifCJK-Regular")) installed.add(SERIF_FAMILY)
                val ipaDir = ipaFontsDir(context)
                for ((file, entry) in IPA_FONTS) {
                    val source = File(ipaDir, file)
                    if (!source.isFile) continue
                    copyIfChanged(source, File(fontsDir, file))
                    if (File(fontsDir, file).isFile) installed.add(entry.first)
                }
                installUserFonts(userFontsDir(), fontsDir)

                for ((_, entry) in IPA_FONTS) {
                    val (family, names) = entry
                    val fallback = if (family.contains("Mincho")) SERIF_FAMILY else SANS_FAMILY
                    val target = if (family in installed) family else fallback.takeIf { it in installed } ?: continue
                    for (name in names) mapping[name] = target
                }
                if (SANS_FAMILY in installed) for (name in SANS_REPLACES) mapping[name] = SANS_FAMILY
                if (SERIF_FAMILY in installed) for (name in SERIF_REPLACES) mapping[name] = SERIF_FAMILY
            }
            // Fonts installed with the button are always copied.
            installUserFonts(importedFontsDir(context), fontsDir)

            WineRegistryEditor(File(prefix, "user.reg")).use { registry ->
                registry.setCreateKeyIfNotExist(true)
                applySmoothing(registry, smoothingMode(context))
                // Replacements point at fonts that exist; entries we wrote earlier that no longer apply are removed so
                // Wine's own fallback stays.
                val allNames = MS_GOTHIC + MS_PGOTHIC + MS_MINCHO + MS_PMINCHO + SANS_REPLACES + SERIF_REPLACES
                for (name in allNames) {
                    val family = mapping[name]
                    if (family != null) {
                        if (registry.getStringValue(FONTS_KEY, name) != family) registry.setStringValue(FONTS_KEY, name, family)
                    } else if (registry.getStringValue(FONTS_KEY, name) in OUR_FAMILIES) registry.removeValue(FONTS_KEY, name)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Font setup failed: ${e.message}")
        }
    }

    /** Unpacks the bundled IPA fonts once per APK (they are small enough to keep unpacked). */
    private fun ipaFontsDir(context: Context): File {
        val dir = File(context.filesDir, "ipafont")
        val stamp = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        } catch (e: Exception) { "0" }
        val marker = File(dir, ".unpacked")
        if (marker.isFile && marker.readText() == stamp) return dir
        synchronized(this) {
            if (marker.isFile && marker.readText() == stamp) return dir
            val hasAsset = try { context.assets.list("fonts")?.contains("ipafont.txz") == true } catch (e: Exception) { false }
            if (!hasAsset) return dir
            val pending = File(context.filesDir, "ipafont.part")
            FileUtils.delete(pending)
            pending.mkdirs()
            if (TarCompressorUtils.extract(TarCompressorUtils.Type.XZ, context, IPA_ASSET, pending) &&
                IPA_FONTS.keys.all { File(pending, it).isFile }) {
                File(pending, ".unpacked").writeText(stamp)
                FileUtils.delete(dir)
                if (!pending.renameTo(dir)) Log.w(TAG, "Could not install the IPA fonts")
            } else {
                Log.w(TAG, "Could not unpack the IPA fonts")
            }
            FileUtils.delete(pending)
        }
        return dir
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
