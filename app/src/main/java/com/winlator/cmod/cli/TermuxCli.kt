package com.winlator.cmod.cli

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Log
import androidx.preference.PreferenceManager
import com.winlator.cmod.core.VnLogSession
import com.winlator.cmod.core.VnUpdates
import com.winlator.cmod.core.VnWowBox64
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale

/**
 * Helpers of the switch-gated local Termux automation CLI: preference keys, auth token,
 * app/patch facts, the info file for client discovery and starting/stopping the service.
 * The token is written only to the app's private preferences and the local cli.json; it is
 * never logged or sent anywhere.
 */
object TermuxCli {
    private const val TAG = "TermuxCli"
    private const val INFO_DIR = "VNlator"
    private const val INFO_NAME = "cli.json"
    private val TOKEN_LOCK = Any()

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .getBoolean(TermuxCliCore.PREF, false)

    /** Configured port, or the default 47653 when the preference is missing or out of range. */
    @JvmStatic
    fun port(context: Context): Int {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        val value = try {
            prefs.getInt(TermuxCliCore.PREF_PORT, TermuxCliCore.DEFAULT_PORT)
        } catch (e: ClassCastException) {
            TermuxCliCore.DEFAULT_PORT
        }
        return if (value in 1024..65535) value else TermuxCliCore.DEFAULT_PORT
    }

    /** Random 16-byte token as 32 lowercase hex characters, generated once and persisted. */
    @JvmStatic
    fun token(context: Context): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        fun stored(): String? = prefs.getString(TermuxCliCore.PREF_TOKEN, null)?.takeIf { value ->
            value.length == 32 && value.all { it in '0'..'9' || it in 'a'..'f' }
        }
        stored()?.let { return it }
        synchronized(TOKEN_LOCK) {
            stored()?.let { return it }
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            val hex = bytes.joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xff) }
            prefs.edit().putString(TermuxCliCore.PREF_TOKEN, hex).commit()
            return hex
        }
    }

    fun constantTimeEquals(expected: String, provided: String?): Boolean {
        if (provided == null) return false
        return MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), provided.toByteArray(Charsets.UTF_8))
    }

    data class AppFacts(val build: String, val commit: String, val patches: String, val wowbox: String)

    fun appFacts(context: Context): AppFacts {
        val app = context.applicationContext
        val text = try {
            @Suppress("DEPRECATION")
            val raw = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA)
                .metaData?.getString("com.winlator.cmod.ACTIONS_BUILD")
            VnLogSession.buildText(raw)
        } catch (e: Exception) {
            VnLogSession.buildText(null)
        }
        val build = Regex("""build=#?(\S+)""").find(text)?.groupValues?.getOrNull(1).orEmpty().ifEmpty { "local" }
        val commit = Regex("""commit=(\S+)""").find(text)?.groupValues?.getOrNull(1).orEmpty()
        val patches = try { VnUpdates.source(app).label() } catch (e: Exception) { "" }
        val wowbox = try { VnWowBox64.label(app) } catch (e: Exception) { "" }
        return AppFacts(build, commit, patches, wowbox)
    }

    fun versionName(context: Context): String = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    } catch (e: Exception) {
        ""
    }

    @Suppress("DEPRECATION")
    fun versionCode(context: Context): Long = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong()
    } catch (e: Exception) {
        0L
    }

    /**
     * Whether starting an activity from this (background) service is likely to work. Android blocks
     * background activity starts unless the app is visible or holds the overlay permission, and a
     * blocked start still returns without an exception — so callers must not assume success.
     */
    @JvmStatic
    fun canStartActivity(context: Context): Boolean {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && android.provider.Settings.canDrawOverlays(app)) return true
        return try {
            val info = android.app.ActivityManager.RunningAppProcessInfo()
            android.app.ActivityManager.getMyMemoryState(info)
            // IMPORTANCE_FOREGROUND_SERVICE (125) does not allow starting activities; only a
            // genuinely foreground app (100) does. Anything else falls back to `am start`.
            info.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        } catch (e: Exception) {
            false
        }
    }

    /** Starts the foreground service when the switch is on; safe to call from activity startup. */
    @JvmStatic
    fun start(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) return
        try {
            val intent = Intent(app, TermuxCliService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(intent) else app.startService(intent)
        } catch (e: Exception) {
            Log.w(TAG, "cannot start service: ${e.javaClass.simpleName}")
        }
    }

    /** Stops the service and removes the discovery file (used when the switch is turned off). */
    @JvmStatic
    fun stop(context: Context) {
        val app = context.applicationContext
        try {
            app.stopService(Intent(app, TermuxCliService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "cannot stop service: ${e.javaClass.simpleName}")
        }
        deleteInfoFile()
    }

    fun infoFile(): File =
        File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), INFO_DIR), INFO_NAME)

    /** Folder below Download/VNlator/cli used by pull commands. */
    fun cliOutputDir(name: String): File =
        File(File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), INFO_DIR), "cli/$name")

    /** Writes Download/VNlator/cli.json atomically (`*.tmp` then rename). Never logs the token. */
    fun writeInfoFile(context: Context, port: Int) {
        val app = context.applicationContext
        try {
            val facts = appFacts(app)
            val json = TermuxCliCore.buildInfoJson(
                port, token(app), app.packageName, facts.build, facts.commit, facts.patches, System.currentTimeMillis()
            )
            val target = infoFile()
            val parent = target.parentFile ?: return
            if (!parent.isDirectory && !parent.mkdirs()) {
                Log.w(TAG, "cannot create ${parent.path}")
                return
            }
            val tmp = File(parent, "$INFO_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    Log.w(TAG, "cannot replace ${target.path}")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot write cli.json: ${e.javaClass.simpleName}")
        }
    }

    fun deleteInfoFile() {
        try {
            val target = infoFile()
            target.delete()
            File(target.parentFile, "$INFO_NAME.tmp").delete()
        } catch (e: Exception) {
            Log.w(TAG, "cannot delete cli.json: ${e.javaClass.simpleName}")
        }
    }
}
