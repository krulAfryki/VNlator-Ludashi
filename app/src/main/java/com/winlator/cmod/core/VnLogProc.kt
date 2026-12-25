package com.winlator.cmod.core

import java.io.File
import java.util.Locale

/** Reads the Wine processes and their threads from /proc (only our own are visible). No Android code. */
class VnLogProc(private val root: File = File("/proc")) {
    data class Proc(val pid: Int, val name: String)
    data class Thread(val tid: Int, val name: String, val state: Char, val ticks: Long, val wchan: String, val system: Long = 0)

    private fun read(file: File): String? = try { file.readText() } catch (e: Exception) { null }

    /** Processes whose command is a Windows program. */
    fun windowsProcesses(): List<Proc> = root.listFiles().orEmpty().mapNotNull { dir ->
        val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
        val command = read(File(dir, "cmdline"))?.substringBefore('\u0000')?.trim() ?: return@mapNotNull null
        if (!command.lowercase(Locale.ROOT).endsWith(".exe")) return@mapNotNull null
        Proc(pid, command.substringAfterLast('\\').substringAfterLast('/'))
    }

    fun threads(pid: Int): List<Thread> = File(root, "$pid/task").listFiles().orEmpty().mapNotNull { task ->
        val stat = read(File(task, "stat")) ?: return@mapNotNull null
        parseStat(stat, read(File(task, "wchan"))?.trim().orEmpty())
    }

    companion object {
        /** Wine's own services; everything else counts as the game or its helpers. */
        val SYSTEM = setOf("explorer.exe", "services.exe", "winedevice.exe", "plugplay.exe", "svchost.exe", "rpcss.exe", "wineboot.exe",
            "winemenubuilder.exe", "winhandler.exe", "conhost.exe", "start.exe", "tabtip.exe", "wfm.exe", "vnclip.exe", "wineconsole.exe")

        fun parseStat(stat: String, wchan: String): Thread? {
            val open = stat.indexOf('(')
            val close = stat.lastIndexOf(')')
            if (open < 0 || close < open || close + 2 >= stat.length) return null
            val tid = stat.substring(0, open).trim().toIntOrNull() ?: return null
            val fields = stat.substring(close + 2).trim().split(' ')
            if (fields.size < 13) return null
            val system = fields[12].toLongOrNull() ?: return null
            val ticks = (fields[11].toLongOrNull() ?: return null) + system
            return Thread(tid, stat.substring(open + 1, close), fields[0].first(), ticks, if (wchan == "0") "" else wchan, system)
        }

        /**
         * One report of a process from two samples [seconds] apart: its CPU use, the busy threads and
         * a verdict (spinning, idle, working).
         */
        fun report(name: String, pid: Int, before: List<Thread>, after: List<Thread>, seconds: Double, ticksPerSecond: Long): List<String> {
            val old = before.associateBy { it.tid }
            val use = after.map { it to (it.ticks - (old[it.tid]?.ticks ?: it.ticks)) * 100.0 / (ticksPerSecond * seconds) }
                .sortedByDescending { it.second }
            val total = use.sumOf { it.second }
            val top = use.firstOrNull()?.second ?: 0.0
            val verdict = when {
                top > 70 -> "one thread spinning or very busy"
                total < 3 -> "idle: waiting on something (file, event, deadlock or a hidden dialog)"
                else -> "working"
            }
            val out = ArrayList<String>()
            out.add(String.format(Locale.US, "%s pid=%d threads=%d cpu=%.0f%% of one core: %s", name, pid, after.size, total, verdict))
            for ((t, percent) in use.take(8))
                out.add(String.format(Locale.US, "  tid=%d %s state=%c cpu=%.0f%%%s", t.tid, t.name, t.state, percent,
                    if (t.wchan.isNotEmpty()) " wchan=${t.wchan}" else ""))
            return out
        }
    }
}
