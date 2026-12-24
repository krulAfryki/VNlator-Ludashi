package com.winlator.cmod.core;

import android.content.Context;
import android.os.Looper;
import androidx.preference.PreferenceManager;
import android.util.Log;

import com.winlator.cmod.container.Container;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Puts VNprobe (tools/vnprobe, built in CI into assets/vnprobe) into a container as
 * C:\vnprobe\vnprobe.exe (and the 64-bit vnprobe64.exe) and adds "VN Probe" / "VN Probe 64" shortcuts. The probe tests the Windows APIs
 * visual novels use and writes D:\vnprobe-log.txt (the Download folder).
 *
 * While Settings -> Logs -> "VN Probe shortcuts" is off, only the small helpers the app itself runs (vndisc.exe,
 * vnclip.exe, vnopen.exe) are installed and the probe with its test clips is removed.
 *
 * Copies again when the app, the downloaded set or that setting changes (marker = source + APK update time + mode).
 * Does nothing when the APK has no probe bundled.
 */
public final class VnProbeInstaller {
    private static final String TAG = "VnProbeInstaller";
    private static final String ASSET_DIR = "vnprobe";
    public static final String PREF_SHORTCUTS = "vn_probe_shortcuts";
    private static final String MARKER = ".vnprobe_version";
    private static final String SHORTCUT_MARKER = ".vnprobe_shortcut";
    private static final String SHORTCUT64_MARKER = ".vnprobe64_shortcut";

    private VnProbeInstaller() {}

    private static final List<String> HELPERS = java.util.Arrays.asList("vndisc.exe", "vnclip.exe", "vnopen.exe");
    private static final ExecutorService BACKGROUND = Executors.newSingleThreadExecutor();

    /** Installs the helpers at once; the big probe files are copied in the background when called on the UI thread. */
    public static void install(Context context, Container container) {
        if (context == null || container == null || container.getRootDir() == null) return;
        try {
            boolean full = PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_SHORTCUTS, false);
            VnUpdates.Source source = VnUpdates.source(context);
            List<String> files = source.list(ASSET_DIR);
            if (files.isEmpty()) return;
            File target = new File(container.getRootDir(), ".wine/drive_c/vnprobe");
            String version = source.label() + "/" + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime
                    + (full ? "/full" : "/helpers");
            File marker = new File(target, MARKER);
            boolean current = marker.isFile() && version.equals(new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim());
            if (!current) {
                List<String> helpers = new ArrayList<>(files);
                helpers.retainAll(HELPERS);
                synchronized (VnProbeInstaller.class) {
                    copyFiles(source, helpers, target);
                    if (!full) {
                        removeProbe(files, target);
                        writeMarker(marker, version);
                    }
                }
                if (full) {
                    Runnable rest = () -> {
                        synchronized (VnProbeInstaller.class) {
                            try {
                                copyFiles(source, files, target);
                                writeMarker(marker, version);
                                Log.i(TAG, "VNprobe installed into " + target);
                            }
                            catch (Throwable e) {
                                Log.w(TAG, "VNprobe install failed", e);
                            }
                        }
                    };
                    if (Looper.myLooper() == Looper.getMainLooper()) BACKGROUND.execute(rest);
                    else rest.run();
                }
            }
            applyShortcuts(context, container, target, files);
        }
        catch (Throwable e) {
            Log.w(TAG, "VNprobe install failed", e);
        }
    }

    private static void writeMarker(File marker, String version) throws java.io.IOException {
        File parent = marker.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new java.io.IOException("cannot create " + parent);
        Files.write(marker.toPath(), version.getBytes(StandardCharsets.UTF_8));
    }

    /** Removes everything of the probe but the helpers (files of older sets in media/ included). */
    static void removeProbe(List<String> files, File target) {
        for (String relative : files) {
            if (!HELPERS.contains(relative)) new File(target, relative).delete();
        }
        deleteTree(new File(target, "media"));
    }

    private static void deleteTree(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        file.delete();
    }

    /** Desktop shortcuts for the probes exist only while Settings -> Logs -> "VN Probe shortcuts" is on. */
    private static void applyShortcuts(Context context, Container container, File target, List<String> files) throws Exception {
        File desktop = container.getDesktopDir();
        if (PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_SHORTCUTS, false)) {
            addShortcut(target, desktop, "vnprobe.exe", "VN Probe", "VN Probe (compatibility test)");
            if (files.contains("vnprobe64.exe"))
                addShortcut(target, desktop, "vnprobe64.exe", "VN Probe 64", "VN Probe 64 (64-bit compatibility test)");
        }
        else {
            new File(desktop, "VN Probe.desktop").delete();
            new File(desktop, "VN Probe 64.desktop").delete();
            new File(target, SHORTCUT_MARKER).delete();
            new File(target, SHORTCUT64_MARKER).delete();
        }
    }

    /** Installs or removes the probe and its shortcuts in every container (called when the setting changes). */
    public static void setShortcuts(Context context, boolean enabled) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_SHORTCUTS, enabled).apply();
        try {
            for (Container container : new com.winlator.cmod.container.ContainerManager(context).getContainers())
                install(context, container);
        }
        catch (Throwable e) {
            Log.w(TAG, "probe shortcuts update failed", e);
        }
    }

    private static void addShortcut(File target, File desktop, String exe, String file, String name) throws Exception {
        if (!(desktop.isDirectory() || desktop.mkdirs())) return;
        String exec = "wine " + StringUtils.escapeFileDOSPath("C:\\vnprobe\\" + exe);
        String entry = "[Desktop Entry]\nName=" + name + "\nExec=" + exec + "\nType=Application\n\n[Extra Data]\n";
        Files.write(new File(desktop, file + ".desktop").toPath(), entry.getBytes(StandardCharsets.UTF_8));
    }

    /** Each file is written to .part and renamed: the guest may start one while the others are copied. */
    private static void copyFiles(VnUpdates.Source source, List<String> files, File dir) throws Exception {
        byte[] buffer = new byte[64 * 1024];
        for (String relative : files) {
            File out = new File(dir, relative);
            File parent = out.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new java.io.IOException("cannot create " + parent);
            File partial = new File(out.getPath() + ".part");
            try (InputStream in = source.open(ASSET_DIR + "/" + relative); OutputStream os = new FileOutputStream(partial)) {
                int n;
                while ((n = in.read(buffer)) > 0) os.write(buffer, 0, n);
            }
            if (!partial.renameTo(out)) {
                partial.delete();
                throw new java.io.IOException("cannot replace " + out);
            }
        }
    }
}
