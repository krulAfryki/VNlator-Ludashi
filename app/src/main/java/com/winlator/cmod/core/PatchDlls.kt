package com.winlator.cmod.core

import java.io.File

/**
 * English patches, widescreen fixes and mod loaders often come as a system DLL with the same name next to the game
 * (dinput8.dll for the Steins;Gate family). WineUtils.applySystemTweaks makes Wine prefer its own copy of the
 * input DLLs, so such a file was ignored without a word. For files that are not Microsoft's own, this
 * launch gets "native first" for that name.
 *
 * Other system DLL names are Wine's business: it prefers the game's file unless its version info says Microsoft. Many
 * patches copy that version info from the real DLL, so those are found here as well. A real Microsoft DLL is known by the
 * name of its debug file (version.dll has "version.pdb").
 */
object PatchDlls {
    /** The DLLs our registry settings force to Wine's own copy. */
    private val FORCED = setOf("dinput", "dinput8", "xinput1_1", "xinput1_2", "xinput1_3", "xinput1_4", "xinput9_1_0", "xinputuap")
    /** System DLLs that patches stand in for; no game may ship Microsoft's own. */
    private val PROXIES = setOf("version", "winmm", "winhttp", "wininet", "dsound", "d3d8", "d3d9", "d3d11", "dxgi", "ddraw", "opengl32",
        "msimg32", "imm32", "usp10", "wsock32", "ws2_32", "mpr", "iphlpapi",
        "d2d1", "dwrite")
    private const val MAX_SIZE = 32L shl 20
    private val MICROSOFT = "Microsoft Corporation".toByteArray(Charsets.UTF_16LE)
    private val WINE = "Wine builtin DLL".toByteArray(Charsets.US_ASCII)

    /** Base names of the patch DLLs in [folder] that need the override. */
    @JvmStatic
    fun find(folder: File?): List<String> = folder?.listFiles().orEmpty().filter { file ->
        val name = file.name.lowercase()
        name.endsWith(".dll") && name.removeSuffix(".dll").let { it in FORCED && isPatch(file) || it in PROXIES && claimsMicrosoft(file) }
    }.map { it.name.lowercase().removeSuffix(".dll") }.sorted()

    /** Microsoft's own xinput1_3.dll next to a game must not replace Wine's: it would see no gamepad. */
    internal fun isPatch(file: File): Boolean = read(file)?.let {
        !contains(it, WINE) && !(if (file.name.startsWith("xinput", true)) contains(it, MICROSOFT) else isMicrosofts(file, it))
    } == true

    /** A patch that carries Microsoft's version info, which makes Wine ignore it. */
    private fun claimsMicrosoft(file: File) =
        read(file)?.let { contains(it, MICROSOFT) && !contains(it, WINE) && !isMicrosofts(file, it) } == true

    private fun isMicrosofts(file: File, data: ByteArray) = contains(data, MICROSOFT) &&
        listOf(file.name.lowercase(), file.name.uppercase(), file.name)
            .any { contains(data, (it.substringBeforeLast('.') + ".pdb").toByteArray(Charsets.ISO_8859_1)) }

    private fun read(file: File): ByteArray? = try {
        if (!file.isFile || file.length() !in 64..MAX_SIZE) null
        else file.readBytes().takeIf { it[0] == 'M'.code.toByte() && it[1] == 'Z'.code.toByte() }
    } catch (e: java.io.IOException) { null }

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
