package com.winlator.cmod.services;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.winlator.cmod.MainActivity;
import com.winlator.cmod.R;
import com.winlator.cmod.core.ProcessHelper;

import java.util.concurrent.atomic.AtomicBoolean;

public class NotificationService extends Service {
    private static final String TAG = "WinlatorNotification";
    public static final String ACTION_EXIT = "com.winlator.cmod.action.EXIT";
    private static boolean isRunning = false;
    private final AtomicBoolean exiting = new AtomicBoolean(false);
    public static PowerManager.WakeLock wakeLock = null;

    public static boolean isRunning() {
        return isRunning;
    }

    /**
     * Keeps the process in the foreground group while a game is loaded: without the service Android
     * ends a game in the background like any cached app. MainActivity starts it, but a home-screen or
     * launcher shortcut opens the game without it. True if this call started it.
     */
    public static boolean startKeepAlive(android.content.Context context) {
        if (isRunning) return false;
        // Without the permission the service stops itself before startForeground, which Android punishes.
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        ContextCompat.startForegroundService(context, new Intent(context, NotificationService.class));
        return true;
    }

    /** Ends what {@link #startKeepAlive} began. A stop before startForeground has run would crash the app, so it waits for that. */
    public static void stopKeepAlive(android.content.Context context) {
        final android.content.Context app = context.getApplicationContext();
        final Intent service = new Intent(app, NotificationService.class);
        if (isRunning) app.stopService(service);
        else new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> app.stopService(service), 3000);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Handle Exit before checking the notification permission. The action must still
        // work when the user has disabled notifications after the service started.
        if (intent != null && ACTION_EXIT.equals(intent.getAction())) {
            exitApplication();
            return START_NOT_STICKY;
        }
        if (exiting.get()) return START_NOT_STICKY;

        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }

        // Like the launcher icon: brings the app back as it is. CLEAR_TOP to MainActivity destroyed a running game.
        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent contentIntent = PendingIntent.getActivity(
                this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        PendingIntent exitPendingIntent = exitPendingIntent(this);

        Notification notification = new NotificationCompat.Builder(this, MainActivity.NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.winlator_mark)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.vn_notification_running))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(contentIntent)
                .addAction(R.drawable.icon_exit, getString(R.string.ui_exit), exitPendingIntent)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setOngoing(true)
                .build();

        startForeground(MainActivity.NOTIFICATION_ID, notification);
        isRunning = true;

        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        if (powerManager != null && wakeLock == null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Winlator::KeepAlive");
        }
        return START_NOT_STICKY;
    }

    public static PendingIntent exitPendingIntent(android.content.Context context) {
        return PendingIntent.getService(context, 1,
                new Intent(context, NotificationService.class).setAction(ACTION_EXIT),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void exitApplication() {
        if (!exiting.compareAndSet(false, true)) return;

        androidx.core.app.NotificationManagerCompat.from(this).cancel(com.winlator.cmod.XServerDisplayActivity.NOTIFICATION_ID);
        // Do not block the service main thread while terminating Wine processes.
        new Thread(() -> {
            try {
                ProcessHelper.terminateAllWineProcesses();
                long deadline = SystemClock.uptimeMillis() + 1500;
                while (SystemClock.uptimeMillis() < deadline
                        && !ProcessHelper.listRunningWineProcesses().isEmpty()) {
                    Thread.sleep(50);
                }
                ProcessHelper.killAllWineProcesses();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                ProcessHelper.killAllWineProcesses();
            } catch (Exception e) {
                Log.w(TAG, "Unable to stop all Wine processes cleanly", e);
            } finally {
                // Remove the persistent notification and all Winlator tasks before
                // terminating the app process, including when a game is active.
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
                ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
                if (manager != null) {
                    for (ActivityManager.AppTask task : manager.getAppTasks()) {
                        task.finishAndRemoveTask();
                    }
                }
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        }, "WinlatorNotificationExit").start();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        androidx.core.app.NotificationManagerCompat.from(this).cancel(com.winlator.cmod.XServerDisplayActivity.NOTIFICATION_ID);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        isRunning = false;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        android.os.Process.killProcess(android.os.Process.myPid());
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        isRunning = false;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
