package com.winlator.cmod.core

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.contents.D7VKManager
import com.winlator.cmod.ui.ThemedAlertHost
import java.io.File
import java.io.RandomAccessFile

/**
 * Offers a DirectDraw wrapper for a DirectDraw game that does not work ([DDrawWatch] notices that). Nothing changes
 * silently: a wrapper replaces ddraw.dll for the whole container session (Wine's own quartz video renderer uses ddraw
 * too, and several games play best with the builtin one), so the user picks one, or none.
 */
object DDrawAdvisor {
    const val NONE = "none"
    /** The bundled wrappers, the best guess first. */
    val WRAPPERS = listOf("cnc-ddraw", "dd7to9", "d7vk")
    /** Wrappers (or "none") this shortcut was already asked about, i.e. that did not work. */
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

    /** "none" for everything that means Wine's own DirectDraw. */
    @JvmStatic
    fun normalize(wrapper: String?): String =
        wrapper?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() !in setOf(NONE, "wined3d", "null") } ?: NONE

    internal fun wrapperIn(config: String): String =
        normalize(config.split(',').firstOrNull { it.trim().startsWith("ddrawrapper=") }?.substringAfter('='))

    /** [config] (a "key=value,…" wrapper configuration) with another DirectDraw wrapper. */
    internal fun withWrapper(config: String, wrapper: String): String =
        (config.split(',').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("ddrawrapper=") } + "ddrawrapper=$wrapper")
            .joinToString(",")

    private fun config(shortcut: Shortcut) = shortcut.getExtra("dxwrapperConfig", shortcut.container.dxWrapperConfig)

    @JvmStatic
    fun currentWrapper(shortcut: Shortcut): String = wrapperIn(config(shortcut))

    // Before 2026-12-23 this was "1": asked about cnc-ddraw without knowing whether anything was wrong.
    private fun asked(shortcut: Shortcut): Set<String> = shortcut.getExtra(ASKED).split(' ').filter { it.isNotEmpty() && it != "1" }.toSet()

    /** Whether to offer (another) wrapper: once for every wrapper the game was run with. */
    @JvmStatic
    fun shouldAsk(shortcut: Shortcut?): Boolean = shortcut != null && currentWrapper(shortcut) !in asked(shortcut)

    /** What to offer in place of [current], and which of it to select: the first one not known to fail. */
    internal fun choices(current: String, asked: Set<String>): Pair<List<String>, Int> {
        val list = (WRAPPERS + NONE).filter { it != current }
        return list to maxOf(0, list.indexOfFirst { it !in asked })
    }

    /** The popup. [reason] is one sentence about what is wrong; [onPicked] runs after a wrapper was stored. */
    @JvmStatic
    fun offer(activity: AppCompatActivity, shortcut: Shortcut, reason: String, confirmLabel: String, onPicked: Runnable) {
        val current = currentWrapper(shortcut)
        val (wrappers, selected) = choices(current, asked(shortcut) + current)
        shortcut.putExtra(ASKED, (asked(shortcut) + current).joinToString(" "))
        shortcut.saveData()
        val advice = if (current == NONE) activity.getString(R.string.vn_ddraw_advice)
        else activity.getString(R.string.vn_ddraw_advice_other, label(activity, current))
        ThemedAlertHost.pick(activity, activity.getString(R.string.vn_ddraw_title), "$reason $advice",
            wrappers.map { ThemedAlertHost.Choice(label(activity, it), describe(activity, it)) }, selected,
            confirmLabel, activity.getString(R.string.vn_ddraw_keep)) { index ->
            shortcut.putExtra("dxwrapperConfig", withWrapper(config(shortcut), wrappers[index]))
            shortcut.saveData()
            ProcessHelper.emitDebugLine("[ddraw] chosen: ${wrappers[index]}")
            onPicked.run()
        }
    }

    private fun label(context: Context, wrapper: String): String =
        if (wrapper == NONE) context.getString(R.string.vn_ddraw_none) else D7VKManager.getWrapperLabel(wrapper)

    private fun describe(context: Context, wrapper: String): String = when (wrapper) {
        "cnc-ddraw" -> context.getString(R.string.vn_ddraw_cnc)
        "dd7to9" -> context.getString(R.string.vn_ddraw_dd7to9)
        "d7vk" -> context.getString(R.string.vn_ddraw_d7vk)
        NONE -> context.getString(R.string.vn_ddraw_none_note)
        else -> ""
    }
}
