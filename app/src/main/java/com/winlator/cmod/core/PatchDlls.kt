package com.winlator.cmod.core

import java.io.File

/**
 * English patches, widescreen fixes and mod loaders often come as a system DLL with the same name next to the game
 * (dinput8.dll for the Steins;Gate family). WineUtils.applySystemTweaks makes Wine prefer its own copy of the
 * input DLLs, so such a file was ignored without a word. For files that are not Microsoft's own, this
 * launch gets "native first" for that name.
 */
object PatchDlls {
    /** The DLLs our registry settings force to Wine's own copy. */
    private val FORCED = setOf("dinput", "dinput8", "xinput1_1", "xinput1_2", "xinput1_3", "xinput1_4", "xinput9_1_0", "xinputuap")
    private const val MAX_SIZE = 32L shl 20
    private val MICROSOFT = "Microsoft Corporation".toByteArray(Charsets.UTF_16LE)
    private val WINE = "Wine builtin DLL".toByteArray(Charsets.US_ASCII)

    /** Base names of the patch DLLs in [folder] that need the override. */
    @JvmStatic
    fun find(folder: File?): List<String> = folder?.listFiles().orEmpty().filter { file ->
        val name = file.name.lowercase()
        name.endsWith(".dll") && name.removeSuffix(".dll") in FORCED && isPatch(file)
    }.map { it.name.lowercase().removeSuffix(".dll") }.sorted()

    /** Microsoft's own xinput1_3.dll next to a game must not replace Wine's: it would see no gamepad. */
    internal fun isPatch(file: File): Boolean = try {
        if (!file.isFile || file.length() !in 64..MAX_SIZE) false
        else file.readBytes().let { it[0] == 'M'.code.toByte() && it[1] == 'Z'.code.toByte() && !contains(it, MICROSOFT) && !contains(it, WINE) }
    } catch (e: java.io.IOException) { false }

    private fun contains(data: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..data.size - needle.size) {
            for (j in needle.indices) if (data[i + j] != needle[j]) continue@outer
            return true
        }
        return false
    }

    /** [current] WINEDLLOVERRIDES plus "native, builtin" for [names]; what the user already set wins. */
    @JvmStatic
    fun merge(current: String?, names: List<String>): String {
        val set = current.orEmpty().split(';').filter { it.isNotBlank() }
        val taken = set.flatMap { it.substringBefore('=').split(',') }.map { it.trim().lowercase().removeSuffix(".dll") }
        return (set + names.filter { it !in taken }.map { "$it=n,b" }).joinToString(";")
    }
}
