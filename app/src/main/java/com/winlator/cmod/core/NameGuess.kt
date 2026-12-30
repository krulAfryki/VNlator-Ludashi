package com.winlator.cmod.core

import java.text.Normalizer
import java.util.Locale

/**
 * Guesses what a visual novel is called from where its program lies: the folders above it, the program's own name and
 * version info, and the programs beside it. Also tells how well a found title fits a guess. No Android code.
 */
object NameGuess {
    private const val MAX_GUESSES = 5

    private val EXE_NAMES = setOf(
        "advhd", "bgi", "cs2", "cs2open", "siglus", "reallive", "reallivedata", "rio", "rugp", "malie", "krkr", "krkrz",
        "tvpwin32", "cmvs", "cmvs32", "cmvs64", "yuris", "system40", "system43", "nscr", "nscripter", "softpal", "amuse",
        "qlie", "age", "ages", "agerc", "ags", "main", "game", "start", "startup", "launcher", "launch", "boot", "run",
        "play", "setup", "install", "installer", "config", "app", "application", "client", "loader", "update", "patch",
        "speed", "nw", "electron", "player", "engine", "exe", "win", "windows", "autorun", "menu", "bootmenu", "vn",
    )
    private val EXE_PARTS = listOf("siglusengine", "onscripter", "unins", "unitycrash", "crashhandler", "python", "setup",
        "config", "vcredist", "dxsetup", "shipping", "ファイルチェック", "設定", "起動")
    private val EXE_SUFFIXES = listOf("steam", "launcher", "eng", "en", "chs", "cht", "cn", "jpn", "jp", "x64", "x86",
        "64", "32", "win", "dx11", "dx9")

    /** Product names that engines and tools put into every game's program. */
    private val ENGINES = listOf("tvp", "kirikiri", "吉里吉里")
    private val PRODUCTS = listOf("advhd", "willadvhd", "advplayer", "bgi", "burikogeneralinterpreter",
        "ethornell", "siglus", "reallive", "catsystem", "cs2", "yuris", "nscripter", "onscripter", "renpy", "unity",
        "unrealengine", "nwjs", "nodewebkit", "electron", "malie", "qlie", "cmvs", "softpal", "system4", "rpgmaker",
        "wolfrpg", "microsoft", "windows", "lucifen", "artemis", "aoimoshinario")

    /** Folders that hold a whole collection: nothing above one says anything about this game. */
    private val ROOTS = setOf("visualnovels", "visualnovel", "vn", "vns", "vngames", "games", "mygames", "eroge", "galgame",
        "download", "downloads", "documents", "desktop", "storage", "emulated", "0", "sdcard", "mnt", "media", "winlator",
        "programfiles", "programfilesx86", "drivec", "wine", "users", "xuser", "steamapps", "common", "home",
        "pictures", "movies", "torrents", "ゲーム")
    private val PLAIN = setOf("bin", "bin32", "bin64", "data", "game", "gamedata", "system", "release", "retail", "app",
        "exe", "files", "content", "build", "english", "eng", "en", "japanese", "jpn", "jp", "jap", "chinese", "chs", "cht",
        "patch", "patched", "update", "crack", "cracked", "win", "windows", "pc", "x86", "x64", "win32", "win64", "new",
        "new folder", "newfolder", "folder", "extracted", "unpacked", "install", "installed", "portable", "vn", "novel",
        "re", "disc", "disk", "cd", "dvd", "main", "start", "launcher", "temp", "tmp", "android", "新しいフォルダー", "本体")
    private val PLAIN_PATTERN = Regex("""(?:disc|disk|cd|dvd|part)\d*|v?\d{1,2}|v\d+|[0-9a-f]{4}[0-9a-f]{4}(?<=\d{4}.{4})""")

    private val BRACKETS = Regex("""\[([^\[\]]*)]|【([^【】]*)】|\(([^()]*)\)|\{([^{}]*)\}|<([^<>]*)>""")
    private const val BEFORE = """(?<![\p{L}\p{N}])"""
    private const val AFTER = """(?![\p{L}\p{N}])"""
    private val VERSIONS = Regex(
        BEFORE + """(?:(?:version|ver|v)[ ._]?\d+(?:[._]\d+)*[a-z]?|\d+(?:[._]\d+){2,}|\d+_\d+|\d+\.\d{2})""" + AFTER,
        RegexOption.IGNORE_CASE)
    private val MARKS = Regex(
        BEFORE + """(?:(?:complete|deluxe|hd|full|special|limited|digital|collector'?s) edition|full version|all ages|""" +
            """english|eng|japanese|jpn|jp|chinese|chs|cht|multi\d*|steam|gog|dlsite|fanza|r-?18\+?|18\+|adult|uncensored|""" +
            """decensored|patched|patch|repack|portable|cracked|crack|fitgirl|dodi|goldberg|hd|complete|trial|win32|win64|""" +
            """x86|x64|ver|installed)""" + AFTER, RegexOption.IGNORE_CASE)
    /** "Trial Edition" and the like, with the hyphens that set them off ("Title-TRIAL VERSION-", "title-trial"). */
    private val TRIAL = Regex(
        "-?" + BEFORE + """(?:trial|demo)(?:[ ._](?:edition|version|ver))?""" + AFTER + """(?:-(?![\p{L}\p{N}]))?""",
        RegexOption.IGNORE_CASE)
    private val JAPANESE_MARKS = Regex("""・?体験版\s*(?i:web)\s*(?i:ver\.?|版|バージョン)?|・?(?:体験版|お試し(?:読み)?版)|DL版|ダウンロード版|パッケージ版|通常版|初回限定版|初回版|製品版|Windows版|Win版|英語版|18禁版?""")
    private val GROUPS = Regex("""-(?:codex|skidrow|darksiders|tenoke|rune|fckdrm|plaza|tinyiso)\s*$""", RegexOption.IGNORE_CASE)
    private val CAMEL = Regex("""(?<=\p{Ll})(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll}{2})""")

    /** A folder or file name as a title: no brackets, version or release marks. Empty when nothing is left. */
    fun clean(raw: String): String {
        var text = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        var inside = ""
        while (true) {
            val match = BRACKETS.find(text) ?: break
            val content = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }.orEmpty()
            // "[Title]" alone is the title; a date or a mark is not.
            if (content.any(Char::isLetter)) inside = content
            text = text.removeRange(match.range).let { it.substring(0, match.range.first) + " " + it.substring(match.range.first) }
        }
        val result = strip(text)
        return result.ifEmpty { strip(inside) }
    }

    private fun strip(raw: String): String {
        var text = raw.replace(GROUPS, " ").replace(VERSIONS, " ").replace(TRIAL, " ").replace('_', ' ').replace(Regex("""(?<!\d)\.|\.(?!\d)"""), " ")
        if (' ' !in text.trim() && text.count { it == '-' } >= 2) text = text.replace('-', ' ')
        text = text.trim()
        if (' ' !in text) text = text.replace(CAMEL, " ")
        text = text.replace(JAPANESE_MARKS, " ").replace(VERSIONS, " ").replace(TRIAL, " ").replace(MARKS, " ")
        text = text.replace(Regex("""\s+"""), " ").trim()
        // Separators left over where a mark was.
        while (true) {
            val next = text.replace(Regex("""^[-–,+&|]+(?=\s|$)|(?<=^|\s)[-–,+&|]+$"""), "").trim()
            if (next == text) break
            text = next
        }
        return if (text.any(Char::isLetterOrDigit)) text else ""
    }

    private fun key(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .filter(Char::isLetterOrDigit)

    private fun plainFolder(name: String): Boolean {
        val key = key(name)
        if (key.isEmpty() || key in PLAIN || PLAIN_PATTERN.matches(key)) return true
        val words = name.lowercase(Locale.ROOT).split(' ', '-', '+').filter { it.isNotBlank() }
        return words.all { it in PLAIN || PLAIN_PATTERN.matches(it) }
    }

    private fun genericExe(stem: String): Boolean {
        var key = key(stem)
        if (EXE_PARTS.any(key::contains)) return true
        while (true) {
            if (key.isEmpty() || key in EXE_NAMES || PLAIN_PATTERN.matches(key)) return true
            val suffix = EXE_SUFFIXES.firstOrNull { key.endsWith(it) } ?: return false
            key = key.removeSuffix(suffix)
        }
    }

    private fun genericProduct(name: String): Boolean {
        val key = key(name)
        return genericExe(name) || plainFolder(name) || ENGINES.any(key::startsWith) ||
            PRODUCTS.any { key == it || key.startsWith(it) && key.length <= it.length + 8 }
    }

    /** Three Latin letters or less ("MLA") say little when there is something longer. */
    private fun weak(title: String) = key(title).let { it.length <= 3 && it.all { c -> c.code < 128 } }

    private class Candidate(val text: String, var score: Int) {
        val key = key(text)
    }

    /**
     * Search texts for the game whose program is [exePath], the most likely first. [neighbours] are the names of the
     * files beside it, [product] and [description] come from its version info.
     */
    @JvmStatic
    fun guess(exePath: String, neighbours: List<String> = emptyList(), product: String? = null, description: String? = null): List<String> {
        val parts = exePath.split('/', '\\').filter { it.isNotEmpty() && !it.endsWith(':') }
        val file = parts.lastOrNull().orEmpty()
        val stem = file.substringBeforeLast('.')
        val found = ArrayList<Candidate>()
        fun offer(text: String, score: Int) {
            if (text.isNotEmpty()) found.add(Candidate(text, if (weak(text)) score - 45 else score))
        }

        var depth = 0
        for (folder in parts.dropLast(1).asReversed()) {
            val title = clean(folder)
            if (key(folder) in ROOTS || key(title) in ROOTS) break
            if (plainFolder(title)) continue
            offer(title, 100 - 20 * depth)
            if (++depth == 3) break
        }
        if (!genericExe(stem)) offer(clean(stem), 70)
        product?.let { if (!genericProduct(it)) offer(clean(it), 75) }
        description?.let { if (!genericProduct(it)) offer(clean(it), 60) }
        neighbours.asSequence()
            .filter { it.endsWith(".exe", true) && !it.equals(file, true) && !GameScanner.isExcluded(it) }
            .map { it.substringBeforeLast('.') }.filterNot(::genericExe).sorted().take(3)
            .forEach { offer(clean(it), 30) }

        // Two sources that agree are worth more.
        found.filter { a -> a.key.length >= 4 && found.any { b -> b !== a && b.key.length >= 4 && (a.key in b.key || b.key in a.key) } }
            .forEach { it.score += 15 }
        val guesses = found.sortedByDescending { it.score }.distinctBy { it.key }.take(MAX_GUESSES).map { it.text }
        return guesses.ifEmpty {
            listOf(clean(stem).ifEmpty { stem }).filter { it.isNotBlank() }
        }
    }

    /**
     * How well one of [names] (title, original title, aliases) fits [query]: 1 the same, 0 nothing in common.
     * Letters and digits only, any width or case.
     */
    fun similarity(query: String, names: List<String>): Double {
        val wanted = key(query)
        if (wanted.isEmpty()) return 0.0
        return names.maxOfOrNull { name ->
            val have = key(name)
            when {
                have.isEmpty() -> 0.0
                have == wanted -> 1.0
                otherNumber(query, name) -> 0.8 * dice(wanted, have)
                have in wanted || wanted in have -> 0.5 + 0.45 * minOf(have.length, wanted.length) / maxOf(have.length, wanted.length)
                else -> 0.5 * dice(wanted, have)
            }
        } ?: 0.0
    }

    /** "Title 2" against "Title": one name extends the other and their numbers differ, so it is another part of a series. */
    fun otherNumber(a: String, b: String): Boolean {
        val first = key(a)
        val second = key(b)
        if (first !in second && second !in first) return false
        return NUMBER.findAll(first).map { it.value }.toList() != NUMBER.findAll(second).map { it.value }.toList()
    }

    private val NUMBER = Regex("[0-9]+")

    /** A fit good enough to tick without asking. */
    fun strong(query: String, names: List<String>) = key(query).length >= 2 && similarity(query, names) >= 0.85

    private fun dice(a: String, b: String): Double {
        val first = a.windowed(2)
        val second = b.windowed(2).toMutableList()
        val total = first.size + second.size
        return if (total == 0) 0.0 else 2.0 * first.count(second::remove) / total
    }
}
