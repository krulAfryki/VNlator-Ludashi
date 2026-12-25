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
    // Also the half-width "MS ゴシック" spelling some English patches use (If My Heart Had Wings, AdvHD), and "MS ????":
    // that name after a conversion to the Western code page lost its kana (Bishoujo Mangekyou with an English locale).
    /** Each name also with the ideographic (full-width) space some games write (Ambition: "ＭＳ　Ｐゴシック"). */
    private fun spellings(vararg names: String): List<String> =
        names.toList() + names.filter { ' ' in it }.map { it.replace(' ', '\u3000') }

    private val MS_GOTHIC = spellings("MS Gothic", "\uFF2D\uFF33 \u30B4\u30B7\u30C3\u30AF", "MS \u30B4\u30B7\u30C3\u30AF", "MS ????") // ＭＳ ゴシック
    private val MS_PGOTHIC = spellings("MS PGothic", "\uFF2D\uFF33 \uFF30\u30B4\u30B7\u30C3\u30AF", "MS P\u30B4\u30B7\u30C3\u30AF", "MS P????") // ＭＳ Ｐゴシック
    // Narrower kana than MS PGothic. Also what "MS Shell Dlg" means on a Japanese (932) locale (Wine's FontSubstitutes).
    private val MS_UI_GOTHIC = spellings("MS UI Gothic")
    private val MS_MINCHO = spellings("MS Mincho", "\uFF2D\uFF33 \u660E\u671D", "MS \u660E\u671D", "MS ??")             // ＭＳ 明朝
    private val MS_PMINCHO = spellings("MS PMincho", "\uFF2D\uFF33 \uFF30\u660E\u671D", "MS P\u660E\u671D", "MS P??")  // ＭＳ Ｐ明朝

    // Fonts that are tall on Windows too (Meiryo ~1.5 em line height, Yu ~1.3), plus Chinese/Korean faces: Noto CJK.
    private val SANS_REPLACES = listOf(
        "Meiryo", "\u30E1\u30A4\u30EA\u30AA", "Meiryo UI", "Yu Gothic", "\u6E38\u30B4\u30B7\u30C3\u30AF", "Yu Gothic UI",
        "SimHei", "\u9ED1\u4F53",                                             // 黑体
        "Microsoft YaHei", "\u5FAE\u8F6F\u96C5\u9ED1",                      // 微软雅黑
        "Microsoft JhengHei", "\u5FAE\u8EDF\u6B63\u9ED1\u9AD4",            // 微軟正黑體
        "Malgun Gothic", "\uB9D1\uC740 \uACE0\uB515",                       // 맑은 고딕
        "Gulim", "\uAD74\uB9BC", "GulimChe", "\uAD74\uB9BC\uCCB4",         // 굴림, 굴림체
        "Dotum", "\uB3CB\uC6C0", "DotumChe", "\uB3CB\uC6C0\uCCB4"          // 돋움, 돋움체
    )
    private val SERIF_REPLACES = listOf(
        "Yu Mincho", "\u6E38\u660E\u671D",
        "SimSun", "\u5B8B\u4F53", "NSimSun", "\u65B0\u5B8B\u4F53",         // 宋体, 新宋体
        "FangSong", "\u4EFF\u5B8B", "FangSong_GB2312",                        // 仿宋
        "KaiTi", "\u6977\u4F53", "KaiTi_GB2312",                              // 楷体
        "DFKai-SB", "\u6A19\u6977\u9AD4",                                    // 標楷體
        "MingLiU", "\u7D30\u660E\u9AD4", "PMingLiU", "\u65B0\u7D30\u660E\u9AD4", // 細明體, 新細明體
        "Batang", "\uBC14\uD0D5", "BatangChe", "\uBC14\uD0D5\uCCB4",       // 바탕, 바탕체
        "Gungsuh", "\uAD81\uC11C", "GungsuhChe", "\uAD81\uC11C\uCCB4"      // 궁서, 궁서체
    )

    /*
     * Ume fonts (bundled as plain assets in assets/fonts/ume/ by CI) match the line height (1 em) and the Latin and
     * symbol widths of MS Gothic, MS PGothic and MS UI Gothic. Noto CJK has a ~1.45 em line and full-width average
     * width, so an engine that asks for a cell height or spaces characters by tmAveCharWidth got ~30% smaller glyphs
     * with wide gaps (Subarashiki Hibi). Without the asset the MS names fall back to Noto CJK.
     */
    private const val UME_ASSET_DIR = "fonts/ume"
    private const val UME_MARKER = ".vn_ume_fonts"
    private const val PREF_JP_STATUS = "font_jp_status"
    private val UME_FONTS = linkedMapOf(
        "ume-tgo4.ttf" to ("Ume Gothic" to MS_GOTHIC),
        "ume-pgo4.ttf" to ("Ume P Gothic" to MS_PGOTHIC),
        "ume-ugo4.ttf" to ("Ume UI Gothic" to MS_UI_GOTHIC),
        "ume-tmo3.ttf" to ("Ume Mincho" to MS_MINCHO),
        "ume-pmo3.ttf" to ("Ume P Mincho" to MS_PMINCHO)
    )

    // Earlier builds bundled the IPA fonts. A saved "Game font" choice (or a shortcut's WINE_VN_FONT_FACE) may still
    // name one: replace the name too. Wine ignores the replacement when the user has installed that font.
    private val IPA_REPLACEMENTS = linkedMapOf(
        "IPAGothic" to "Ume Gothic", "IPAPGothic" to "Ume P Gothic", "IPAMincho" to "Ume Mincho", "IPAPMincho" to "Ume P Mincho")
    private const val IPA_MARKER = ".vn_ipa_fonts"
    private val IPA_FILE_SIZES = mapOf("ipag.ttf" to 6235344L, "ipagp.ttf" to 6235712L, "ipam.ttf" to 8046712L, "ipamp.ttf" to 8046048L)

    /*
     * When a font is missing, or has no Japanese although the game asks for the Shift-JIS character set (Arial, HG and
     * other fonts of a Japanese PC), Windows takes MS Gothic for fixed pitch and MS PGothic otherwise. Wine tries
     * Arial/Times New Roman/Courier New and then these names, which we do not have; after them it took the first font of
     * the list, the round, taller and proportional 07YasashisaGothic. (tools/winref/probes/font-mapper.c)
     */
    private val FALLBACKS = linkedMapOf(
        "Liberation Mono" to "Ume Gothic", "Liberation Sans" to "Ume P Gothic", "Liberation Serif" to "Ume P Mincho")

    private val OUR_FAMILIES = setOf(SANS_FAMILY, SERIF_FAMILY) + UME_FONTS.values.map { it.first } + IPA_REPLACEMENTS.keys
    private val MANAGED_NAMES = MS_GOTHIC + MS_PGOTHIC + MS_UI_GOTHIC + MS_MINCHO + MS_PMINCHO + SANS_REPLACES + SERIF_REPLACES +
        IPA_REPLACEMENTS.keys + FALLBACKS.keys

    /** Replaced font name → family, for the [installed] families. */
    internal fun replacements(installed: Set<String>): Map<String, String> {
        val mapping = linkedMapOf<String, String>()
        fun best(family: String): String? {
            val fallback = if (family.contains("Mincho")) SERIF_FAMILY else SANS_FAMILY
            return if (family in installed) family else fallback.takeIf { it in installed }
        }
        for ((family, names) in UME_FONTS.values) {
            val target = best(family) ?: continue
            for (name in names) mapping[name] = target
        }
        for ((name, family) in IPA_REPLACEMENTS) best(family)?.let { mapping[name] = it }
        for ((name, family) in FALLBACKS) if (family in installed) mapping[name] = family
        if (SANS_FAMILY in installed) for (name in SANS_REPLACES) mapping[name] = SANS_FAMILY
        if (SERIF_FAMILY in installed) for (name in SERIF_REPLACES) mapping[name] = SERIF_FAMILY
        return mapping
    }

    /**
     * Writes [mapping] into the prefix registry. Entries we wrote earlier that no longer apply (IPA families included)
     * are changed or removed; a replacement the user made with another family stays.
     */
    internal fun writeReplacements(registry: WineRegistryEditor, mapping: Map<String, String>) {
        for (name in MANAGED_NAMES) {
            val family = mapping[name]
            if (family != null) {
                if (registry.getStringValue(FONTS_KEY, name) != family) registry.setStringValue(FONTS_KEY, name, family)
            } else if (registry.getStringValue(FONTS_KEY, name) in OUR_FAMILIES) registry.removeValue(FONTS_KEY, name)
        }
    }

    /**
     * Removes the IPA fonts an earlier build copied into the prefix. A file is ours when our marker is there or it has
     * the bundled size. Fonts of that name the user installed are copied back right after.
     */
    internal fun removeBundledIpaFonts(fontsDir: File) {
        val marker = File(fontsDir, IPA_MARKER)
        val marked = marker.isFile
        for ((name, size) in IPA_FILE_SIZES) {
            val file = File(fontsDir, name)
            if (file.isFile && (marked || file.length() == size)) file.delete()
            File(fontsDir, "$name.part").delete()
        }
        marker.delete()
    }

    private val LEGACY_WESTERN_REPLACES = mapOf(
        "Consolas" to setOf("Lucida Console", "Courier New"), "Segoe UI" to setOf("Tahoma"), "Calibri" to setOf("Arial"),
        "Cambria" to setOf("Times New Roman"), "Candara" to setOf("Verdana", "Arial"),
        "Constantia" to setOf("Georgia", "Times New Roman"), "Corbel" to setOf("Verdana", "Arial"))

    private val FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")

    /** Folder users can drop their own fonts into; they are installed into every container on launch. */
    @JvmStatic
    fun userFontsDir(): File = File(Environment.getExternalStorageDirectory(), "Winlator/fonts")

    /** Fonts the user installed with the "Install font files" button (kept by the app). */
    @JvmStatic
    fun importedFontsDir(context: Context): File = File(context.filesDir, "fonts")

    /**
     * Copies the picked font files into the app's font folder (only .ttf/.otf/.ttc). A picked .zip is searched through,
     * subfolders included, and every font file in it is added (e.g. a pack of the Japanese Windows fonts). Returns how
     * many were added and how many failed; [progress] gets the running count. Run off the UI thread.
     */
    @JvmStatic
    @JvmOverloads
    fun importFonts(context: Context, uris: List<Uri>, progress: ((Int) -> Unit)? = null): FontImportResult {
        val dir = importedFontsDir(context).apply { mkdirs() }
        var count = 0
        var failed = 0
        fun add(fileName: String, input: java.io.InputStream): Boolean {
            val base = fileName.substringAfterLast('/').substringAfterLast('\\')
            var name = base.replace(Regex("[^A-Za-z0-9._ ()+-]"), "_")
            // Non-ASCII file names (游ゴシック.ttc) would all become "____.ttc": keep them apart with a hash.
            if (name != base) name = name.substringBeforeLast('.') + "-" + Integer.toHexString(base.hashCode()) +
                "." + name.substringAfterLast('.', "")
            if (name.startsWith(".") || name.substringAfterLast('.', "").lowercase() !in FONT_EXTENSIONS) return false
            val pending = File(dir, "$name.part")
            try {
                pending.outputStream().use { input.copyTo(it) }
                if (pending.length() > 0 && pending.renameTo(File(dir, name))) {
                    count++
                    progress?.invoke(count)
                    return true
                }
                failed++
            } finally {
                if (pending.exists()) pending.delete()
            }
            return false
        }
        for (uri in uris) {
            try {
                val name = displayName(context, uri)?.substringAfterLast('/') ?: continue
                val input = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot open $name")
                input.use {
                    if (name.endsWith(".zip", ignoreCase = true)) {
                        forEachZipFile(input) { entryName, data ->
                            try { add(entryName, data) } catch (e: Exception) {
                                failed++
                                Log.w(TAG, "Could not import $entryName: ${e.message}")
                            }
                        }
                    } else add(name, input)
                }
            } catch (e: Exception) {
                // An unreadable file or a damaged archive (what was added before the damage stays).
                failed++
                Log.w(TAG, "Could not import font $uri: ${e.message}")
            }
        }
        return FontImportResult(count, failed)
    }

    data class FontImportResult(val installed: Int, val failed: Int)

    /**
     * Calls [action] for every file in the zip. Names without the zip UTF-8 flag are read as cp932 (archives made
     * on Japanese Windows); with the default UTF-8 the first such name aborts the whole archive.
     */
    internal fun forEachZipFile(input: java.io.InputStream, action: (String, java.io.InputStream) -> Unit) {
        java.util.zip.ZipInputStream(input.buffered(), java.nio.charset.Charset.forName("windows-31j")).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                // Skip folders and macOS metadata (__MACOSX/._name).
                if (!entry.isDirectory && !entry.name.contains("__MACOSX/")) action(entry.name, zip)
                zip.closeEntry()
            }
        }
    }

    /** Font files added with "Install font files", by file name. */
    @JvmStatic
    fun importedFonts(context: Context): List<String> =
        importedFontsDir(context).listFiles { file -> file.isFile && file.extension.lowercase() in FONT_EXTENSIONS }
            ?.map { it.name }?.sorted() ?: emptyList()

    /**
     * Deletes one font added with "Install font files": the app's copy and the copy in every container's Fonts
     * folder, so it is not installed again on the next start. Run off the UI thread.
     */
    @JvmStatic
    fun removeImportedFont(context: Context, name: String): Boolean {
        val file = File(importedFontsDir(context), name)
        if (name.contains('/') || !file.isFile) return false
        for (container in com.winlator.cmod.container.ContainerManager(context).containers)
            File(container.rootDir, ".wine/drive_c/windows/Fonts/$name").delete()
        return file.delete()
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
    fun apply(context: Context, winePrefix: String) = apply(context, winePrefix, null)

    /**
     * Same, and also installs font files shipped in [gameDir] (fan translations often ship the fonts they need and
     * expect them to be installed into Windows). [gameDir] may be null.
     */
    @JvmStatic
    fun apply(context: Context, winePrefix: String, gameDir: File?) {
        try {
            val prefix = File(winePrefix)
            val fontsDir = File(prefix, "drive_c/windows/Fonts").apply { mkdirs() }
            val installed = mutableSetOf<String>()

            removeBundledIpaFonts(fontsDir)
            if (installFontsEnabled(context)) {
                if (install(SANS_SOURCES, fontsDir, "NotoSansCJK-Regular")) installed.add(SANS_FAMILY)
                if (install(SERIF_SOURCES, fontsDir, "NotoSerifCJK-Regular")) installed.add(SERIF_FAMILY)
                for (family in installUmeFonts(context, fontsDir)) installed.add(family)
                installUserFonts(userFontsDir(), fontsDir)
            }
            // Fonts installed with the button are always copied.
            installUserFonts(importedFontsDir(context), fontsDir)
            val storageRoots = listOf(Environment.getExternalStorageDirectory(),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), File("/"))
            if (gameDir != null && gameDir.isDirectory && storageRoots.none { it.absolutePath == gameDir.absolutePath }) {
                val shipped = installGameFonts(gameDir, fontsDir)
                if (shipped.isNotEmpty()) ProcessHelper.emitDebugLine("[fonts] installed from the game folder: ${shipped.joinToString()}")
            }

            val registered = FontRegistry.register(File(prefix, "system.reg"), fontsDir)
            if (registered > 0) ProcessHelper.emitDebugLine("[fonts] registered for DirectWrite: $registered")

            WineRegistryEditor(File(prefix, "user.reg")).use { registry ->
                registry.setCreateKeyIfNotExist(true)
                applySmoothing(registry, smoothingMode(context))
                // Replacements point at fonts that exist; see writeReplacements. Wine skips one whose name is a real
                // installed font, so the user's Windows fonts win.
                writeReplacements(registry, replacements(installed))
                // Earlier builds replaced missing Vista-era Western fonts (Consolas → Lucida Console, ...); dropped
                // because games then took font paths tuned for the real fonts. Remove those entries.
                for ((name, family) in LEGACY_WESTERN_REPLACES)
                    if (registry.getStringValue(FONTS_KEY, name) in family) registry.removeValue(FONTS_KEY, name)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Font setup failed", e)
            ProcessHelper.emitDebugLine("[fonts] font setup failed: $e")
        }
    }

    /** Last result of installing the bundled Japanese fonts, for Settings ("" before the first game start). */
    @JvmStatic
    fun ipaStatus(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context).getString(PREF_JP_STATUS, "") ?: ""

    /**
     * Copies the bundled Ume fonts straight from the APK assets into [fontsDir] (once per APK install/update, tracked
     * by a marker in the folder). Returns the families that are installed. Reports the result to the game log.
     */
    private fun installUmeFonts(context: Context, fontsDir: File): List<String> {
        val families = ArrayList<String>()
        var status = ""
        try {
            val bundled = context.assets.list(UME_ASSET_DIR)?.toSet() ?: emptySet()
            if (bundled.none { it in UME_FONTS }) {
                status = "not bundled in this APK"
            } else {
                val stamp = try {
                    context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
                } catch (e: Exception) { "0" }
                val marker = File(fontsDir, UME_MARKER)
                val current = marker.isFile && marker.readText() == stamp
                val failed = ArrayList<String>()
                for ((file, entry) in UME_FONTS) {
                    if (file !in bundled) continue
                    val target = File(fontsDir, file)
                    if (!current || !target.isFile || target.length() == 0L) {
                        val pending = File(fontsDir, "$file.part")
                        try {
                            context.assets.open("$UME_ASSET_DIR/$file").use { input -> pending.outputStream().use { input.copyTo(it) } }
                            if (!pending.renameTo(target)) throw java.io.IOException("rename failed")
                        } catch (e: Exception) {
                            failed.add("$file: ${e.message}")
                        } finally {
                            if (pending.exists()) pending.delete()
                        }
                    }
                    if (target.isFile && target.length() > 0L) families.add(entry.first)
                }
                if (failed.isEmpty()) marker.writeText(stamp)
                status = if (failed.isEmpty()) "installed (${families.joinToString()})" else "failed: ${failed.joinToString("; ")}"
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Could not install the Ume fonts", e)
            return families.also { reportFontStatus(context, "failed: $e") }
        }
        reportFontStatus(context, status)
        return families
    }

    private fun reportFontStatus(context: Context, status: String) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_JP_STATUS, status).apply()
        ProcessHelper.emitDebugLine("[fonts] Japanese fonts (Ume): $status")
    }

    /** Installs .ttf/.otf/.ttc files from [gameDir] and its subfolders named like "fonts". Returns the new files. */
    private fun installGameFonts(gameDir: File, fontsDir: File): List<String> {
        val added = ArrayList<String>()
        val dirs = listOf(gameDir) +
            (gameDir.listFiles { f -> f.isDirectory && f.name.contains("font", ignoreCase = true) }?.toList() ?: emptyList())
        for (dir in dirs.take(8)) {
            val files = dir.listFiles { f -> f.isFile && f.extension.lowercase() in FONT_EXTENSIONS && f.length() in 1..64L * 1024 * 1024 } ?: continue
            for (source in files) {
                val target = File(fontsDir, source.name)
                val fresh = !target.isFile
                copyIfChanged(source, target)
                if (fresh && target.isFile) added.add(source.name)
            }
        }
        return added
    }

    /** A font the Game font picker offers: its family name and where to load it from for the preview. */
    data class FontChoice(val name: String, val file: File? = null, val asset: String? = null)

    /**
     * Font families a game can be forced to use (Game font in the shortcut settings): the bundled Japanese
     * fonts first, then Noto CJK, then (alphabetically) fonts the user installed and fonts already in the container
     * at [containerRoot]. Never throws.
     */
    @JvmStatic
    fun selectableFonts(context: Context, containerRoot: File?): List<FontChoice> {
        val choices = LinkedHashMap<String, FontChoice>()
        try {
            val bundled = context.assets.list(UME_ASSET_DIR)?.toSet() ?: emptySet()
            for ((file, entry) in UME_FONTS) if (file in bundled) choices[entry.first] = FontChoice(entry.first, asset = "$UME_ASSET_DIR/$file")
        } catch (e: Exception) {
        }
        SANS_SOURCES.map(::File).firstOrNull { it.isFile }?.let { choices[SANS_FAMILY] = FontChoice(SANS_FAMILY, file = it) }
        SERIF_SOURCES.map(::File).firstOrNull { it.isFile }?.let { choices[SERIF_FAMILY] = FontChoice(SERIF_FAMILY, file = it) }
        val skip = setOf("NotoSansCJK-Regular", "NotoSerifCJK-Regular") + UME_FONTS.keys.map { it.substringBeforeLast('.') }
        val dirs = listOfNotNull(importedFontsDir(context), userFontsDir(), containerRoot?.let { File(it, ".wine/drive_c/windows/Fonts") })
        val others = java.util.TreeMap<String, FontChoice>(String.CASE_INSENSITIVE_ORDER)
        for (dir in dirs) {
            val files = dir.listFiles { f -> f.isFile && f.extension.lowercase() in FONT_EXTENSIONS && f.nameWithoutExtension !in skip } ?: continue
            for (file in files.take(300)) {
                val name = FontNames.familyName(file) ?: continue
                if (!name.startsWith("@") && name !in choices && name !in others) others[name] = FontChoice(name, file = file)
            }
        }
        choices.putAll(others)
        return choices.values.toList()
    }

    @JvmStatic
    fun selectableFamilies(context: Context, containerRoot: File?): List<String> = selectableFonts(context, containerRoot).map { it.name }

    @JvmStatic
    fun selectableFamilies(context: Context): List<String> = selectableFamilies(context, null)

    /** Loads [choice] for previewing its name in its own font; null when the file cannot be read. */
    @JvmStatic
    fun previewTypeface(context: Context, choice: FontChoice): android.graphics.Typeface? = try {
        when {
            choice.asset != null -> android.graphics.Typeface.createFromAsset(context.assets, choice.asset)
            choice.file != null -> android.graphics.Typeface.Builder(choice.file).build()
            else -> null
        }
    } catch (e: Throwable) {
        null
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
