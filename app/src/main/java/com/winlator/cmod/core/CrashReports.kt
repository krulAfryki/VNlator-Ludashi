package com.winlator.cmod.core

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import com.winlator.cmod.widget.LogView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Keeps why the app itself died. A Java exception is written when it happens; native crashes, hangs and "out of
 * memory" are read from Android's own record at the next start (Android 11 and newer). The files are in
 * logs/app-crashes and go along with "Share logs".
 */
object CrashReports {
    private const val TAG = "CrashReports"
    private const val KEEP = 12
    private const val MAX_TRACE = 4 shl 20
    private const val PREFS = "crash_reports"

    /** The logs of games are found by "_date_time"; these names must not look like that. */
    private fun stamp(ms: Long) = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(ms))

    @JvmStatic
    fun folder(context: Context) = File(LogView.getLogsRoot(context), "app-crashes")

    @JvmStatic
    fun install(context: Context) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { failed, error ->
            try {
                write(context, "app-crash-${stamp(System.currentTimeMillis())}-java.txt",
                    (header(context) + "thread: ${failed.name}\n" + Log.getStackTraceString(error)).toByteArray())
            } catch (e: Throwable) { Log.w(TAG, "not saved", e) }
            next?.uncaughtException(failed, error)
        }
        thread(name = "crash-reports", isDaemon = true) {
            try { collect(context) } catch (e: Throwable) { Log.w(TAG, "not collected", e) }
        }
    }

    private fun header(context: Context): String =
        "app: ${VnLogSession.buildText(context.packageManager.getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
            .metaData?.getString("com.winlator.cmod.ACTIONS_BUILD"))}\n" +
            "device: ${Build.MANUFACTURER} ${Build.MODEL} android=${Build.VERSION.RELEASE}\n"

    private fun write(context: Context, name: String, bytes: ByteArray) {
        val folder = folder(context)
        if (!folder.isDirectory && !folder.mkdirs()) return
        File(folder, name).writeBytes(bytes)
        folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
    }

    private fun exits(context: Context): List<ApplicationExitInfo> =
        if (Build.VERSION.SDK_INT < 30) emptyList()
        else context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 16)

    private fun collect(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getLong("seen", 0)
        val fresh = exits(context).filter { it.timestamp > seen }
        if (fresh.isEmpty()) return
        prefs.edit().putLong("seen", fresh.maxOf { it.timestamp }).apply()
        for (exit in fresh) {
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_CRASH -> "java"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "native"
                ApplicationExitInfo.REASON_ANR -> "hang"
                ApplicationExitInfo.REASON_LOW_MEMORY -> "memory"
                else -> continue
            }
            val base = "app-crash-${stamp(exit.timestamp)}-$kind-system"
            val trace = try { exit.traceInputStream?.use { input -> input.readUpTo(MAX_TRACE) } } catch (e: java.io.IOException) { null }
            write(context, "$base.txt", (header(context) + "process: ${exit.processName}\nreason: $kind status=${exit.status}\n" +
                "description: ${exit.description}\nmemory: pss=${exit.pss} kB rss=${exit.rss} kB\n").toByteArray())
            // A native crash comes as Android's binary tombstone, a hang as text.
            if (trace != null && trace.isNotEmpty()) write(context, base + if (kind == "native") ".tombstone.pb" else ".trace.txt", trace)
        }
    }

    private fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    /** Did the app die in native code at or after [sinceMs]? False when Android does not tell. */
    @JvmStatic
    fun nativeCrashSince(context: Context, sinceMs: Long): Boolean = Build.VERSION.SDK_INT >= 30 && try {
        exits(context).any { it.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && it.processName == context.packageName && it.timestamp >= sinceMs }
    } catch (e: RuntimeException) { false }
}
