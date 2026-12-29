package com.winlator.cmod.core

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * The log of one game session: writes guest output to the capped log file and, when a VN debug
 * switch is on, filters repeats, collects the [vnsummary] block and watches the Wine processes.
 */
class VnLogSession @Throws(IOException::class) constructor(private val context: Context, private val file: File, private val analyze: Boolean) {
    private val writer = VnLogWriter(file)
    private val filter = if (analyze) VnLogFilter() else null
    private val summary = if (analyze) VnLogSummary() else null
    private val startedAt = System.currentTimeMillis()
    private val sidecar = File(file.path.removeSuffix(".txt") + ".summary.txt")
    @Volatile private var closed = false
    @Volatile private var watcher: Thread? = null

    /** The game folder and exe, set by [VnDebugInfo] once known. */
    @Volatile var gameDir: File? = null

    init {
        current = this
        ProcessHelper.setLineGate(filter?.let { f -> ProcessHelper.LineGate(f::drop) })
        write(header(context))
        if (analyze) watcher = Thread(::watch, "VnLogWatch").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun flag(name: String) { summary?.flag(name) }

    /** See [VnLogSummary.findings]. */
    fun findings(): List<String> = summary?.findings().orEmpty()

    /** Logs one line; returns the lines to show on screen (none when it was suppressed). */
    fun write(line: String): List<String> {
        if (closed) return emptyList()
        try {
            val extra = summary?.observe(line)
            val out = ArrayList<String>(2)
            if (filter?.accept(line) != false) out.add(line)
            if (extra != null) out.add(VnLogText.redact(extra))
            for (l in out) writer.write(l)
            return out
        } catch (e: IOException) {
            // A full disk must not crash the game.
            Log.w(TAG, "cannot write the log", e)
            closed = true
            return emptyList()
        }
    }

    fun flush() {
        try { writer.flush() } catch (e: IOException) { Log.w(TAG, "flush", e) }
    }

    /** Appends engine logs and the summary and closes the file. Safe to call more than once. */
    @Synchronized
    fun close(reason: String) {
        if (closed) return
        watcher?.interrupt()
        val footer = ArrayList<String>()
        if (summary != null) {
            footer.addAll(engineLogs())
            footer.addAll(summary.render(reason, filter))
        }
        closed = true
        ProcessHelper.setLineGate(null)
        try {
            writer.close(footer)
            sidecar.delete()
        } catch (e: IOException) {
            Log.w(TAG, "close", e)
        }
    }

    private fun engineLogs(): List<String> {
        val dir = gameDir ?: return emptyList()
        val out = ArrayList<String>()
        try {
            for (log in VnLogGame.engineLogs(dir, startedAt)) {
                out.add("[vnengine] --- end of ${log.relativeTo(dir).path} (changed during this run)")
                for (line in VnLogGame.tail(log)) out.add("[vnengine] $line")
            }
        } catch (e: IOException) {
            out.add("[vnengine] unreadable: ${e.message}")
        }
        return out
    }

    /** Rewritten often, so a session that dies with the app still has its summary. */
    private fun saveSidecar() {
        val s = summary ?: return
        try {
            sidecar.writeText((engineLogs() + s.render("still running (or the app was killed)", filter)).joinToString("\n", postfix = "\n"))
        } catch (e: IOException) {
            Log.w(TAG, "summary", e)
        }
    }

    private fun watch() {
        val proc = VnLogProc()
        val ticksPerSecond = try { Os.sysconf(OsConstants._SC_CLK_TCK) } catch (e: Exception) { 100L }
        val known = HashMap<Int, Pair<String, Long>>()
        var gameSeenAt = 0L
        var reports = 0
        var idleReported = false
        var step = 0
        try {
            while (!closed) {
                Thread.sleep(2000)
                step++
                val now = System.currentTimeMillis()
                val processes = proc.windowsProcesses()
                for (p in processes) {
                    if (p.pid !in known && p.name.lowercase() !in VnLogProc.SYSTEM) {
                        emit("[vnproc] start ${p.name} pid=${p.pid}")
                        known[p.pid] = p.name to now
                        if (gameSeenAt == 0L) gameSeenAt = now
                    }
                }
                val alive = processes.mapTo(HashSet()) { it.pid }
                for ((pid, info) in known.entries.filter { it.key !in alive }) {
                    emit("[vnproc] exit ${info.first} pid=$pid after ${(now - info.second) / 1000}s")
                    known.remove(pid)
                    if (known.isEmpty()) emit("[vnproc] no Windows program is running any more")
                }
                // No window after 30 s and again after 90 s: say what the threads are doing.
                val age = if (gameSeenAt == 0L) 0 else (now - gameSeenAt) / 1000
                if (summary?.windowShownByGame == false && ((reports == 0 && age >= 30) || (reports == 1 && age >= 90))) {
                    reports++
                    emit("[vnproc] no game window after ${age}s")
                    summary.flag("no-window")
                    threads(proc, known, ticksPerSecond)
                }
                // A window exists but nothing runs: most likely a hang.
                if (!idleReported && summary?.windowShownByGame == true && step % 15 == 0 && known.isNotEmpty() && isIdle(proc, known.keys, ticksPerSecond)) {
                    idleReported = true
                    emit("[vnproc] the game used no CPU for 3 s (idle menu, or hung)")
                    threads(proc, known, ticksPerSecond)
                }
                if (step % 7 == 0) saveSidecar()
                flush()
            }
        } catch (e: InterruptedException) {
            // Session closed.
        }
    }

    private fun isIdle(proc: VnLogProc, pids: Set<Int>, ticksPerSecond: Long): Boolean {
        val before = pids.associateWith { pid -> proc.threads(pid).sumOf { it.ticks } }
        Thread.sleep(3000)
        return pids.all { pid -> proc.threads(pid).sumOf { it.ticks } - before.getValue(pid) <= ticksPerSecond / 50 }
    }

    private fun threads(proc: VnLogProc, known: Map<Int, Pair<String, Long>>, ticksPerSecond: Long) {
        val before = known.keys.associateWith { proc.threads(it) }
        Thread.sleep(2000)
        for ((pid, info) in known.entries.take(6))
            for (line in VnLogProc.report(info.first, pid, before.getValue(pid), proc.threads(pid), 2.0, ticksPerSecond))
                emit("[vnproc] $line")
    }

    private fun emit(line: String) = ProcessHelper.emitDebugLine(line)

    companion object {
        private const val TAG = "VnLogSession"

        @Volatile
        @JvmStatic
        var current: VnLogSession? = null
            private set

        /** The game ended by itself with [status]. */
        @JvmStatic
        fun guestExited(status: Int) {
            current?.close("the program exited, status $status")
        }

        /** The user or the app ends the session. */
        @JvmStatic
        fun finish(reason: String) {
            current?.close(reason)
        }

        /** "[vn] ..." first line: app, CI build, commit, patch set, device. */
        fun header(context: Context): String {
            val info = try {
                @Suppress("DEPRECATION")
                val app = context.packageManager.getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
                val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
                "app=$version ${buildText(app.metaData?.getString("com.winlator.cmod.ACTIONS_BUILD"))}"
            } catch (e: Exception) {
                "app=?"
            }
            val patches = try { VnUpdates.source(context).label() } catch (e: Exception) { "?" }
            val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE
            return "[vn] $info patches=$patches device=${Build.MANUFACTURER} ${Build.MODEL} soc=$soc android=${Build.VERSION.RELEASE}"
        }

        /** "v1:branch:sha:run:attempt" from the manifest. */
        fun buildText(value: String?): String {
            val f = value?.split(':').orEmpty()
            return if (f.size >= 4 && f[0] == "v1") "build=#${f[3]} branch=${f[1]} commit=${f[2].take(7)}" else "build=local"
        }
    }
}
