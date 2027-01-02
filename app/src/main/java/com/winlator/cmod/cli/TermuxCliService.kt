package com.winlator.cmod.cli

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.winlator.cmod.R

/**
 * Foreground service of the switch-gated Termux automation CLI (Settings -> Logs -> "Termux
 * automation CLI", pref `termux_cli`, off by default). Only runs while the switch is on; hosts
 * the loopback HTTP server and maintains Download/VNlator/cli.json for the Termux client.
 */
class TermuxCliService : Service() {
    private var server: TermuxCliServer? = null
    private var boundPort = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, buildNotification(if (boundPort > 0) boundPort else TermuxCli.port(this)))
        if (!TermuxCli.isEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (server == null) startServer()
        if (server == null) {
            // The port could not be bound: do not keep an idle foreground service.
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startServer() {
        if (server != null) return
        val port = TermuxCli.port(this)
        val candidate = TermuxCliServer(this, port)
        if (candidate.start()) {
            server = candidate
            boundPort = port
            TermuxCli.writeInfoFile(this, port)
        } else {
            candidate.stop()
            server = null
        }
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        TermuxCli.deleteInfoFile()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL, getString(R.string.termux_cli_notification_title), NotificationManager.IMPORTANCE_LOW)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(port: Int): Notification {
        val immutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ab_gear_0011)
            .setContentTitle(getString(R.string.termux_cli_notification_title))
            .setContentText(getString(R.string.termux_cli_notification_text, port))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(Notification.PRIORITY_LOW)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) builder.setContentIntent(PendingIntent.getActivity(this, 3, launch, immutable))
        return builder.build()
    }

    companion object {
        private const val CHANNEL = "termux_cli"
        private const val NOTIFICATION_ID = 7302
    }
}
