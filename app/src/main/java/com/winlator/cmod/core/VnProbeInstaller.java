package com.winlator.cmod.core;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import com.winlator.cmod.container.Container;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Puts VNprobe (tools/vnprobe, built in CI into assets/vnprobe) into a container as
 * C:\vnprobe\vnprobe.exe and adds a "VN Probe" shortcut. The probe tests the Windows APIs
 * visual novels use and writes D:\vnprobe-log.txt (the Download folder).
 *
 * Copies again only when the app was updated (marker = APK update time). Does nothing when
 * the APK has no probe bundled. The shortcut is created once; a user who deletes it keeps it deleted.
 */
public final class VnProbeInstaller {
    private static final String TAG = "VnProbeInstaller";
    private static final String ASSET_DIR = "vnprobe";
    private static final String MARKER = ".vnprobe_version";
    private static final String SHORTCUT_MARKER = ".vnprobe_shortcut";

    private VnProbeInstaller() {}

    public static void install(Context context, Container container) {
        if (context == null || container == null || container.getRootDir() == null) return;
        try {
            AssetManager assets = context.getAssets();
            String[] top = assets.list(ASSET_DIR);
            if (top == null || top.length == 0) return;
            File target = new File(container.getRootDir(), ".wine/drive_c/vnprobe");
            String version = String.valueOf(context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime);
            File marker = new File(target, MARKER);
            boolean current = marker.isFile() && version.equals(new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim());
            if (!current) {
                copyDir(assets, ASSET_DIR, target);
                Files.write(marker.toPath(), version.getBytes(StandardCharsets.UTF_8));
                Log.i(TAG, "VNprobe installed into " + target);
            }
            File shortcutMarker = new File(target, SHORTCUT_MARKER);
            File desktop = container.getDesktopDir();
            if (!shortcutMarker.exists() && (desktop.isDirectory() || desktop.mkdirs())) {
                String exec = "wine " + StringUtils.escapeFileDOSPath("C:\\vnprobe\\vnprobe.exe");
                String entry = "[Desktop Entry]\nName=VN Probe (compatibility test)\nExec=" + exec + "\nType=Application\n\n[Extra Data]\n";
                Files.write(new File(desktop, "VN Probe.desktop").toPath(), entry.getBytes(StandardCharsets.UTF_8));
                Files.write(shortcutMarker.toPath(), new byte[0]);
            }
        }
        catch (Throwable e) {
            Log.w(TAG, "VNprobe install failed", e);
        }
    }

    private static void copyDir(AssetManager assets, String assetPath, File dir) throws Exception {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("cannot create " + dir);
        String[] names = assets.list(assetPath);
        if (names == null) return;
        byte[] buffer = new byte[64 * 1024];
        for (String name : names) {
            String child = assetPath + "/" + name;
            String[] sub = assets.list(child);
            if (sub != null && sub.length > 0) {
                copyDir(assets, child, new File(dir, name));
                continue;
            }
            try (InputStream in = assets.open(child); OutputStream out = new FileOutputStream(new File(dir, name))) {
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
        }
    }
}
