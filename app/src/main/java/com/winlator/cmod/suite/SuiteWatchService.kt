package com.winlator.cmod.suite

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import com.winlator.cmod.R
import java.io.File

/**
 * The watchdog of a test run, in its own process (":testwatch"): shows the progress with a Stop button and starts the
 * app again when it died in the middle of a run. Android allows that from the background only with "display over other
 * apps"; without it the notification asks for a tap. What the run is comes from the suite ([TestSuite.watch]).
 */
class SuiteWatchService : Service() {
    /** When the watchdog must act: the app is gone, or alive and silent for long. */
    enum class Action { NOTHING, START, END_AND_START }

    private val handler = Handler(Looper.getMainLooper())
    private var restarts = 0
    private var lastRestart = 0L
    private var seenBeat = -1L
    private var seenAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val channel = NotificationChannel(CHANNEL, getString(R.string.testlab_title), NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION, notification(null, false))
        val state = watched()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state, false))
        if (intent?.action == ACTION_STOP) {
            val alive = appAlive()
            SuiteLoader.withSuite(this, Unit) { it.requestStop(alive) }
            if (!alive) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        handler.removeCallbacks(check)
        handler.postDelayed(check, INTERVAL_MS)
        return START_STICKY
    }

    private fun watched(): WatchState? = SuiteLoader.withSuite<WatchState?>(this, null) { it.watch() }

    private val check = object : Runnable {
        override fun run() {
            val state = watched()
            if (state == null || !state.active) {
                stopSelf()
                return
            }
            // Measured in uptime: a sleeping phone is not a hanging app.
            if (state.beat != seenBeat) { seenBeat = state.beat; seenAt = SystemClock.uptimeMillis() }
            val action = decide(SystemClock.uptimeMillis() - seenAt, appAlive())
            if (action == Action.END_AND_START) {
                Log.w(TAG, "the app no longer answers during a test run, ending it")
                SuiteLoader.withSuite(this@SuiteWatchService, Unit) { it.markStalled() }
                endApp()
                seenAt = SystemClock.uptimeMillis()
            }
            val dead = action != Action.NOTHING
            if (dead) restart()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(state, dead))
            handler.postDelayed(this, INTERVAL_MS)
        }
    }

    private fun restart() {
        val now = System.currentTimeMillis()
        // Once every few minutes at most; an app that cannot start at all must not be started for ever.
        if (now - lastRestart < 3 * 60_000L || restarts >= 30 || !Settings.canDrawOverlays(this)) return
        lastRestart = now
        restarts++
        Log.w(TAG, "the app is gone during a test run, starting it again")
        openIntent()?.let { startActivity(it) }
    }

    /** Every process of this app but this one: the app and the programs it started. */
    private fun endApp() {
        File("/proc").listFiles().orEmpty().forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            val uid = try { Os.stat(dir.path).st_uid } catch (e: ErrnoException) { return@forEach }
            if (uid == Process.myUid() && pid != Process.myPid()) Process.killProcess(pid)
        }
    }

    private fun openIntent(): Intent? =
        packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    private fun appAlive(): Boolean =
        getSystemService(ActivityManager::class.java).runningAppProcesses.orEmpty().any { it.processName == packageName }

    override fun onDestroy() {
        handler.removeCallbacks(check)
        super.onDestroy()
        // The suite stays loaded as long as this process lives; the next run takes the installed version.
        Process.killProcess(Process.myPid())
    }

    private fun notification(state: WatchState?, dead: Boolean): Notification {
        val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop = PendingIntent.getService(this, 1, Intent(this, SuiteWatchService::class.java).setAction(ACTION_STOP), immutable)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ab_gear_0011)
            .setContentTitle(getString(R.string.testlab_title))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (state != null) {
            builder.setContentText(if (dead) getString(R.string.testlab_watch_tap)
                else getString(R.string.testlab_watch_progress, state.done, state.total))
            builder.setProgress(state.total, state.done, false)
        }
        openIntent()?.let { builder.setContentIntent(PendingIntent.getActivity(this, 2, it, immutable)) }
        builder.addAction(Notification.Action.Builder(null, getString(R.string.testlab_stop), stop).build())
        return builder.build()
    }

    companion object {
        private const val TAG = "TestLab"
        private const val CHANNEL = "testlab"
        private const val NOTIFICATION = 7301
        private const val ACTION_STOP = "com.winlator.cmod.suite.STOP"
        private const val INTERVAL_MS = 30_000L
        private const val GONE_MS = 90_000L
        private const val SILENT_MS = 5 * 60_000L

        fun decide(silentMs: Long, appAlive: Boolean) = when {
            !appAlive && silentMs > GONE_MS -> Action.START
            appAlive && silentMs > SILENT_MS -> Action.END_AND_START
            else -> Action.NOTHING
        }

        fun start(context: Context) {
            val intent = Intent(context, SuiteWatchService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "no watchdog", e)
            }
        }

        fun stop(context: Context) { context.stopService(Intent(context, SuiteWatchService::class.java)) }
    }
}
