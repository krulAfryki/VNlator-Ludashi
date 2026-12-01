package com.winlator.cmod.core;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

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
 * records the hash of the applied set, so the copy only happens once per patch set. The first
 * time a file is replaced its original is kept in .vn_originals and restored when a later set
 * no longer patches it. The set comes from {@link VnUpdates#source}: APK assets or a newer download.
 */
public final class WinePatchOverlay {
    private static final String TAG = "WinePatchOverlay";
    private static final String ASSET_ROOT = "wine_patches";
    private static final String BINARY_PATCH_ROOT = "wine_binary_patches";
    private static final String MARKER = ".vn_patches";
    private static final String ORIGINALS = ".vn_originals";

    private WinePatchOverlay() {}

    public static void apply(Context context, WineInfo wineInfo) {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return;
        File runtimeDir = new File(wineInfo.path);
        if (!runtimeDir.isDirectory()) return;

        // Patched DLLs come from the APK or from a newer downloaded set (Settings → Update Wine patches).
        VnUpdates.Source source = VnUpdates.source(context);
        String base = ASSET_ROOT + "/" + wineInfo.identifier();
        String binaryPatchAsset = BINARY_PATCH_ROOT + "/" + wineInfo.identifier() + ".json";
        AssetManager assets = context.getAssets();
        try {
            List<String> files = source.list(base);
            String binaryPatches = readAsset(assets, binaryPatchAsset);
            File originals = new File(runtimeDir, ORIGINALS);
            List<String> backedUp = new ArrayList<>();
            listFiles(originals, "", backedUp);
            if (files.isEmpty() && binaryPatches == null && backedUp.isEmpty()) return;

            String fingerprint = fingerprint(source, base, files, binaryPatches);
            File marker = new File(runtimeDir, MARKER);
            String applied = marker.isFile() ? FileUtils.readString(marker) : null;
            if (applied != null && fingerprint.equals(applied.trim())) return;

            // A DLL no longer in the set gets its original back.
            for (String relative : backedUp) {
                if (files.contains(relative)) continue;
                File target = new File(runtimeDir, relative);
                File partial = new File(target.getPath() + ".part");
                java.nio.file.Files.copy(new File(originals, relative).toPath(), partial.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                replace(partial, target);
                new File(originals, relative).delete();
                Log.i(TAG, "Restored original " + relative);
            }
            for (String relative : files) {
                File target = new File(runtimeDir, relative);
                File parent = target.getParentFile();
                if (parent != null) parent.mkdirs();
                File backup = new File(originals, relative);
                if (target.isFile() && !backup.exists()) {
                    backup.getParentFile().mkdirs();
                    java.nio.file.Files.copy(target.toPath(), backup.toPath());
                }
                File partial = new File(target.getPath() + ".part");
                try (InputStream in = source.open(base + "/" + relative);
                     OutputStream out = new java.io.FileOutputStream(partial)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                }
                replace(partial, target);
                Log.i(TAG, "Applied " + relative + " to " + wineInfo.identifier() + " from " + source.label());
            }

            if (binaryPatches != null) applyBinaryPatches(runtimeDir, new JSONObject(binaryPatches));
            FileUtils.writeString(marker, fingerprint);
        }
        catch (Exception e) {
            Log.e(TAG, "Unable to apply Wine patch overlay for " + wineInfo.identifier(), e);
        }
    }

    private static void listFiles(File dir, String relative, List<String> out) {
        File[] children = new File(dir, relative).listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = relative.isEmpty() ? child.getName() : relative + "/" + child.getName();
            if (child.isDirectory()) listFiles(dir, rel, out); else out.add(rel);
        }
    }

    /**
     * Binary patches for files we cannot rebuild from source in CI (e.g. the Android-built
     * unix-side .so files). Each patch is applied only when the file's SHA-256 matches the
     * exact original build, and the result must match the expected patched SHA-256.
     */
    private static void applyBinaryPatches(File runtimeDir, JSONObject root) throws Exception {
        JSONArray patches = root.getJSONArray("patches");
        for (int i = 0; i < patches.length(); i++) {
            JSONObject patch = patches.getJSONObject(i);
            File target = new File(runtimeDir, patch.getString("file"));
            if (!target.isFile()) continue;

            byte[] data = java.nio.file.Files.readAllBytes(target.toPath());
            String current = sha256(data);
            if (current.equalsIgnoreCase(patch.getString("sha256_patched"))) continue;
            if (!current.equalsIgnoreCase(patch.getString("sha256"))) {
                Log.w(TAG, "Skipping binary patch for " + target + ": unknown build " + current);
                continue;
            }

            JSONArray edits = patch.getJSONArray("edits");
            for (int j = 0; j < edits.length(); j++) {
                JSONObject edit = edits.getJSONObject(j);
                int offset = edit.getInt("offset");
                byte[] from = hex(edit.getString("from")), to = hex(edit.getString("to"));
                for (int k = 0; k < from.length; k++)
                    if (data[offset + k] != from[k]) throw new IOException("Unexpected bytes in " + target);
                System.arraycopy(to, 0, data, offset, to.length);
            }
            if (!sha256(data).equalsIgnoreCase(patch.getString("sha256_patched")))
                throw new IOException("Patched hash mismatch for " + target);

            File partial = new File(target.getPath() + ".part");
            java.nio.file.Files.write(partial.toPath(), data);
            replace(partial, target);
            Log.i(TAG, "Binary-patched " + target + ": " + patch.optString("reason"));
        }
    }

    private static void replace(File partial, File target) throws IOException {
        partial.setReadable(true, false);
        partial.setExecutable(true, false);
        if (!partial.renameTo(target)) {
            partial.delete();
            throw new IOException("Unable to replace " + target);
        }
    }

    private static String readAsset(AssetManager assets, String path) {
        try (InputStream in = assets.open(path)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        }
        catch (IOException e) {
            return null;
        }
    }

    private static byte[] hex(String text) {
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    private static String sha256(byte[] data) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) hex.append(String.format("%02x", b & 0xff));
        return hex.toString();
    }

    private static String fingerprint(VnUpdates.Source source, String base, List<String> files, String binaryPatches) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        if (binaryPatches != null) digest.update(binaryPatches.getBytes(StandardCharsets.UTF_8));
        java.util.Collections.sort(files);
        for (String relative : files) {
            digest.update(relative.getBytes(StandardCharsets.UTF_8));
            try (InputStream in = source.open(base + "/" + relative)) {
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
