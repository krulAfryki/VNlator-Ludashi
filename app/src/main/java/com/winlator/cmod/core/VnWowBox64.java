package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The patched WoWBox64 ({@link DefaultVersion#WOWBOX64_VN}) without an app rebuild: the workflow wowbox64.yml
 * publishes it as wowbox64-vn.tzst + wowbox64-vn-manifest.json next to the Wine patches ({@link VnUpdates}).
 * These are files of their own because older apps refuse a patch zip with folders they do not know.
 * The APK carries the same pair in assets/wowbox64; the newer of the two is used.
 */
public final class VnWowBox64 {
    private static final String TAG = "VnWowBox64";
    static final String MANIFEST = "wowbox64-vn-manifest.json";
    private static final String ARCHIVE = "wowbox64-vn.tzst";
    private static final String ASSET = "wowbox64/wowbox64-" + DefaultVersion.WOWBOX64_VN + ".tzst";
    private static final String DIR = "vn_wowbox64";
    private static final long MAX_ARCHIVE = 32L << 20;

    private VnWowBox64() {}

    /** One build: number, commit time of its sources (0 = unknown), commit and SHA-256 of the archive. */
    static final class Build {
        final long run, time; final String commit, sha256;
        Build(long run, long time, String commit, String sha256) { this.run = run; this.time = time; this.commit = commit; this.sha256 = sha256; }

        /** Null when the manifest cannot be read or is for another version. */
        static Build parse(String manifest) {
            try {
                JSONObject json = new JSONObject(manifest);
                String sha256 = json.getString("sha256");
                if (sha256.length() != 64 || !DefaultVersion.WOWBOX64_VN.equals(json.getString("version"))) return null;
                return new Build(json.getLong("run"), json.optLong("time", 0), json.optString("sha", ""), sha256);
            }
            catch (Exception e) { return null; }
        }

        boolean replaces(Build other) {
            return other == null || (!sha256.equalsIgnoreCase(other.sha256) && VnUpdates.isNewer(run, time, other.run, other.time));
        }

        String label() { return "build #" + run + (commit.length() >= 7 ? " (" + commit.substring(0, 7) + ")" : ""); }
    }

    private static boolean bundled(Context context) { return FileUtils.getSize(context, ASSET) > 0; }

    private static Build bundledBuild(Context context) {
        if (!bundled(context)) return null;
        try (InputStream in = context.getAssets().open("wowbox64/" + MANIFEST)) {
            Build build = Build.parse(VnUpdates.readAll(in));
            if (build != null) return build;
        }
        catch (IOException ignored) {}
        return new Build(0, 0, "", ""); // an APK from before there was a manifest: every published build is newer
    }

    private static File dir(Context context) { return new File(context.getFilesDir(), DIR); }

    private static Build downloadedBuild(Context context) {
        File manifest = new File(dir(context), MANIFEST);
        if (!manifest.isFile() || !new File(dir(context), ARCHIVE).isFile()) return null;
        return Build.parse(FileUtils.readString(manifest));
    }

    private static boolean useDownload(Build downloaded, Build bundled) { return downloaded != null && downloaded.replaces(bundled); }

    /** Whether this app has the patched build at all, bundled or downloaded. */
    public static boolean isAvailable(Context context) { return bundled(context) || downloadedBuild(context) != null; }

    /** For logs and messages: which build a game gets. */
    public static String label(Context context) {
        Build bundled = bundledBuild(context), downloaded = downloadedBuild(context);
        if (useDownload(downloaded, bundled)) return "downloaded " + downloaded.label();
        return bundled == null ? "none" : bundled.run > 0 ? "app " + bundled.label() : "app build";
    }

    /** Unpacks the newer build into {@code destination} (system32 of the prefix). */
    public static boolean extract(Context context, File destination) {
        Build bundled = bundledBuild(context);
        if (useDownload(downloadedBuild(context), bundled)) {
            if (TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, new File(dir(context), ARCHIVE), destination)) return true;
            Log.e(TAG, "cannot unpack the downloaded build");
            if (bundled == null) return false;
        }
        return TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, ASSET, destination);
    }

    /** Downloads the published build when it is newer; never null (unlike {@link #update}). Run off the UI thread. */
    public static String updateNow(Context context) {
        String result = update(context);
        return result != null ? result : "WoWBox64 " + DefaultVersion.WOWBOX64_VN + ": no published build found yet.";
    }

    /** Downloads the published build when it is newer. Returns a user-readable result, or null when none is published. */
    static String update(Context context) {
        String name = "WoWBox64 " + DefaultVersion.WOWBOX64_VN;
        try {
            String text = new String(VnUpdates.download(VnUpdates.BASE + MANIFEST, 1L << 20), StandardCharsets.UTF_8);
            Build remote = Build.parse(text), bundled = bundledBuild(context), downloaded = downloadedBuild(context);
            if (remote == null) return name + ": this app is too old for the published build.";
            Build current = useDownload(downloaded, bundled) ? downloaded : bundled;
            if (!remote.replaces(current)) return name + ": already up to date (" + label(context) + ").";

            byte[] archive = VnUpdates.download(VnUpdates.BASE + ARCHIVE, MAX_ARCHIVE);
            if (!VnUpdates.sha256(archive).equalsIgnoreCase(remote.sha256)) return name + ": download corrupted (hash mismatch). Try again.";
            File staging = new File(context.getFilesDir(), DIR + ".tmp");
            FileUtils.delete(staging);
            if (!staging.mkdirs()) return name + ": cannot write app storage.";
            try (FileOutputStream out = new FileOutputStream(new File(staging, ARCHIVE))) { out.write(archive); }
            if (!FileUtils.writeString(new File(staging, MANIFEST), text)) return name + ": cannot write app storage.";
            FileUtils.delete(dir(context));
            if (!staging.renameTo(dir(context))) return name + ": cannot install the update.";
            return name + ": installed " + remote.label() + ". Used the next time a game starts with this version.";
        }
        catch (java.io.FileNotFoundException e) { return null; }
        catch (Exception e) {
            Log.w(TAG, "update failed", e);
            return name + ": update failed: " + e.getMessage();
        }
    }
}
