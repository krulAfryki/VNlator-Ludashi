package com.winlator.cmod.xenvironment.components;

import android.content.Context;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.xenvironment.EnvironmentComponent;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Installs the direct ALSA–Oboe plugin; no Java audio server is needed. */
public class ALSAComponent extends EnvironmentComponent {
    // "+n" = our byte patch revision: existing installs extract the archive again and get patched.
    private static final String VERSION = "99dfef7+1";
    private static final String PLUGIN_ORIGINAL = "cdfa117c503b8ba3b6c7182eb5a90d0835c9185e1db6004d70687e4a29c52156";
    private static final String PLUGIN_PATCHED = "62ed05a00aafe3e8cfeb9f5c0061d40587729b0a7945e67f1eecc14ce30779c4";
    // android_alsa_prepare: after a stall it calls stream->close() even when there is no stream
    // (the previous re-open failed): SIGSEGV, then mmdevapi's assert(!status).
    // cbz w8,done; ldr x0,[x22,#24]; cbz x0,done; ldr x8,[x0]  (was: cmp; b.ne; ldr x0; ldr x8)
    private static final int PREPARE_OFFSET = 0x2a560;
    private static final byte[] PREPARE_PATCH = {
            0x68, 0x02, 0x00, 0x34, (byte) 0xc0, 0x0e, 0x40, (byte) 0xf9,
            0x20, 0x02, 0x00, (byte) 0xb4, 0x08, 0x00, 0x40, (byte) 0xf9};
    private final Context context;
    private final ImageFs imageFs;

    public ALSAComponent(Context context, ImageFs imageFs) {
        this.context = context;
        this.imageFs = imageFs;
    }

    static void install(Context context, File root) {
        File module = new File(root, "usr/lib/alsa-lib/libasound_module_pcm_android_alsa.so");
        File config = new File(root, "usr/etc/alsa/conf.d/android_alsa.conf");
        File baseConfig = new File(root, "usr/share/alsa/alsa.conf");
        File openSles = new File(root, "usr/lib/libOpenSLES.so");
        File platformNamespace = new File(root, "usr/lib/libtermux-platform-ns.so");
        File marker = new File(root, "usr/lib/alsa-lib/.alsa-oboe-version");
        if (marker.isFile() && VERSION.equals(FileUtils.readString(marker)) && module.length() > 0
                && config.length() > 0 && baseConfig.length() > 0
                && openSles.length() > 0 && platformNamespace.length() > 0) return;

        // The upstream audio archive also contains an unrelated DisplayX binary.
        // Install only audio files so enabling sound cannot replace the graphics layer.
        boolean extracted = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD,
                context, "alsa.tzst", root,
                (file, size) -> file.getName().equals("displayx_layer.so") ? null : file);
        if (!extracted || module.length() == 0 || config.length() == 0 || baseConfig.length() == 0
                || openSles.length() == 0 || platformNamespace.length() == 0)
            throw new IllegalStateException("Unable to install Alsa-Oboe");
        patchPlugin(module);
        if (!FileUtils.writeString(marker, VERSION))
            throw new IllegalStateException("Unable to record Alsa-Oboe installation");

        // Retire the old socket-based module after the replacement is installed.
        FileUtils.delete(new File(root, "usr/lib/alsa-lib/libasound_module_pcm_android_aserver.so"));
        FileUtils.delete(new File(root, "usr/etc/alsa/conf.d/android_aserver.conf"));
    }

    /** A different plugin build is left as it is (check the offsets again when the asset changes). */
    private static void patchPlugin(File module) {
        try {
            byte[] bytes = Files.readAllBytes(module.toPath());
            if (!PLUGIN_ORIGINAL.equals(sha256(bytes))) return;
            System.arraycopy(PREPARE_PATCH, 0, bytes, PREPARE_OFFSET, PREPARE_PATCH.length);
            if (!PLUGIN_PATCHED.equals(sha256(bytes))) throw new IOException("Invalid ALSA plugin patch");
            Files.write(module.toPath(), bytes);
        } catch (IOException | NoSuchAlgorithmException error) {
            throw new IllegalStateException("Unable to patch Alsa-Oboe", error);
        }
    }

    private static String sha256(byte[] bytes) throws NoSuchAlgorithmException {
        StringBuilder hex = new StringBuilder(64);
        for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes))
            hex.append(Character.forDigit((value & 0xff) >>> 4, 16)).append(Character.forDigit(value & 15, 16));
        return hex.toString();
    }

    @Override
    public void start() {
        install(context, imageFs.getRootDir());
    }

    @Override
    public void stop() {
        // Oboe streams belong to the guest process and terminate with it.
    }
}
