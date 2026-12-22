package com.winlator.cmod.core

import java.io.File
import java.io.IOException
import java.util.Locale

/** Writes the .desktop entry of a new library game without ever touching an existing one. */
object ShortcutCreator {
    private const val MAX_NAME_BYTES = 180
    private val GENERIC_NAMES = listOf(
        "game", "launcher", "setup", "installer", "start", "run", "speed", "update", "patch", "loader", "client",
        "app", "main", "boot", "play", "application", "shipping", "x64", "x86", "win64", "win32", "binaries"
    )
    private val GENERIC_FOLDERS = setOf("bin", "bin32", "bin64", "system", "release", "retail", "win64")

    /** A library entry that already exists: its container, the canonical key of its exe (or null) and name. */
    data class Existing(val containerId: Int, val exeKey: String?, val name: String)

    sealed class Result {
        data class Added(val name: String, val file: File) : Result()
        data class AlreadyAdded(val name: String) : Result()
    }

    /** Compares exe paths the way shared storage does: canonical and ignoring case. */
    @JvmStatic
    fun exeKey(exe: File): String = runCatching { exe.canonicalPath }.getOrDefault(exe.absolutePath).lowercase(Locale.ROOT)

    /** [name] made usable as a file name (any script is kept). Never empty. */
    fun sanitizeName(name: String): String {
        var clean = name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim().trim('.').trim()
        while (clean.toByteArray(Charsets.UTF_8).size > MAX_NAME_BYTES) {
            clean = clean.substring(0, clean.offsetByCodePoints(clean.length, -1)).trim()
        }
        return clean.ifEmpty { "Game" }
    }

    private fun cleanGameName(filename: String): String {
        var name = if (filename.lastIndexOf('.') > 0) filename.substringBeforeLast('.') else filename
        name = name.replace('_', ' ').replace('.', ' ').replace('-', ' ')
        name = name.replace(Regex("""\b(v\d+|repack|setup|installer|portable|goty|edition)\b""", RegexOption.IGNORE_CASE), "")
        name = name.replace(Regex("""[^\p{L}\p{M}\p{N} ]"""), "")
        return name.replace(Regex("""\s+"""), " ").trim()
    }

    /** The default name of a single added exe: its own name, or the folder's for names like game.exe. */
    fun smartName(exe: File): String {
        val filename = cleanGameName(exe.name)
        val lower = filename.lowercase(Locale.ROOT)
        val generic = lower.contains("mod") || lower.contains("fix") || lower.contains("crack") || lower.contains("patch") ||
            filename.length < 4 || GENERIC_NAMES.any { lower == it || lower.startsWith("$it ") }
        var result = filename
        val parent = exe.parentFile
        if (generic && parent != null) {
            result = cleanGameName(parent.name)
            val grandParent = parent.parentFile
            if (result.lowercase(Locale.ROOT) in GENERIC_FOLDERS && grandParent != null) result = cleanGameName(grandParent.name)
        }
        if (result.isEmpty()) result = parent?.name ?: exe.nameWithoutExtension
        return sanitizeName(result)
    }

    /** [base], or "base (2)", "base (3)"... when taken. [taken] is compared ignoring case. */
    fun uniqueName(base: String, taken: Collection<String>): String {
        val used = taken.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        var name = base
        var number = 2
        while (name.lowercase(Locale.ROOT) in used) name = "$base (${number++})"
        return name
    }

    /**
     * Creates the entry for [exe] in [desktopDir]. Does nothing when this container already has the same exe.
     * [takenNames] should hold the names of every container: artwork and playtime are stored by name.
     */
    @Throws(IOException::class)
    fun create(
        desktopDir: File, containerId: Int, winePrefix: String, exe: File, desiredName: String,
        existing: List<Existing>, takenNames: Collection<String>
    ): Result {
        val key = exeKey(exe)
        existing.firstOrNull { it.containerId == containerId && it.exeKey == key }?.let { return Result.AlreadyAdded(it.name) }
        if (!desktopDir.isDirectory && !desktopDir.mkdirs()) throw IOException("Cannot create ${desktopDir.path}")
        val own = desktopDir.list().orEmpty()
            .filter { it.endsWith(".desktop", true) || it.endsWith(".lnk", true) }
            .map { it.substringBeforeLast('.') }
        val name = uniqueName(sanitizeName(desiredName), takenNames + own + existing.map { it.name })
        val target = File(desktopDir, "$name.desktop")
        val pending = File(desktopDir, "$name.desktop.tmp")
        try {
            pending.writeText(
                "[Desktop Entry]\n" +
                    "Name=$name\n" +
                    "Exec=env WINEPREFIX=\"$winePrefix\" wine \"${exe.absolutePath}\"\n" +
                    "Type=Application\n" +
                    "Icon=$name\n" +
                    "container_id:$containerId\n"
            )
            if (target.exists() || !pending.renameTo(target)) throw IOException("Cannot write ${target.name}")
        } finally {
            if (pending.exists()) pending.delete()
        }
        return Result.Added(name, target)
    }
}
