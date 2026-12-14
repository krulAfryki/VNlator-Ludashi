package com.winlator.cmod.core;

import android.content.Context;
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
 * C:\vnprobe\vnprobe.exe (and the 64-bit vnprobe64.exe) and adds "VN Probe" / "VN Probe 64" shortcuts. The probe tests the Windows APIs
 * visual novels use and writes D:\vnprobe-log.txt (the Download folder).
 *
 * Copies again when the app or the downloaded set changes (marker = source + APK update time). Does nothing when
 * the APK has no probe bundled. The shortcut is created once; a user who deletes it keeps it deleted.
 */
public final class VnProbeInstaller {
    private static final String TAG = "VnProbeInstaller";
    private static final String ASSET_DIR = "vnprobe";
    private static final String MARKER = ".vnprobe_version";
    private static final String SHORTCUT_MARKER = ".vnprobe_shortcut";
    private static final String SHORTCUT64_MARKER = ".vnprobe64_shortcut";

    private VnProbeInstaller() {}

    public static void install(Context context, Container container) {
        if (context == null || container == null || container.getRootDir() == null) return;
        try {
            VnUpdates.Source source = VnUpdates.source(context);
            java.util.List<String> files = source.list(ASSET_DIR);
            if (files.isEmpty()) return;
            File target = new File(container.getRootDir(), ".wine/drive_c/vnprobe");
            String version = source.label() + "/" + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime;
            File marker = new File(target, MARKER);
            boolean current = marker.isFile() && version.equals(new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8).trim());
            if (!current) {
                copyFiles(source, files, target);
                Files.write(marker.toPath(), version.getBytes(StandardCharsets.UTF_8));
                Log.i(TAG, "VNprobe installed into " + target);
            }
            File desktop = container.getDesktopDir();
            addShortcut(target, desktop, SHORTCUT_MARKER, "vnprobe.exe", "VN Probe", "VN Probe (compatibility test)");
            // 64-bit build of the same probe (64-bit games take another Wine path); its own marker so
            // containers that already have the first shortcut get this one too.
            if (new File(target, "vnprobe64.exe").isFile())
                addShortcut(target, desktop, SHORTCUT64_MARKER, "vnprobe64.exe", "VN Probe 64", "VN Probe 64 (64-bit compatibility test)");
        }
        catch (Throwable e) {
            Log.w(TAG, "VNprobe install failed", e);
        }
    }

    private static void addShortcut(File target, File desktop, String markerName, String exe, String file, String name) throws Exception {
        File marker = new File(target, markerName);
        if (marker.exists() || !(desktop.isDirectory() || desktop.mkdirs())) return;
        String exec = "wine " + StringUtils.escapeFileDOSPath("C:\\vnprobe\\" + exe);
        String entry = "[Desktop Entry]\nName=" + name + "\nExec=" + exec + "\nType=Application\n\n[Extra Data]\n";
        Files.write(new File(desktop, file + ".desktop").toPath(), entry.getBytes(StandardCharsets.UTF_8));
        Files.write(marker.toPath(), new byte[0]);
    }

    private static void copyFiles(VnUpdates.Source source, java.util.List<String> files, File dir) throws Exception {
        byte[] buffer = new byte[64 * 1024];
        for (String relative : files) {
            File out = new File(dir, relative);
            File parent = out.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new java.io.IOException("cannot create " + parent);
            try (InputStream in = source.open(ASSET_DIR + "/" + relative); OutputStream os = new FileOutputStream(out)) {
                int n;
                while ((n = in.read(buffer)) > 0) os.write(buffer, 0, n);
            }
        }
    }
}
