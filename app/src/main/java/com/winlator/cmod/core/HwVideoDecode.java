package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * Hardware video decoding for Wine through the vnnamc GStreamer plugin
 * (app/src/main/cpp/gst-vnnamc, built in CI): Android MediaCodec decoders that
 * winegstreamer picks by rank for H.264/HEVC/VP8/VP9/AV1/MPEG-4/MPEG-2.
 *
 * Off by default. When enabled, the plugin is copied into its own directory inside the
 * imagefs and that directory is appended to GST_PLUGIN_PATH. When disabled, the plugin
 * is not on the path at all, so GStreamer behaves exactly as before.
 */
public final class HwVideoDecode {
    public static final String PREF_KEY = "enable_hw_video_decode";
    private static final String TAG = "HwVideoDecode";
    private static final String ASSET = "gst_plugins/libgstvnnamc.so";
    private static final String DIR = "usr/lib/gstreamer-1.0-vnnlator";

    private HwVideoDecode() {}

    public static boolean isEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PREF_KEY, false);
    }

    /** Installs or updates the plugin and returns its directory, or null if unavailable. */
    public static String pluginDir(Context context, File rootDir) {
        File dir = new File(rootDir, DIR);
        File target = new File(dir, "libgstvnnamc.so");
        try {
            byte[] asset;
            try (InputStream in = context.getAssets().open(ASSET)) {
                asset = readAll(in);
            }
            if (!target.isFile() || !Arrays.equals(sha256(asset), sha256(target))) {
                if (!dir.isDirectory() && !dir.mkdirs()) return null;
                File partial = new File(dir, "libgstvnnamc.so.part");
                try (OutputStream out = new FileOutputStream(partial)) {
                    out.write(asset);
                }
                partial.setReadable(true, false);
                if (!partial.renameTo(target)) {
                    partial.delete();
                    return null;
                }
                Log.i(TAG, "Installed vnnamc GStreamer plugin");
            }
            return dir.getPath();
        }
        catch (Exception e) {
            Log.w(TAG, "Hardware video decoding plugin not available", e);
            return null;
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        return out.toByteArray();
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] sha256(File file) throws Exception {
        try (InputStream in = new FileInputStream(file)) {
            return sha256(readAll(in));
        }
    }
}
