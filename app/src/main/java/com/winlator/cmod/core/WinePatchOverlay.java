package com.winlator.cmod.core;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Overlays patched Wine builtin DLLs (built in CI from wine-patches/) onto an installed runtime.
 *
 * Assets live under wine_patches/<runtime identifier>/<path inside the runtime>, e.g.
 * wine_patches/wine-11.9-arm64ec/lib/wine/i386-windows/quartz.dll. A marker file in the runtime
 * records the hash of the applied set, so the copy only happens once per patch set.
 */
public final class WinePatchOverlay {
    private static final String TAG = "WinePatchOverlay";
    private static final String ASSET_ROOT = "wine_patches";
    private static final String MARKER = ".vn_patches";

    private WinePatchOverlay() {}

    public static void apply(Context context, WineInfo wineInfo) {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return;
        File runtimeDir = new File(wineInfo.path);
        if (!runtimeDir.isDirectory()) return;

        String base = ASSET_ROOT + "/" + wineInfo.identifier();
        AssetManager assets = context.getAssets();
        try {
            List<String> files = new ArrayList<>();
            list(assets, base, "", files);
            if (files.isEmpty()) return;

            String fingerprint = fingerprint(assets, base, files);
            File marker = new File(runtimeDir, MARKER);
            String applied = marker.isFile() ? FileUtils.readString(marker) : null;
            if (applied != null && fingerprint.equals(applied.trim())) return;

            for (String relative : files) {
                File target = new File(runtimeDir, relative);
                File parent = target.getParentFile();
                if (parent != null) parent.mkdirs();
                File partial = new File(target.getPath() + ".part");
                try (InputStream in = assets.open(base + "/" + relative);
                     OutputStream out = new java.io.FileOutputStream(partial)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                }
                if (!partial.renameTo(target)) {
                    partial.delete();
                    throw new IOException("Unable to replace " + target);
                }
                Log.i(TAG, "Applied " + relative + " to " + wineInfo.identifier());
            }
            FileUtils.writeString(marker, fingerprint);
        }
        catch (Exception e) {
            Log.e(TAG, "Unable to apply Wine patch overlay for " + wineInfo.identifier(), e);
        }
    }

    private static void list(AssetManager assets, String base, String relative, List<String> out) throws IOException {
        String path = relative.isEmpty() ? base : base + "/" + relative;
        String[] children = assets.list(path);
        if (children == null || children.length == 0) {
            if (!relative.isEmpty()) out.add(relative);
            return;
        }
        for (String child : children)
            list(assets, base, relative.isEmpty() ? child : relative + "/" + child, out);
    }

    private static String fingerprint(AssetManager assets, String base, List<String> files) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String relative : files) {
            digest.update(relative.getBytes(StandardCharsets.UTF_8));
            try (InputStream in = assets.open(base + "/" + relative)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }
}
