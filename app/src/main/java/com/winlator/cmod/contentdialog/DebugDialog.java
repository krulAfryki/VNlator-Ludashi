package com.winlator.cmod.contentdialog;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;

import com.winlator.cmod.R;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.UnitUtils;
import com.winlator.cmod.widget.LogView;

import java.io.IOException;

public class DebugDialog extends ContentDialog implements Callback<String> {
    private final LogView logView;
    private android.app.Activity hostActivity;
    private static boolean paused = false;
    private final com.winlator.cmod.core.VnLogSession session;
    private final com.winlator.cmod.ui.DebugLogState composeState = new com.winlator.cmod.ui.DebugLogState();
    private View composeOverlay;
    @Override public void show() {
        if (composeOverlay != null) return;
        android.app.Activity activity = hostActivity;
        composeOverlay = com.winlator.cmod.ui.DebugLogDialogHost.show(activity, composeState, () -> composeOverlay = null);
    }
    @Override public void dismiss() {
        if (composeOverlay != null && composeOverlay.getParent() instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) composeOverlay.getParent()).removeView(composeOverlay);
        composeOverlay = null;
        super.dismiss();
    }
    @Override public boolean isShowing() { return composeOverlay != null && composeOverlay.getParent() != null; }


    public DebugDialog(@NonNull Context context) {
        super(context, R.layout.debug_dialog);
        hostActivity = (android.app.Activity) context;
        setIcon(R.drawable.icon_debug);
        setTitle(context.getString(R.string.logs));
        logView = findViewById(R.id.LogView);
        
        logView.getLayoutParams().width = (int)UnitUtils.dpToPx(UnitUtils.pxToDp(AppUtils.getScreenWidth()) * 0.7f);

       // findViewById(R.id.BTCancel).setVisibility(View.GONE);

        LinearLayout llBottomBarPanel = findViewById(R.id.LLBottomBarPanel);
        llBottomBarPanel.setVisibility(View.VISIBLE);

        View toolbarView = LayoutInflater.from(context).inflate(R.layout.debug_toolbar, llBottomBarPanel, false);
        toolbarView.findViewById(R.id.BTClear).setOnClickListener((v) -> logView.clear());
        toolbarView.findViewById(R.id.BTPause).setOnClickListener((v) -> {
            setPaused(!paused);
            ((ImageButton)v).setImageResource(getPaused() ? R.drawable.icon_play : R.drawable.icon_pause);
        });
        llBottomBarPanel.addView(toolbarView);
        android.content.SharedPreferences preferences = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        boolean analyze = com.winlator.cmod.core.VnMediaDebug.isEnabled(preferences)
                || com.winlator.cmod.core.VnMediaDebug.isFullEnabled(preferences);
        try {
            session = new com.winlator.cmod.core.VnLogSession(context.getApplicationContext(), LogView.getLogFile(context), analyze);
        }
        catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    // A media debug log is thousands of lines per second. Posting one UI task and flushing the
    // file once per line kept the main thread (which also handles touch/mouse input) and the CPU
    // busy, so lines are batched: at most one UI update and one file flush per BATCH_MS.
    private static final long BATCH_MS = 150;
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.ArrayList<String> pendingLines = new java.util.ArrayList<>();
    private boolean uiUpdatePosted = false;
    private boolean flushScheduled = false;
    private final Runnable uiUpdate = () -> {
        java.util.ArrayList<String> batch;
        synchronized (pendingLines) {
            batch = new java.util.ArrayList<>(pendingLines);
            pendingLines.clear();
            uiUpdatePosted = false;
        }
        composeState.appendAll(batch);
    };
    private final Runnable flushTask = this::flushNow;
    private static final java.util.concurrent.ScheduledExecutorService flusher =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "DebugLogFlush");
                thread.setDaemon(true);
                return thread;
            });

    @Override
    public void call(final String line) {
        java.util.List<String> shown = session.write(line);
        if (!getPaused() && !shown.isEmpty()) {
            synchronized (pendingLines) {
                pendingLines.addAll(shown);
                // Only the last lines are kept on screen anyway.
                if (pendingLines.size() > 4000) pendingLines.subList(0, pendingLines.size() - 2000).clear();
                if (!uiUpdatePosted) {
                    uiUpdatePosted = true;
                    mainHandler.postDelayed(uiUpdate, BATCH_MS);
                }
            }
        }
        synchronized (this) {
            if (!flushScheduled) {
                flushScheduled = true;
                flusher.schedule(flushTask, BATCH_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
            }
        }
    }

    private void flushNow() {
        synchronized (this) {
            flushScheduled = false;
        }
        session.flush();
    }

    public static void setPaused(boolean cond) {
        paused = cond;
    }
    
    public static boolean getPaused() {
        return paused;
    }
}

