package com.winlator.cmod.core;

import android.content.Context;
import android.content.res.AssetManager;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Wine patches and VNprobe without an app rebuild.
 *
 * CI publishes the patched Wine DLLs and VNprobe of the latest build as assets of the rolling
 * GitHub release {@link #RELEASE_TAG} (public, no login): vn-patches-manifest.json (build number, commit,
 * SHA-256 of every file) and vn-patches.zip (same layout as the APK assets: wine_patches/...,
 * vnprobe/...). {@link #update} downloads them on request, verifies every hash and stores them in
 * files/vn_updates. {@link #source} then returns whichever is newer, the download or the files
 * bundled in the APK (assets carry the same manifest), for WinePatchOverlay and VnProbeInstaller.
 *
 * Network: only github.com (and its download host) when the user taps the update button.
 */
public final class VnUpdates {
    private static final String TAG = "VnUpdates";
    public static final String RELEASE_TAG = "vn-patches-latest";
    static final String BASE = "https://github.com/krulAfryki/VNlator-Ludashi/releases/download/" + RELEASE_TAG + "/";
    static final String MANIFEST = "vn-patches-manifest.json";
    private static final String ZIP = "vn-patches.zip";
    private static final String DIR = "vn_updates";
    private static final long MAX_ZIP = 96L << 20;

    private VnUpdates() {}

    /** Files of one patch set: APK assets or the downloaded directory. */
    public interface Source {
        /** Relative file paths under {@code base} (recursive). */
        List<String> list(String base) throws IOException;
        InputStream open(String path) throws IOException;
        long build();
        /** Commit time (seconds) of the sources the set was built from, 0 when unknown. */
        long time();
        String label();
        /** SHA-256 of {@code path} according to the set's manifest, or null. */
        String sha256(String path);
    }

    /** The "files" table of a manifest; empty when it cannot be read. */
    private static JSONObject fileHashes(String manifest) {
        try {
            JSONObject files = new JSONObject(manifest).optJSONObject("files");
            if (files != null) return files;
        }
        catch (Exception ignored) {}
        return new JSONObject();
    }

    private static String hashOf(JSONObject files, String path) {
        String sha = files.optString(path, "");
        return sha.length() == 64 ? sha : null;
    }

    private static final class AssetSource implements Source {
        final AssetManager assets; final long build; final long time; final JSONObject files;
        AssetSource(AssetManager assets, long build, long time, String manifest) { this.assets = assets; this.build = build; this.time = time; this.files = fileHashes(manifest); }
        public long time() { return time; }
        public String sha256(String path) { return hashOf(files, path); }
        public List<String> list(String base) throws IOException {
            // AssetManager.list takes milliseconds per call, files included, and this runs at every game start.
            List<String> out = manifestList(files.keys(), base);
            if (out.isEmpty()) listAssets(assets, base, "", out);
            return out;
        }
        public InputStream open(String path) throws IOException { return assets.open(path); }
        public long build() { return build; }
        public String label() { return "app build " + (build > 0 ? "#" + build : "(local)"); }
    }

    private static final class DirSource implements Source {
        final File root; final long build; final long time; final JSONObject files;
        DirSource(File root, long build, long time, String manifest) { this.root = root; this.build = build; this.time = time; this.files = fileHashes(manifest); }
        public long time() { return time; }
        public String sha256(String path) { return hashOf(files, path); }
        public List<String> list(String base) { List<String> out = new ArrayList<>(); listDir(new File(root, base), "", out); return out; }
        public InputStream open(String path) throws IOException { return new FileInputStream(new File(root, path)); }
        public long build() { return build; }
        public String label() { return "downloaded build #" + build; }
    }

    /** The newer of the downloaded set and the APK's bundled set. */
    public static Source source(Context context) {
        AssetManager assets = context.getAssets();
        long bundled = -1;
        long bundledTime = 0;
        String bundledManifest = "";
        try (InputStream in = assets.open(MANIFEST)) {
            bundledManifest = readAll(in);
            JSONObject json = new JSONObject(bundledManifest);
            bundled = json.optLong("run", -1);
            bundledTime = json.optLong("time", 0);
        }
        catch (Exception ignored) {}
        if (bundled < 0) bundledTime = installTimeOfBundledPatches(context);
        File dir = new File(context.getFilesDir(), DIR);
        File manifest = new File(dir, MANIFEST);
        if (manifest.isFile()) {
            try {
                String text = FileUtils.readString(manifest);
                JSONObject json = new JSONObject(text);
                long downloaded = json.optLong("run", -1), time = json.optLong("time", 0);
                if (isNewer(downloaded, time, bundled, bundledTime)) return new DirSource(dir, downloaded, time, text);
            }
            catch (Exception e) { Log.w(TAG, "bad downloaded manifest", e); }
        }
        return new AssetSource(assets, bundled, bundledTime, bundledManifest);
    }

    /**
     * Whether set A (build number, source commit time) is newer than set B. Build numbers alone are not enough: an
     * APK built while the published set could not be fetched starts counting at 1. The commit time decides, and a
     * set without one is older than a set that has it unless B has none either.
     */
    static boolean isNewer(long run, long time, long otherRun, long otherTime) {
        if (otherTime > 0) {
            if (time <= 0) return false;
            if (time != otherTime) return time > otherTime;
        }
        return run > otherRun;
    }

    /** An APK with patches but no manifest (built by hand) is as new as its installation; 0 without patches. */
    private static long installTimeOfBundledPatches(Context context) {
        try {
            String[] patches = context.getAssets().list("wine_patches");
            if (patches == null || patches.length == 0) return 0;
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).lastUpdateTime / 1000;
        }
        catch (Exception e) { return 0; }
    }

    /** Downloads what is newer: Wine patches with VN Probe, and WoWBox64. Returns a user-readable result. Run off the UI thread. */
    public static String update(Context context) {
        String wowbox = VnWowBox64.update(context);
        return "Wine patches & VN Probe: " + updatePatches(context) + (wowbox == null ? "" : "\n\n" + wowbox);
    }

    /** Downloads what is newer of the Wine patches with VN Probe only. Returns a user-readable result. Run off the UI thread. */
    public static String updateWinePatches(Context context) {
        return "Wine patches & VN Probe: " + updatePatches(context);
    }

    private static String updatePatches(Context context) {
        try {
            JSONObject remote = new JSONObject(new String(download(BASE + MANIFEST, 1L << 20), StandardCharsets.UTF_8));
            long run = remote.getLong("run");
            String sha = remote.optString("sha", "");
            String what = "build #" + run + (sha.length() >= 7 ? " (" + sha.substring(0, 7) + ")" : "");
            Source current = source(context);
            if (!isNewer(run, remote.optLong("time", 0), current.build(), current.time())) return "already up to date: " + current.label() + ".";

            byte[] zip = download(BASE + ZIP, MAX_ZIP);
            if (!sha256(zip).equalsIgnoreCase(remote.getString("zip_sha256"))) return "download corrupted (hash mismatch). Try again.";
            JSONObject files = remote.getJSONObject("files");

            File dir = new File(context.getFilesDir(), DIR);
            File staging = new File(context.getFilesDir(), DIR + ".tmp");
            FileUtils.delete(staging);
            if (!staging.mkdirs()) return "cannot write app storage.";
            int count = 0;
            try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
                ZipEntry entry;
                byte[] buffer = new byte[64 * 1024];
                while ((entry = in.getNextEntry()) != null) {
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    if (name.contains("..") || name.startsWith("/") || !(name.startsWith("wine_patches/") || name.startsWith("vnprobe/")))
                        throw new IOException("unexpected entry " + name);
                    String expected = files.optString(name, null);
                    if (expected == null) throw new IOException("entry not in manifest: " + name);
                    File target = new File(staging, name);
                    target.getParentFile().mkdirs();
                    MessageDigest digest = MessageDigest.getInstance("SHA-256");
                    try (OutputStream out = new FileOutputStream(target)) {
                        int n;
                        while ((n = in.read(buffer)) > 0) { out.write(buffer, 0, n); digest.update(buffer, 0, n); }
                    }
                    if (!hex(digest.digest()).equalsIgnoreCase(expected)) throw new IOException("hash mismatch for " + name);
                    count++;
                }
            }
            for (Iterator<String> it = files.keys(); it.hasNext(); )
                if (!new File(staging, it.next()).isFile()) throw new IOException("missing files in download");
            FileUtils.writeString(new File(staging, MANIFEST), remote.toString());
            FileUtils.delete(dir);
            if (!staging.renameTo(dir)) return "cannot install the update.";
            return "installed " + what + ": " + count + " files. Applied the next time a game starts.";
        }
        catch (java.io.FileNotFoundException e) {
            return "no published patches found yet (the next CI build publishes them).";
        }
        catch (Exception e) {
            Log.w(TAG, "update failed", e);
            return "update failed: " + e.getMessage();
        }
    }

    static byte[] download(String url, long max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "VNnlator");
        try {
            int code = c.getResponseCode();
            if (code == 404) throw new java.io.FileNotFoundException(url);
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    out.write(buffer, 0, n);
                    if (out.size() > max) throw new IOException("download too large");
                }
                return out.toByteArray();
            }
        }
        finally {
            c.disconnect();
        }
    }

    static String readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        return out.toString("UTF-8");
    }

    static String sha256(byte[] data) throws Exception { return hex(MessageDigest.getInstance("SHA-256").digest(data)); }
    private static String hex(byte[] d) { StringBuilder s = new StringBuilder(); for (byte b : d) s.append(String.format("%02x", b & 0xff)); return s.toString(); }

    /** The files of the manifest below {@code base} that the APK holds (aapt leaves out hidden files). */
    static List<String> manifestList(java.util.Iterator<String> paths, String base) {
        List<String> out = new ArrayList<>();
        while (paths.hasNext()) {
            String path = paths.next();
            if (!path.startsWith(base + "/") || path.endsWith("~")) continue;
            String relative = path.substring(base.length() + 1);
            if (relative.startsWith(".") || relative.contains("/.") || relative.matches("(.*/)?_[^/]*/.*")) continue;
            out.add(relative);
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static void listAssets(AssetManager assets, String base, String relative, List<String> out) throws IOException {
        String path = relative.isEmpty() ? base : base + "/" + relative;
        String[] children = assets.list(path);
        if (children == null || children.length == 0) {
            if (!relative.isEmpty()) out.add(relative);
            return;
        }
        for (String child : children) listAssets(assets, base, relative.isEmpty() ? child : relative + "/" + child, out);
    }

    private static void listDir(File dir, String relative, List<String> out) {
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String rel = relative.isEmpty() ? child.getName() : relative + "/" + child.getName();
            if (child.isDirectory()) listDir(child, rel, out); else out.add(rel);
        }
    }
}
