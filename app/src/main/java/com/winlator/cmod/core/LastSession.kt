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

    /** How often a game crashed after it had started; from the second time on another emulator setting is offered. */
    private const val CRASHES = "crashes"
    private const val LOCALE_ASKED = "localeAsked"

    @JvmStatic
    @JvmOverloads
    fun isWorthTelling(durationMs: Long, missing: String?, crash: CrashWatch.Kind? = null, message: String? = null): Boolean =
        durationMs in 0 until QUICK_EXIT_MS || !missing.isNullOrEmpty() || crash != null || message?.let { GameMessage.kindOf(it) ?: GameMessage.readable(it) } != null

    /**
     * Called when the guest ended by itself, or the user left after a [crash]. [missing] names a runtime the game asked
     * for, or null; [locale] is the one the game ran with; [message] is what the game itself said before it closed.
     */
    @JvmStatic
    fun recordGuestExit(context: Context, game: String?, shortcut: Shortcut?, durationMs: Long, missing: String?, ddraw: String,
                        crash: CrashWatch.Kind?, locale: String?, message: String?, notStarted: String? = null) {
        if (notStarted == null && !isWorthTelling(durationMs, missing, crash, message)) return
        val entry = JSONObject()
            .put("game", game.orEmpty())
            .put("shortcut", shortcut?.file?.path.orEmpty())
            .put("container", shortcut?.container?.id ?: 0)
            .put("seconds", durationMs / 1000)
            .put("missing", missing.orEmpty())
            .put("ddraw", ddraw)
            .put("crash", crash?.name.orEmpty())
            .put("locale", locale.orEmpty())
            .put("message", message.orEmpty())
            .put("notStarted", notStarted.orEmpty())
            .put("desktop", shortcut == null)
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
        // Nothing of the game ran, so no setting of the game can help.
        val notStarted = entry.optString("notStarted")
        if (notStarted.isNotEmpty()) return ThemedAlertHost.info(activity, activity.getString(R.string.vn_session_ended_title),
            activity.getString(R.string.vn_ls_not_started, notStarted))
        val said = entry.optString("message")
        val cause = GameMessage.kindOf(said)
        GameMessage.readable(said)?.let { if (offerJapaneseLocale(activity, findShortcut(activity, entry), game, it, entry.optString("locale"))) return }
        // The game says why it closed: another emulator setting would not help.
        if (missing.isEmpty() && cause != null) return ThemedAlertHost.info(activity, activity.getString(R.string.vn_session_ended_title),
            activity.getString(R.string.vn_message_said, game, said) + "\n\n" + activity.getString(cause.advice))
        // Only a garbled message, but the Japanese locale is on already or was declined: the session was fine. So was a
        // desktop that stayed open: what crashed in it was one of the programs run there, and the user saw that.
        if (missing.isEmpty() && (entry.optString("crash").isEmpty() || entry.optBoolean("desktop"))
            && entry.optLong("seconds") >= QUICK_EXIT_MS / 1000) return
        if (missing.isEmpty()) {
            val shortcut = findShortcut(activity, entry)
            if (shortcut != null) {
                val seconds = entry.optLong("seconds")
                val ddraw = entry.optString("ddraw")
                val crash = CrashWatch.Kind.entries.firstOrNull { it.name == entry.optString("crash") }
                if (crash == CrashWatch.Kind.INVALID_PARAMETER && offerWesternLocale(activity, shortcut, game, entry.optString("locale"))) return
                if (crash != null && seconds >= QUICK_EXIT_MS / 1000) return tellCrash(activity, shortcut, game, seconds, crash)
                if (ddraw == DDRAW_USED && offerDDrawWrapper(activity, shortcut, game, seconds)) return
                if (offerNextSetup(activity, shortcut, game, seconds, ddraw == DDRAW_NAMED)) return
            }
        }
        val message = if (missing.isNotEmpty()) activity.getString(R.string.vn_session_missing, game, missing)
        else if (entry.optBoolean("desktop")) activity.getString(R.string.vn_session_desktop_quick_exit, entry.optLong("seconds"))
        else activity.getString(R.string.vn_session_quick_exit, game, entry.optLong("seconds"))
        val title = activity.getString(R.string.vn_session_ended_title)
        if (missing.isNotEmpty() || VnMediaDebug.isFullEnabled(settings)) return ThemedAlertHost.info(activity, title, message)
        ThemedAlertHost.confirm(activity, title, message, activity.getString(R.string.vn_session_enable_log), {
            settings.edit().putBoolean(VnMediaDebug.FULL_PREF_KEY, true).apply()
            Toast.makeText(activity, R.string.vn_session_log_enabled, Toast.LENGTH_LONG).show()
        }, false, activity.getString(R.string.ok))
    }

    /** English versions of some games stop in the C library under the Japanese locale (seen with If My Heart Had Wings). */
    private fun offerWesternLocale(activity: AppCompatActivity, shortcut: Shortcut, game: String, locale: String): Boolean {
        if (!locale.startsWith("ja_")) return false
        ThemedAlertHost.confirm(activity, activity.getString(R.string.vn_crash_title), activity.getString(R.string.vn_crash_locale, game),
            activity.getString(R.string.vn_start_try), {
                shortcut.putExtra("lc_all", "en_US.UTF-8")
                shortcut.saveData()
                Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show()
            }, false, activity.getString(R.string.cancel))
        return true
    }

    /** The game's Japanese messages came out as Western characters; [text] is what it said. */
    private fun offerJapaneseLocale(activity: AppCompatActivity, shortcut: Shortcut?, game: String, text: String, locale: String): Boolean {
        if (shortcut == null || locale.startsWith("ja_") || shortcut.getExtra(LOCALE_ASKED) == "1") return false
        shortcut.putExtra(LOCALE_ASKED, "1") // once per game: a wrong label or two may be all there is
        shortcut.saveData()
        ThemedAlertHost.confirm(activity, activity.getString(R.string.vn_locale_title), activity.getString(R.string.vn_locale_garbled, game, text),
            activity.getString(R.string.vn_start_try), {
                shortcut.putExtra("lc_all", "ja_JP.UTF-8")
                shortcut.saveData()
                Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show()
            }, false, activity.getString(R.string.cancel))
        return true
    }

    /** The game had started and crashed later. One crash changes nothing; a second one offers another emulator setting. */
    private fun tellCrash(activity: AppCompatActivity, shortcut: Shortcut, game: String, seconds: Long, crash: CrashWatch.Kind) {
        val crashes = (shortcut.getExtra(CRASHES).toIntOrNull() ?: 0) + 1
        shortcut.putExtra(CRASHES, crashes.toString())
        shortcut.saveData()
        val title = activity.getString(R.string.vn_crash_title)
        val after = if (seconds < 120) activity.getString(R.string.vn_crash_seconds, seconds) else activity.getString(R.string.vn_crash_minutes, seconds / 60)
        val message = activity.getString(R.string.vn_crash_message, game, after, activity.getString(when (crash) {
            CrashWatch.Kind.MEMORY -> R.string.vn_crash_memory
            CrashWatch.Kind.INVALID_PARAMETER -> R.string.vn_crash_parameter
            CrashWatch.Kind.INSTRUCTION -> R.string.vn_crash_instruction
            CrashWatch.Kind.STACK -> R.string.vn_crash_stack
            CrashWatch.Kind.OTHER -> R.string.vn_crash_other
        }))
        val exe = ExeFile.read(com.winlator.cmod.ui.library.GameStatsLoader.resolveExeFile(shortcut))
        val next = if (crashes >= 2) StartHelp.suggest(shortcut, exe) else null
        if (next != null) return ThemedAlertHost.confirm(activity, title,
            message + "\n\n" + activity.getString(R.string.vn_crash_again, StartHelp.describe(activity, next, exe)),
            activity.getString(R.string.vn_start_try), {
                StartHelp.apply(shortcut, next, exe)
                Toast.makeText(activity, R.string.vn_start_again, Toast.LENGTH_LONG).show()
            }, false, activity.getString(R.string.vn_crash_keep))
        val settings = PreferenceManager.getDefaultSharedPreferences(activity)
        val hint = message + "\n\n" + activity.getString(R.string.vn_crash_first)
        if (VnMediaDebug.isFullEnabled(settings)) return ThemedAlertHost.info(activity, title, hint)
        ThemedAlertHost.confirm(activity, title, hint, activity.getString(R.string.vn_session_enable_log), {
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
