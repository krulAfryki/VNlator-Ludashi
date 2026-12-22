package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.winhandler.WinHandler;

import java.io.File;

/**
 * Starts vnclip.exe (tools/vnprobe/vnclip), which copies the game's clipboard text to Android while the
 * "share Android clipboard" setting is on.
 */
public final class GuestClipboard {
    private static final String HELPER = "C:\\vnprobe\\vnclip.exe";

    private GuestClipboard() {}

    /** May be called before winhandler is ready: the command is queued until it is. */
    public static void start(Context context, WinHandler winHandler, Container container) {
        if (winHandler == null || container == null || container.getRootDir() == null) return;
        if (!PreferenceManager.getDefaultSharedPreferences(context).getBoolean("share_android_clipboard", false)) return;
        if (!new File(container.getRootDir(), ".wine/drive_c/vnprobe/vnclip.exe").isFile()) {
            Log.i("GuestClipboard", "No vnclip.exe: update Wine patches & VN Probe");
            return;
        }
        winHandler.exec("\"" + HELPER + "\"");
    }
}
