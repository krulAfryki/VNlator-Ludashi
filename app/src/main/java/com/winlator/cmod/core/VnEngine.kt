package com.winlator.cmod.core

import com.winlator.cmod.R
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Which visual novel engine a game folder belongs to, judged from file names only (two levels deep, no file is
 * opened). The result is shown to the user with a few hints; a few engines also get start tweaks for that launch
 * (XServerDisplayActivity.prepareGameFiles, JapaneseGame).
 */
object VnEngine {
    /** Advice known to help an engine; [text] is the string shown to the user. */
    enum class Hint(val text: Int) {
        KIRIKIRI_BLACK_SCREEN(R.string.vnlib_hint_kirikiri),
        KIRIKIRI_FLOWCHART(R.string.vnlib_hint_kirikiri_flowchart),
        QLIE_SCREEN_SIZE(R.string.vnlib_hint_qlie),
        CMVS_LOCALE(R.string.vnlib_hint_cmvs),
        CATSYSTEM_FONTS(R.string.vnlib_hint_catsystem),
        ADVHD_STEAM(R.string.vnlib_hint_advhd_steam),
        BGI_SETUP(R.string.vnlib_hint_bgi_setup),
        AGE_PATCH_FOLDER(R.string.vnlib_hint_age_patch),
        FLOWERS_FONT(R.string.vnlib_hint_flowers_font)
    }

    /** [old]: an early version of the engine, which what helps the current one does not apply to. */
    data class Detection(val id: String, val name: String, val hints: List<Hint> = emptyList(), val old: Boolean = false)

    private const val MAX_ENTRIES = 6000
    private val OLD_UNITY = listOf("_data/maindata", "_data/resources.assets", "_data/sharedassets0.assets", "_data/managed/")
    private const val BINARY_DIRS = "|win64|win32|x64|x86|bin|bin32|bin64|binaries|shipping|retail|"

    /**
     * [paths] are relative to the game folder, '/' separated, directories ending in '/'.
     * Only the first two levels are looked at.
     */
    fun detect(paths: Collection<String>): Detection? {
        val all = HashSet<String>(paths.size * 2)
        paths.forEach { all.add(it.lowercase(Locale.ROOT)) }
        val top = all.filter { it.indexOf('/').let { i -> i < 0 || i == it.length - 1 } }.toHashSet()
        fun has(vararg names: String) = names.any { it in all }
        fun topExt(vararg ext: String) = top.any { f -> ext.any { f.endsWith(it) } }
        fun anyExt(vararg ext: String) = all.any { f -> ext.any { f.endsWith(it) } }
        fun exe(prefix: String) = top.any { it.startsWith(prefix) && it.endsWith(".exe") }
        fun found(id: String, name: String, vararg hints: Hint) = Detection(id, name, hints.toList())

        return when {
            // Innocent Grey's FLOWERS brings its own font as an installer that a store would have run.
            has("font/overlock_mod_font_installer.exe") -> found("flowers", "Innocent Grey (FLOWERS)", Hint.FLOWERS_FONT)
            has("renpy/") && has("game/") || anyExt(".rpa", ".rpyc") -> found("renpy", "Ren'Py")
            has("unityplayer.dll") || all.any { it.endsWith("_data/globalgamemanagers") || it.endsWith("_data/data.unity3d") } ->
                found("unity", "Unity")
            // Before 2017.2 there is no UnityPlayer.dll, and before 5.3 the game's data has other names.
            all.any { path -> OLD_UNITY.any { path.endsWith(it) } } -> Detection("unity", "Unity 5.2 or older", old = true)
            topExt(".rgssad", ".rgss2a", ".rgss3a") || all.any { it.substringAfterLast('/').startsWith("rgss") && it.endsWith(".dll") } ||
                has("js/rmmz_core.js", "js/rpg_core.js") || (has("www/js/") && has("nw.dll")) -> found("rpgmaker", "RPG Maker")
            has("tyrano/") -> found("tyrano", "TyranoScript")
            has("resources/app.asar", "package.nw", "nw.dll", "nw.pak") -> found("nwjs", "NW.js / Electron (HTML)")
            anyExt(".xp3") || has("krkr.exe") ->
                if (all.any { it.endsWith("layerexdraw.dll") }) found("kirikiri", "KiriKiri 2/Z", Hint.KIRIKIRI_BLACK_SCREEN, Hint.KIRIKIRI_FLOWCHART)
                else found("kirikiri", "KiriKiri 2/Z", Hint.KIRIKIRI_BLACK_SCREEN)
            exe("siglusengine") || (has("scene.pck") && has("gameexe.dat")) -> found("siglus", "SiglusEngine")
            has("reallive.exe", "reallivedata/", "seen.txt") -> found("reallive", "RealLive")
            anyExt(".rio") || has("ages3rest.dll") || exe("rugp") -> found("ages", "AGES / rUGP")
            has("advhd.exe", "rio.arc") ->
                if (has("steam_api.dll", "steam_api64.dll")) found("advhd", "AdvHD (WillPlus)", Hint.ADVHD_STEAM)
                else found("advhd", "AdvHD (WillPlus)")
            has("bgi.exe", "bgi.gdb", "bhvc.exe", "sysgrp.arc", "sysprg.arc") ->
                if (has("setup.exe")) found("bgi", "BGI / Ethornell", Hint.BGI_SETUP) else found("bgi", "BGI / Ethornell")
            has("cs2.exe", "cs2conf.dll") || (topExt(".int") && has("scene.int", "config.int")) ->
                found("catsystem2", "CatSystem2", Hint.CATSYSTEM_FONTS)
            has("cmvs.exe", "cmvs32.exe", "cmvs64.exe") || anyExt(".cpz") -> found("cmvs", "CMVS", Hint.CMVS_LOCALE)
            has("ysbin/", "yu-ris.exe") || anyExt(".ypf") -> found("yuris", "YU-RIS")
            anyExt(".pfs") -> found("artemis", "Artemis")
            all.any { it.startsWith("re_chunk_000.pak") } -> found("reengine", "RE Engine (Capcom)")
            anyExt(".mpk") -> found("mages", "MAGES. engine")
            all.any { it.startsWith("gamedata/") && it.endsWith(".pack") } -> found("qlie", "QLIE", Hint.QLIE_SCREEN_SIZE)
            has("dll/pal.dll", "pal.dll") && anyExt(".pac") -> found("softpal", "Softpal ADV System")
            has("script.pac") && has("system.pac", "visual.pac", "bgm.pac") -> found("nexas", "NeXAS")
            topExt(".ald", ".ain") || anyExt(".ald", ".ain") || has("system40.exe", "system39.exe", "alicestart.ini") ->
                found("alicesoft", "AliceSoft System")
            topExt(".hcb") -> found("fvp", "FVP (Favorite)")
            has("nscript.dat") || anyExt(".nsa", ".ns2") || exe("onscripter") || exe("nscr") ->
                found("nscripter", "NScripter / ONScripter")
            has("malie.exe", "malie.ini") -> found("malie", "Malie")
            anyExt(".wolf") -> found("wolfrpg", "Wolf RPG Editor")
            anyExt(".paz") -> found("minori", "minori")
            has("agerc.dll", "sys4ini.bin", "sys3ini.bin") ->
                if (has("sys4ini.bin", "sys3ini.bin")) found("eushully", "AGE (Eushully)")
                else found("eushully", "AGE (Eushully)", Hint.AGE_PATCH_FOLDER)
            has("mware.dll") -> found("mware", "Mware (Nitro+)")
            // The script archive. Other .npa/.npk names are left alone: Nitro+ used them with other engines too.
            has("nss.npa") -> found(N2System.ID, "N2System (Nitro+)")
            anyExt(".xfl") -> found("liarsoft", "Liar-soft")
            else -> null
        }
    }

    /** True when [folder] is itself a game (an engine file right in it), not a folder of games. */
    fun isGameFolder(folder: File): Boolean =
        detect(listing(folder).filter { path -> path.indexOf('/').let { it < 0 || it == path.length - 1 } }) != null

    /** The first two levels of [folder] in the form [detect] takes. */
    fun listing(folder: File): List<String> {
        val result = ArrayList<String>()
        val children = folder.listFiles() ?: return result
        for (child in children) {
            if (result.size >= MAX_ENTRIES) break
            if (!child.isDirectory) {
                result.add(child.name)
                continue
            }
            result.add(child.name + "/")
            for (name in child.list().orEmpty()) {
                if (result.size >= MAX_ENTRIES) break
                // Only a few second level directories matter; avoid a stat for every file.
                val isDirectory = name.indexOf('.') < 0 && File(child, name).isDirectory
                result.add(child.name + "/" + name + if (isDirectory) "/" else "")
            }
        }
        return result
    }

    private val cache = ConcurrentHashMap<String, Pair<Long, Detection?>>()

    /** [detect] on a folder, remembered until the folder's own entries change. Call off the UI thread. */
    fun forFolder(folder: File): Detection? {
        val modified = folder.lastModified()
        cache[folder.path]?.let { if (it.first == modified) return it.second }
        val detection = detect(listing(folder))
        cache[folder.path] = modified to detection
        return detection
    }

    /** The game folder of [exe]: its parent, or above bin/x64/... folders. */
    fun gameDirOf(exe: File): File? {
        var dir = exe.parentFile ?: return null
        var up = 0
        while (up < 4 && BINARY_DIRS.contains("|" + dir.name.lowercase(Locale.ROOT) + "|")) {
            dir = dir.parentFile ?: break
            up++
        }
        return dir
    }
}
