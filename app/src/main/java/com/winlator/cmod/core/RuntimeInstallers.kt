package com.winlator.cmod.core

import java.io.File

/**
 * Finds the redistributable installer a game ships for a DLL it lacks (_CommonRedist, redist folders,
 * vcredist_x86.exe next to the game), so the message can name the file to run with "Run program".
 */
object RuntimeInstallers {
    private const val DEPTH = 4
    private const val MAX_ENTRIES = 3000

    /** The installer for [dll] in [gameDir] as a path below it ("..\…" for one beside it), or null. */
    fun find(gameDir: File, dll: String): String? {
        val name = dll.lowercase()
        val years = vcYears(name)
        val wanted: (String) -> Boolean = when {
            years.isNotEmpty() -> { f -> (f.startsWith("vcredist") || f.startsWith("vc_redist")) && f.endsWith(".exe") }
            name.startsWith("msvbvm") -> { f -> (f.startsWith("vbrun") || f.startsWith("vb6rt") || f.startsWith("vbrt")) && f.endsWith(".exe") }
            name.startsWith("openal") -> { f -> f.startsWith("oalinst") && f.endsWith(".exe") }
            name.startsWith("physx") -> { f -> f.startsWith("physx") && (f.endsWith(".exe") || f.endsWith(".msi")) }
            name.startsWith("xlive") -> { f -> (f.startsWith("xliveredist") || f.startsWith("gfwlivesetup")) && (f.endsWith(".exe") || f.endsWith(".msi")) }
            else -> return null
        }
        val found = ArrayList<String>()
        var seen = 0
        fun walk(dir: File, path: String, depth: Int) {
            for (f in dir.listFiles()?.sortedBy { it.name.lowercase() } ?: return) {
                if (++seen > MAX_ENTRIES) return
                if (f.isDirectory) { if (depth < DEPTH) walk(f, "$path${f.name}\\", depth + 1) }
                else if (wanted(f.name.lowercase())) found.add(path + f.name)
            }
        }
        walk(gameDir, "", 0)
        // Steam keeps the redistributables beside the folder the exe is in.
        gameDir.parentFile?.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("_CommonRedist", true) }
            ?.let { walk(it, "..\\${it.name}\\", 1) }
        // Games are 32-bit: a 64-bit installer does not help them.
        val usable = found.filterNot { p -> p.substringAfterLast('\\').lowercase().let { "x64" in it || "amd64" in it } }
        if (years.isEmpty()) return usable.firstOrNull()
        // The year is in the file name or a folder ("vcredist\2010\vcredist_x86.exe"); another year's is no use.
        val dated = usable.map { it to Regex("20(0[5-9]|1[0-9]|2[0-9])").findAll(it).lastOrNull()?.value?.toInt() }
        return dated.firstOrNull { it.second in years }?.first ?: dated.firstOrNull { it.second == null }?.first
    }

    /** The Visual Studio years whose redistributable holds [dll] (lower case), or none. */
    private fun vcYears(dll: String): Set<Int> {
        val version = Regex("^(?:msvc[prm]|mfcm?|vcomp|vcamp|vccorlib|vcruntime|concrt|atl)(\\d{2,3})").find(dll)?.groupValues?.get(1)
        return when (version) {
            "80" -> setOf(2005)
            "90" -> setOf(2008)
            "100" -> setOf(2010)
            "110" -> setOf(2012)
            "120" -> setOf(2013)
            "140" -> setOf(2015, 2017, 2019, 2022)
            // "vcomp.dll" is the 2005 one.
            else -> if (dll == "vcomp.dll") setOf(2005) else emptySet()
        }
    }
}
