package com.winlator.cmod.core

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import org.json.JSONObject

/**
 * Remembers why a game session ended, because the app restarts itself after every session and
 * nothing shown before that survives. [MainActivity] shows it once in the library.
 */
object LastSession {
    private const val PREFS = "last_session"
    private const val KEY = "ended"

    /** A game that is gone this fast most likely did not start. */
    const val QUICK_EXIT_MS = 20_000L

    @JvmStatic
    fun isWorthTelling(durationMs: Long, missing: String?): Boolean =
        durationMs in 0 until QUICK_EXIT_MS || !missing.isNullOrEmpty()

    /** Called when the guest ended by itself. [missing] names a runtime the game asked for, or null. */
    @JvmStatic
    fun recordGuestExit(context: Context, game: String?, shortcut: Shortcut?, durationMs: Long, missing: String?) {
        if (!isWorthTelling(durationMs, missing)) return
        val entry = JSONObject()
            .put("game", game.orEmpty())
            .put("shortcut", shortcut?.file?.path.orEmpty())
            .put("container", shortcut?.container?.id ?: 0)
            .put("seconds", durationMs / 1000)
            .put("missing", missing.orEmpty())
        // commit(): the process exits right after the session.
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, entry.toString()).commit()
    }

    @JvmStatic
    fun showIfAny(activity: Activity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val text = prefs.getString(KEY, null) ?: return
        prefs.edit().remove(KEY).apply()
        val entry = try { JSONObject(text) } catch (e: org.json.JSONException) { return }
        val game = entry.optString("game").ifEmpty { activity.getString(R.string.vn_the_game) }
        val missing = entry.optString("missing")
        val settings = PreferenceManager.getDefaultSharedPreferences(activity)
        if (missing.isEmpty()) {
            val shortcut = findShortcut(activity, entry)
            if (shortcut != null && offerNextSetup(activity, shortcut, game, entry.optLong("seconds"))) return
        }
        val message = if (missing.isNotEmpty()) activity.getString(R.string.vn_session_missing, game, missing)
        else activity.getString(R.string.vn_session_quick_exit, game, entry.optLong("seconds"))
        val dialog = android.app.AlertDialog.Builder(activity)
            .setTitle(R.string.vn_session_ended_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
        if (missing.isEmpty() && !VnMediaDebug.isFullEnabled(settings)) {
            dialog.setNeutralButton(R.string.vn_session_enable_log) { _, _ ->
                settings.edit().putBoolean(VnMediaDebug.FULL_PREF_KEY, true).apply()
                Toast.makeText(activity, R.string.vn_session_log_enabled, Toast.LENGTH_LONG).show()
            }
        }
        dialog.show()
    }

    private fun findShortcut(context: Context, entry: JSONObject): Shortcut? = try {
        val file = java.io.File(entry.optString("shortcut"))
        val container = ContainerManager(context).getContainerById(entry.optInt("container"))
        if (file.isFile && container != null) Shortcut(container, file) else null
    } catch (e: Exception) { null }

    /** False when every setup was tried: then the plain message with the debug log follows and the old settings return. */
    private fun offerNextSetup(activity: Activity, shortcut: Shortcut, game: String, seconds: Long): Boolean {
        val exe = ExeFile.read(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
        if (exe?.kind == ExeFile.Kind.WIN16 || exe?.kind == ExeFile.Kind.DOS) return false
        val next = StartHelp.suggest(shortcut, exe)
        val protection = Protection.of(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
        if (next == null) {
            StartHelp.giveUp(shortcut)
            if (protection == null) return false
            android.app.AlertDialog.Builder(activity).setTitle(R.string.vn_session_ended_title)
                .setMessage(activity.getString(protection.text, protection.label)).setPositiveButton(android.R.string.ok, null).show()
            return true
        }
        android.app.AlertDialog.Builder(activity)
            .setTitle(R.string.vn_session_ended_title)
            .setMessage(activity.getString(R.string.vn_start_quick_exit, game, seconds, StartHelp.describe(activity, next, exe)) +
                (protection?.let { "\n\n" + activity.getString(it.text, it.label) } ?: ""))
            .setPositiveButton(R.string.vn_start_try) { _, _ ->
                StartHelp.apply(shortcut, next, exe)
                Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(R.string.vn_start_closed_myself, null)
            .show()
        return true
    }
}
