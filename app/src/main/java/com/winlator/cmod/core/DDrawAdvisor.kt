package com.winlator.cmod.core

import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import java.io.File
import java.io.RandomAccessFile

/**
 * Suggests a DirectDraw wrapper (cnc-ddraw) for games that use DirectDraw. Nothing changes silently: wrapper DLLs replace
 * ddraw.dll for the whole container session (Wine's own quartz video renderer uses ddraw too, and several games play
 * best with the builtin one), so the user decides, once per shortcut.
 *
 * Triggers: the game exe imports / names ddraw (static scan, no debug logging needed), or Wine prints an
 * `err:ddraw` line (the default WINEDEBUG keeps `err+ddraw`).
 */
object DDrawAdvisor {
    const val WRAPPER = "cnc-ddraw"
    private const val ASKED = "ddrawAsked"
    private val NEEDLES = listOf("directdrawcreate", "ddraw.dll")

    /** True when [exe] mentions DirectDraw (import table or a GetProcAddress/LoadLibrary string). */
    @JvmStatic
    fun usesDirectDraw(exe: File?): Boolean = findText(exe, NEEDLES) != null

    /** The first of the lower case ASCII [needles] (at most 32 characters) found in [exe], ignoring case. */
    internal fun findText(exe: File?, needles: List<String>): String? {
        if (exe == null || !exe.isFile) return null
        val patterns = needles.map { it.toByteArray(Charsets.US_ASCII) }
        return try {
            RandomAccessFile(exe, "r").use { f ->
                val limit = minOf(f.length(), 48L shl 20)
                val buf = ByteArray(1 shl 20)
                var pos = 0L
                var carry = 0
                while (pos < limit) {
                    val n = f.read(buf, carry, minOf(buf.size - carry, (limit - pos).toInt()))
                    if (n <= 0) break
                    val len = carry + n
                    for (i in 0 until len) {
                        val c = buf[i].toInt()
                        buf[i] = (if (c in 65..90) c + 32 else c).toByte()
                    }
                    patterns.forEachIndexed { i, pattern -> if (indexOf(buf, len, pattern) >= 0) return needles[i] }
                    carry = minOf(32, len)
                    System.arraycopy(buf, len - carry, buf, 0, carry)
                    pos += n
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun indexOf(buf: ByteArray, len: Int, needle: ByteArray): Int {
        outer@ for (i in 0..len - needle.size) {
            for (j in needle.indices) if (buf[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    @JvmStatic
    fun currentWrapper(container: Container, shortcut: Shortcut?): String {
        val config = shortcut?.getExtra("dxwrapperConfig", container.getDXWrapperConfig()) ?: container.getDXWrapperConfig()
        return config.split(',').firstOrNull { it.trim().startsWith("ddrawrapper=") }?.substringAfter('=')?.trim() ?: "none"
    }

    /** Whether the user should be offered a wrapper now: no wrapper chosen and not asked before for this shortcut. */
    @JvmStatic
    fun shouldAsk(container: Container, shortcut: Shortcut?): Boolean {
        if (shortcut == null || shortcut.getExtra(ASKED) == "1") return false
        return currentWrapper(container, shortcut).lowercase() in setOf("none", "wined3d", "")
    }

    @JvmStatic
    fun markAsked(shortcut: Shortcut) {
        shortcut.putExtra(ASKED, "1")
        shortcut.saveData()
    }

    /** Stores cnc-ddraw in the shortcut's own wrapper config (takes effect at the next start). */
    @JvmStatic
    fun apply(container: Container, shortcut: Shortcut) {
        val config = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig())
        val out = ArrayList<String>()
        var found = false
        for (token in config.split(',').filter { it.isNotBlank() }) {
            if (token.trim().startsWith("ddrawrapper=")) { out += "ddrawrapper=$WRAPPER"; found = true } else out += token.trim()
        }
        if (!found) out += "ddrawrapper=$WRAPPER"
        shortcut.putExtra("dxwrapperConfig", out.joinToString(","))
        shortcut.putExtra(ASKED, "1")
        shortcut.saveData()
    }
}
