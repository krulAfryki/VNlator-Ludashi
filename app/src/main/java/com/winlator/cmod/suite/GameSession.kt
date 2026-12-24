package com.winlator.cmod.suite

import android.content.Intent
import android.view.MotionEvent
import android.widget.Toast
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.AppUtils

/**
 * The suite's session of one game, as [XServerDisplayActivity] uses it: nothing it throws reaches the app.
 */
class GameSession private constructor(private val running: RunningGameImpl, private val session: SuiteSession) {
    fun start() {
        running.listen()
        // A session that cannot start would leave the game running with nobody to end it.
        if (!safe("start", false) { session.start(); true }) {
            Toast.makeText(running.activity, running.activity.getString(R.string.testsuite_failed, SuiteLoader.error.orEmpty()),
                Toast.LENGTH_LONG).show()
            running.end()
        }
    }

    fun bind(shortcut: Shortcut) = running.bind(shortcut)

    fun problem(text: String) = safe("problem", Unit) { session.problem(text) }
    fun ddrawFailure(reason: String) = safe("ddrawFailure", Unit) { session.ddrawFailure(reason) }
    fun screenTooSmall(screen: String, kind: String) = safe("screenTooSmall", Unit) { session.screenTooSmall(screen, kind) }

    fun guestExited(status: Int) {
        running.exitCode = status
        safe("guestExited", Unit) { session.guestExited() }
    }

    fun startFailed(reason: String) = safe("startFailed", Unit) { session.startFailed(reason) }

    /** The activity gives up before the game has anything to close: the app restarts and the run goes on. */
    fun abort(reason: String) {
        startFailed(reason)
        dispose()
        AppUtils.restartApplication(running.activity.applicationContext)
    }

    fun onExit() = safe("onExit", Unit) { session.onExit() }
    fun onBack() = safe("onBack", Unit) { session.onBack() }
    fun handleTouch(event: MotionEvent): Boolean = safe("handleTouch", false) { session.handleTouch(event) }
    val lastInputAt: Long get() = safe("lastInputAt", -1L) { session.lastInputAt }

    fun dispose() {
        PopupGuard.sink = null
        safe("dispose", Unit) { session.dispose() }
        running.release()
    }

    private fun <T> safe(what: String, fallback: T, block: () -> T): T =
        try { block() } catch (e: Throwable) { SuiteLoader.fail(what, e); fallback }

    companion object {
        /** The session of this activity, when it was started by the run that is going on. */
        @JvmStatic
        fun attach(activity: XServerDisplayActivity, intent: Intent): GameSession? {
            val runId = intent.getStringExtra(SuiteApi.EXTRA_RUN) ?: return null
            val path = intent.getStringExtra("shortcut_path") ?: return null
            val game = SuiteHostImpl.find(activity, path, intent.getIntExtra("container_id", 0)) ?: return null
            val suite = SuiteLoader.load(activity)?.suite
            var session: SuiteSession? = null
            val running = RunningGameImpl(activity, game)
            if (suite != null) try {
                session = suite.session(running, runId)
            } catch (e: Throwable) {
                SuiteLoader.fail("session", e)
            }
            if (session == null) {
                SuiteLoader.error?.let {
                    Toast.makeText(activity, activity.getString(R.string.testsuite_failed, it), Toast.LENGTH_LONG).show()
                }
                return null
            }
            val result = GameSession(running, session)
            // Until the suite says otherwise: nobody is there to answer a popup.
            PopupGuard.sink = { title, message -> result.problem("popup: $title: $message") }
            return result
        }
    }
}
