package com.winlator.cmod.core

import java.io.File
import java.util.Locale

/** Finds the games below a folder and, for each, the executable that most likely starts it. */
object GameScanner {
    private const val MAX_DEPTH = 3
    private const val MAX_ENTRIES = 4000

    /** An executable found in a game folder: its path relative to that folder ('/' separated) and size. */
    data class Exe(val path: String, val size: Long)

    /** A game found in [folder]; [candidates] are its plausible executables, the best one first. */
    data class Game(val folder: File, val name: String, val candidates: List<File>, val engine: VnEngine.Detection?)

    private val EXCLUDED_PARTS = listOf(
        "unins", "uninst", "アンインスト", "インストール", "設定", "setup", "config", "setting", "vcredist", "vc_redist",
        "dxsetup", "dxwebsetup", "directx", "dotnet", "ndp4", "crashhandler", "crashreport", "crashpad", "crashsender",
        "redist", "oalinst", "xnafx", "physx", "notification_helper", "破損チェック", "ファイルチェック", "サポートツール",
        "アップデート", "update", "unwise", "wmfdist", "認証", "ユーザー登録", "ユーザ登録", "マニュアル",
        // BGI's installer and updaters, Visual Art's log tool, file checkers.
        "forinstalling", "esufor", "pcinformationviewer", "tracelog", "filechk"
    )
    private val EXCLUDED_NAMES = setOf(
        "install", "installer", "bhvc", "python", "pythonw", "zsync", "zsyncmake", "ffmpeg", "createdump", "elevate",
        "7z", "7za", "unzip", "touchup", "cleanup", "register", "activation", "steamcmd",
        "manual", "readme", "_isdel", "checking"
    )
    private val EXCLUDED_DIRS = listOf("redist", "directx", "vcredist", "__installer", "support", "dotnet")
    private val ENGINE_EXES = setOf(
        "reallive", "bgi", "cs2", "advhd", "cmvs", "cmvs32", "cmvs64", "yu-ris", "malie", "system40", "nscr", "krkr", "rugp"
    )

    /** True for programs that never start the game: uninstallers, setup/config tools, redistributables... */
    fun isExcluded(path: String): Boolean {
        val lower = path.lowercase(Locale.ROOT)
        val segments = lower.split('/')
        if (segments.dropLast(1).any { dir -> EXCLUDED_DIRS.any(dir::contains) }) return true
        val stem = segments.last().removeSuffix(".exe")
        return stem in EXCLUDED_NAMES || stem.endsWith("conf") || stem.endsWith("cfg") || EXCLUDED_PARTS.any(stem::contains)
    }

    private fun normalize(text: String) = text.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

    private fun score(folderName: String, exe: Exe, dataDirs: Set<String>): Int {
        val file = exe.path.substringAfterLast('/')
        val stem = file.substring(0, file.length - 4).lowercase(Locale.ROOT)
        var score = -30 * exe.path.count { it == '/' }
        if (stem in ENGINE_EXES || stem.startsWith("siglusengine") || stem.startsWith("onscripter")) score += 100
        val dir = exe.path.substring(0, exe.path.length - file.length).lowercase(Locale.ROOT)
        if (dir + stem + "_data" in dataDirs) score += 100 // Unity player next to its data folder
        val name = normalize(stem)
        val folder = normalize(folderName)
        if (name.isNotEmpty() && name == folder) score += 80
        else if (name.length >= 3 && folder.length >= 3 && (folder.contains(name) || name.contains(folder))) score += 40
        if (stem == "game") score += 10
        if (stem.contains("launcher") || stem.contains("boot")) score -= 15
        if (stem.contains("patch")) score -= 40
        return score
    }

    /** The usable executables of a game folder, best first. [dataDirs] are lower case relative directory paths. */
    fun rank(folderName: String, exes: List<Exe>, dataDirs: Set<String> = emptySet()): List<Exe> =
        exes.filter { it.path.endsWith(".exe", true) && !isExcluded(it.path) }
            .map { it to score(folderName, it, dataDirs) }
            .sortedWith(
                compareByDescending<Pair<Exe, Int>> { it.second }
                    .thenByDescending { it.first.size }
                    .thenBy { it.first.path })
            .map { it.first }

    /** The game in [folder], or null when it holds no program that could start one. */
    fun scanGame(folder: File, cancelled: () -> Boolean = { false }): Game? {
        val exes = ArrayList<Exe>()
        val dataDirs = HashSet<String>()
        var entries = 0
        // Breadth first, so the entry limit cuts off deep data folders and not the top level.
        val queue = ArrayDeque<Pair<File, String>>()
        queue.add(folder to "")
        while (queue.isNotEmpty() && entries < MAX_ENTRIES && !cancelled()) {
            val (dir, prefix) = queue.removeFirst()
            for (child in dir.listFiles().orEmpty()) {
                if (++entries > MAX_ENTRIES) break
                if (child.name.startsWith(".")) continue
                val path = prefix + child.name
                if (child.isDirectory) {
                    if (path.endsWith("_Data", true)) dataDirs.add(path.lowercase(Locale.ROOT))
                    if (path.count { it == '/' } < MAX_DEPTH - 1) queue.add(child to "$path/")
                } else if (child.name.endsWith(".exe", true)) {
                    exes.add(Exe(path, child.length()))
                }
            }
        }
        val ranked = rank(folder.name, exes, dataDirs)
        if (ranked.isEmpty()) return null
        val candidates = ranked.map { File(folder, it.path) }
        // Often the game lies a folder or two down, where the engine's files are.
        val engine = VnEngine.forFolder(folder) ?: VnEngine.gameDirOf(candidates.first())?.let(VnEngine::forFolder)
        return Game(folder, ShortcutCreator.sanitizeName(NameGuess.clean(folder.name).ifEmpty { folder.name }), candidates, engine)
    }

    /** One game per immediate subfolder of [root] that has a usable executable. */
    fun scanFolder(root: File, cancelled: () -> Boolean = { false }, progress: (Int, Int) -> Unit = { _, _ -> }): List<Game> {
        val folders = root.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase(Locale.ROOT) }
        val games = ArrayList<Game>()
        folders.forEachIndexed { index, folder ->
            if (cancelled()) return games
            progress(index + 1, folders.size)
            scanGame(folder, cancelled)?.let(games::add)
        }
        return games
    }
}
