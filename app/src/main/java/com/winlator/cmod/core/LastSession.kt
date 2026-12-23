package com.winlator.cmod.core

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.ThemedAlertHost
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

    /** The game had DirectDraw loaded (or failed with it) / its exe only mentions it. */
    const val DDRAW_USED = "used"
    const val DDRAW_NAMED = "named"

    @JvmStatic
    fun isWorthTelling(durationMs: Long, missing: String?): Boolean =
        durationMs in 0 until QUICK_EXIT_MS || !missing.isNullOrEmpty()

    /** Called when the guest ended by itself. [missing] names a runtime the game asked for, or null. */
    @JvmStatic
    fun recordGuestExit(context: Context, game: String?, shortcut: Shortcut?, durationMs: Long, missing: String?, ddraw: String) {
        if (!isWorthTelling(durationMs, missing)) return
        val entry = JSONObject()
            .put("game", game.orEmpty())
            .put("shortcut", shortcut?.file?.path.orEmpty())
            .put("container", shortcut?.container?.id ?: 0)
            .put("seconds", durationMs / 1000)
            .put("missing", missing.orEmpty())
            .put("ddraw", ddraw)
        // commit(): the process exits right after the session.
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, entry.toString()).commit()
    }

    @JvmStatic
    fun showIfAny(activity: AppCompatActivity) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val text = prefs.getString(KEY, null) ?: return
        prefs.edit().remove(KEY).apply()
        val entry = try { JSONObject(text) } catch (e: org.json.JSONException) { return }
        val game = entry.optString("game").ifEmpty { activity.getString(R.string.vn_the_game) }
        val missing = entry.optString("missing")
        val settings = PreferenceManager.getDefaultSharedPreferences(activity)
        if (missing.isEmpty()) {
            val shortcut = findShortcut(activity, entry)
            if (shortcut != null) {
                val seconds = entry.optLong("seconds")
                val ddraw = entry.optString("ddraw")
                if (ddraw == DDRAW_USED && offerDDrawWrapper(activity, shortcut, game, seconds)) return
                if (offerNextSetup(activity, shortcut, game, seconds, ddraw == DDRAW_NAMED)) return
            }
        }
        val message = if (missing.isNotEmpty()) activity.getString(R.string.vn_session_missing, game, missing)
        else activity.getString(R.string.vn_session_quick_exit, game, entry.optLong("seconds"))
        val title = activity.getString(R.string.vn_session_ended_title)
        if (missing.isNotEmpty() || VnMediaDebug.isFullEnabled(settings)) return ThemedAlertHost.info(activity, title, message)
        ThemedAlertHost.confirm(activity, title, message, activity.getString(R.string.vn_session_enable_log), {
            settings.edit().putBoolean(VnMediaDebug.FULL_PREF_KEY, true).apply()
            Toast.makeText(activity, R.string.vn_session_log_enabled, Toast.LENGTH_LONG).show()
        }, false, activity.getString(R.string.ok))
    }

    private fun offerDDrawWrapper(activity: AppCompatActivity, shortcut: Shortcut, game: String, seconds: Long): Boolean {
        if (!DDrawAdvisor.shouldAsk(shortcut)) return false
        DDrawAdvisor.offer(activity, shortcut, activity.getString(R.string.vn_ddraw_quick_exit, game, seconds),
            activity.getString(R.string.vn_ddraw_use)) { Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show() }
        return true
    }

    private fun findShortcut(context: Context, entry: JSONObject): Shortcut? = try {
        val file = java.io.File(entry.optString("shortcut"))
        val container = ContainerManager(context).getContainerById(entry.optInt("container"))
        if (file.isFile && container != null) Shortcut(container, file) else null
    } catch (e: Exception) { null }

    /** False when every setup was tried: then the plain message with the debug log follows and the old settings return. */
    private fun offerNextSetup(activity: AppCompatActivity, shortcut: Shortcut, game: String, seconds: Long, mayUseDDraw: Boolean): Boolean {
        val file = com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut)
        val exe = ExeFile.read(file)
        if (exe?.kind == ExeFile.Kind.WIN16 || exe?.kind == ExeFile.Kind.DOS) return false
        val next = StartHelp.suggest(shortcut, exe)
        val protection = Protection.of(file)
        if (next == null) {
            StartHelp.giveUp(shortcut)
            if (mayUseDDraw && offerDDrawWrapper(activity, shortcut, game, seconds)) return true
            val reasons = StartHelp.otherReasons(activity, file, protection).trim()
            if (reasons.isEmpty()) return false
            ThemedAlertHost.info(activity, activity.getString(R.string.vn_session_ended_title), reasons)
            return true
        }
        ThemedAlertHost.confirm(activity, activity.getString(R.string.vn_session_ended_title),
            activity.getString(R.string.vn_start_quick_exit, game, seconds, StartHelp.describe(activity, next, exe)) +
                StartHelp.otherReasons(activity, file, protection),
            activity.getString(R.string.vn_start_try), {
                StartHelp.apply(shortcut, next, exe)
                Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show()
            }, false, activity.getString(R.string.vn_start_closed_myself))
        return true
    }
}
