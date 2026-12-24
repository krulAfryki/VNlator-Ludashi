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
    /** Experimental rebuilt unix libraries (.github/scripts/build-wine-unix.sh), used only on request. */
    private static final String UNIX_ROOT = "wine_unix";
    private static final String MARKER = ".vn_patches";
    private static final String ORIGINALS = ".vn_originals";

    private static volatile String status;

    private WinePatchOverlay() {}

    /** One "[patches] ..." line about the last {@link #apply} for the game log, or null when there was nothing to do. */
    public static String status() {
        return status;
    }

    public static void apply(Context context, WineInfo wineInfo, boolean unixLibs) {
        status = null;
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return;
        File runtimeDir = new File(wineInfo.path);
        if (!runtimeDir.isDirectory()) return;

        // Patched DLLs come from the APK or from a newer downloaded set (Settings → Update Wine patches).
        VnUpdates.Source source = VnUpdates.source(context);
        String base = ASSET_ROOT + "/" + wineInfo.identifier();
        String binaryPatchAsset = BINARY_PATCH_ROOT + "/" + wineInfo.identifier() + ".json";
        AssetManager assets = context.getAssets();
        String label = source.label();
        try {
            List<String> files = source.list(base);
            String binaryPatches = readAsset(assets, binaryPatchAsset);
            File originals = new File(runtimeDir, ORIGINALS);
            List<String> backedUp = new ArrayList<>();
            listFiles(originals, "", backedUp);
            // An interrupted backup is not an original.
            for (java.util.Iterator<String> it = backedUp.iterator(); it.hasNext(); ) {
                String relative = it.next();
                if (!relative.endsWith(".part")) continue;
                new File(originals, relative).delete();
                it.remove();
            }
            // Rebuilt unix libraries replace exactly the build they were made for; otherwise (and when
            // switched off) the "no longer in the set" step below gives the original back.
            java.util.Map<String, String> unixFiles = new java.util.HashMap<>();
            String unixRoot = UNIX_ROOT + "/" + wineInfo.identifier();
            String unixManifest = unixLibs ? readAsset(assets, unixRoot + "/manifest.json") : null;
            if (unixManifest != null) {
                JSONArray entries = new JSONObject(unixManifest).getJSONArray("files");
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject entry = entries.getJSONObject(i);
                    String relative = entry.getString("file");
                    File original = new File(originals, relative);
                    if (!original.isFile()) original = new File(runtimeDir, relative);
                    if (original.isFile() && sha256(java.nio.file.Files.readAllBytes(original.toPath()))
                            .equalsIgnoreCase(entry.getString("sha256")))
                        unixFiles.put(relative, entry.getString("sha256_new"));
                }
            }
            if (files.isEmpty() && unixFiles.isEmpty() && binaryPatches == null && backedUp.isEmpty()) return;

            String fingerprint = fingerprint(source, base, files, binaryPatches);
            if (!unixFiles.isEmpty()) fingerprint += "+unix" + new java.util.TreeMap<>(unixFiles).values();
            files = new ArrayList<>(files);
            files.addAll(unixFiles.keySet());
            File marker = new File(runtimeDir, MARKER);
            String applied = marker.isFile() ? FileUtils.readString(marker) : null;
            // Marker: the fingerprint, then one line per runtime file of an unknown build.
            if (applied != null && applied.trim().split("\n")[0].equals(fingerprint)) {
                String[] lines = applied.trim().split("\n");
                status = statusLine(label, "up to date", files.size(), new ArrayList<>(),
                        java.util.Arrays.asList(lines).subList(1, lines.length));
                return;
            }

            List<String> failed = new ArrayList<>();
            List<String> unknown = new ArrayList<>();
            // A DLL no longer in the set gets its original back.
            for (String relative : backedUp) {
                if (files.contains(relative)) continue;
                try {
                    File target = new File(runtimeDir, relative);
                    File partial = new File(target.getPath() + ".part");
                    java.nio.file.Files.copy(new File(originals, relative).toPath(), partial.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    replace(partial, target);
                    new File(originals, relative).delete();
                    Log.i(TAG, "Restored original " + relative);
                }
                catch (Exception e) {
                    Log.e(TAG, "Unable to restore " + relative, e);
                    failed.add(relative + " (" + e.getMessage() + ")");
                }
            }
            int count = 0;
            for (String relative : files) {
                try {
                    File target = new File(runtimeDir, relative);
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    File backup = new File(originals, relative);
                    if (target.isFile() && !backup.exists()) backUp(target, backup);
                    File partial = new File(target.getPath() + ".part");
                    try (InputStream in = unixFiles.containsKey(relative) ? assets.open(unixRoot + "/" + relative)
                                 : source.open(base + "/" + relative);
                         OutputStream out = new java.io.FileOutputStream(partial)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
                    }
                    replace(partial, target);
                    count++;
                    Log.i(TAG, "Applied " + relative + " to " + wineInfo.identifier() + " from " + label);
                }
                catch (Exception e) {
                    Log.e(TAG, "Unable to apply " + relative, e);
                    failed.add(relative + " (" + e.getMessage() + ")");
                }
            }

            if (binaryPatches != null) {
                try {
                    applyBinaryPatches(runtimeDir, new JSONObject(binaryPatches), unknown);
                }
                catch (Exception e) {
                    Log.e(TAG, "Unable to apply the binary patches", e);
                    failed.add("binary patch (" + e.getMessage() + ")");
                }
            }
            status = statusLine(label, "applied", count, failed, unknown);
            // Without the marker a failed set is tried again at the next start.
            if (failed.isEmpty()) {
                StringBuilder text = new StringBuilder(fingerprint);
                for (String file : unknown) text.append('\n').append(file);
                FileUtils.writeString(marker, text.toString());
            }
        }
        catch (Exception e) {
            Log.e(TAG, "Unable to apply Wine patch overlay for " + wineInfo.identifier(), e);
            status = "[patches] " + label + ": FAILED: " + e.getMessage();
        }
    }

    static String statusLine(String label, String verb, int files, List<String> failed, List<String> unknown) {
        StringBuilder line = new StringBuilder("[patches] ").append(label).append(": ").append(files)
                .append(" files ").append(verb);
        if (!failed.isEmpty()) line.append(", FAILED: ").append(String.join(", ", failed));
        if (!unknown.isEmpty()) line.append(", unknown build (binary patch skipped): ").append(String.join(", ", unknown));
        return line.toString();
    }

    /** The backup is renamed into place: a copy cut short must never be taken for the original. */
    static void backUp(File target, File backup) throws IOException {
        File parent = backup.getParentFile();
        if (parent != null) parent.mkdirs();
        File partial = new File(backup.getPath() + ".part");
        java.nio.file.Files.copy(target.toPath(), partial.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        if (!partial.renameTo(backup)) {
            partial.delete();
            throw new IOException("Unable to back up " + target);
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
    private static void applyBinaryPatches(File runtimeDir, JSONObject root, List<String> unknown) throws Exception {
        JSONArray patches = root.getJSONArray("patches");
        // Patches can be chained on one file: a file in any state they produce is not an unknown build.
        java.util.Set<String> known = new java.util.HashSet<>();
        for (int i = 0; i < patches.length(); i++) {
            JSONObject patch = patches.getJSONObject(i);
            for (String key : new String[] {"sha256", "sha256_patched"})
                known.add(patch.getString("file") + " " + patch.getString(key).toLowerCase(java.util.Locale.ROOT));
        }
        for (int i = 0; i < patches.length(); i++) {
            JSONObject patch = patches.getJSONObject(i);
            File target = new File(runtimeDir, patch.getString("file"));
            if (!target.isFile()) continue;

            byte[] data = java.nio.file.Files.readAllBytes(target.toPath());
            String current = sha256(data);
            if (current.equalsIgnoreCase(patch.getString("sha256_patched"))) continue;
            if (!current.equalsIgnoreCase(patch.getString("sha256"))) {
                String file = patch.getString("file");
                if (!known.contains(file + " " + current)) {
                    Log.w(TAG, "Skipping binary patch for " + target + ": unknown build " + current);
                    if (!unknown.contains(file)) unknown.add(file);
                }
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
            // The manifest already has the hash; reading about 50 MB of DLLs at every start is not needed.
            String known = source.sha256(base + "/" + relative);
            if (known != null) {
                digest.update(known.getBytes(StandardCharsets.UTF_8));
                continue;
            }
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
