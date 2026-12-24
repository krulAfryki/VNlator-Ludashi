package com.winlator.cmod.core

import android.content.Context
import java.io.File
import java.io.IOException

/**
 * Keeps compiled shaders between runs (shortcut option "shaderCache", off by default).
 *
 * Some games (MAGES. ports among them) compile every shader with Microsoft's d3dcompiler at each start. Our stand-in
 * DLL (tools/shadercache) takes its place in the Windows folders, the real one stays beside it as
 * d3dcompiler_NN_ms.dll. Both are put back when the option is off. A compiler the game brings along is not touched.
 */
object ShaderCache {
    const val EXTRA = "shaderCache"
    const val ENV = "VN_SHADER_CACHE"
    private const val FOLDER = "vnshadercache"
    private val VERSIONS = intArrayOf(43, 46, 47)
    private val ARCHS = mapOf("system32" to "x86_64", "syswow64" to "i386")
    private val PROXY_MARK = "VNShaderCacheProxy".toByteArray()
    private val BUILTIN_MARK = "Wine builtin DLL".toByteArray()

    private fun contains(file: File, mark: ByteArray): Boolean {
        // The stand-in and Wine's placeholders are small, Microsoft's compilers are megabytes.
        if (!file.isFile || file.length() > 512 * 1024) return false
        val data = file.readBytes()
        return (0..data.size - mark.size).any { i -> mark.indices.all { data[i + it] == mark[it] } }
    }

    private fun replace(source: ByteArray, target: File) {
        val tmp = File(target.path + ".tmp")
        tmp.writeBytes(source)
        if (!tmp.renameTo(target)) throw IOException("cannot replace ${target.name}")
    }

    /**
     * Installs or removes the stand-ins in [windowsDir] (the prefix's drive_c/windows).
     * [asset] returns a bundled stand-in, or null when this APK was built without them.
     */
    @JvmStatic
    fun apply(windowsDir: File, enabled: Boolean, asset: (String) -> ByteArray?): Int {
        var installed = 0
        for ((dir, arch) in ARCHS) for (version in VERSIONS) {
            val dll = File(windowsDir, "$dir/d3dcompiler_$version.dll")
            val real = File(windowsDir, "$dir/d3dcompiler_${version}_ms.dll")
            val isProxy = contains(dll, PROXY_MARK)
            val proxy = if (enabled) asset("shadercache/$arch/d3dcompiler_$version.dll") else null
            if (proxy != null) {
                if (!isProxy) {
                    // Only in front of Microsoft's compiler: Wine's own cannot be loaded under another name.
                    if (!dll.isFile || contains(dll, BUILTIN_MARK)) continue
                    replace(dll.readBytes(), real)
                }
                if (!real.isFile) continue
                replace(proxy, dll)
                installed++
            } else {
                if (isProxy && real.isFile) replace(real.readBytes(), dll)
                real.delete()
            }
        }
        return installed
    }

    /** One launch: swaps the DLLs, sets the cache folder for this game and logs what is in it. */
    @JvmStatic
    fun prepare(context: Context, winePrefix: File, name: String?, enabled: Boolean, envVars: EnvVars) {
        try {
            val on = enabled && name != null
            val installed = apply(File(winePrefix, "drive_c/windows"), on) { path ->
                try {
                    context.assets.open(path).use { it.readBytes() }
                } catch (e: IOException) {
                    null
                }
            }
            if (!on) return
            if (installed == 0) {
                ProcessHelper.emitDebugLine("[shadercache] not available: needs the direct3d Windows component")
                return
            }
            val folder = name!!.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifEmpty { "game" }
            val entries = File(winePrefix, "drive_c/$FOLDER/$folder").listFiles { f -> f.name.endsWith(".vsc") }
            envVars.put(ENV, "C:\\$FOLDER\\$folder")
            ProcessHelper.emitDebugLine("[shadercache] on, ${entries?.size ?: 0} stored results " +
                    "(${(entries?.sumOf { it.length() } ?: 0) / 1024} KB) in C:\\$FOLDER\\$folder")
        } catch (e: IOException) {
            ProcessHelper.emitDebugLine("[shadercache] off: ${e.message}")
        }
    }
}
