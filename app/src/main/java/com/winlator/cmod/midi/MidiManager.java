package com.winlator.cmod.midi;

import android.content.Context;
import android.net.Uri;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import com.winlator.cmod.R;
import com.winlator.cmod.core.FileUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executors;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;

public class MidiManager {
    public static final String SF2_ASSETS_DIR = "soundfonts";
    public static final String DEFAULT_SF2_FILE = "wt_210k_G.sf2";
    public static final String SF_DIR = "soundfonts";
    /** A shortcut's "Disabled" choice; an empty value means "as in the container". */
    public static final String NONE = "none";
    public static final int ERROR_UNKNOWN = 0;
    public static final int ERROR_EXIST = 1;
    public static final int ERROR_BADFORMAT = 2;

    public interface OnMidiLoadedCallback {
        void onSuccess(SF2Soundbank soundbank);
        void onFailed(Exception e);
    }

    public interface OnSoundFontInstalledCallback {
        void onSuccess();
        void onFailed(int reason);
    }

    /**
     * DirectMusic plays MIDI with Wine's own synth, which looks for the instruments Windows keeps in
     * system32\\drivers\\gm.dls. Wine has no such file and plays silence; it reads SoundFonts as well. A real gm.dls
     * (or anything else that is not ours) stays.
     */
    public static void installGmInstruments(Context context, File wineprefix, String soundFont) {
        String name = soundFont.isEmpty() ? DEFAULT_SF2_FILE : soundFont;
        File custom = new File(getSoundFontDir(context), name);
        File windows = new File(wineprefix, "drive_c/windows");
        for (String system : new String[]{"system32", "syswow64"}) {
            File drivers = new File(windows, system + "/drivers");
            File target = new File(drivers, "gm.dls"), marker = new File(drivers, "gm.dls.vnnlator");
            if (!new File(windows, system).isDirectory()) continue;
            if (target.isFile() && (!marker.isFile() || name.equals(FileUtils.readString(marker).trim()))) continue;
            drivers.mkdirs();
            boolean ok = custom.isFile() ? FileUtils.copy(custom, target)
                    : copyAsset(context, SF2_ASSETS_DIR + "/" + DEFAULT_SF2_FILE, target);
            if (ok) FileUtils.writeString(marker, name);
            else target.delete();
        }
    }

    private static boolean copyAsset(Context context, String asset, File target) {
        try (InputStream in = context.getAssets().open(asset);
             java.io.OutputStream out = new java.io.FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    public static void load(File file, OnMidiLoadedCallback callback) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                SF2Soundbank soundBank = new SF2Soundbank(file);
                callback.onSuccess(soundBank);
            } catch (Exception e) {
                callback.onFailed(e);
            }
        });
    }

    public static void load(InputStream in, OnMidiLoadedCallback callback) throws IOException {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                SF2Soundbank soundBank = new SF2Soundbank(in);
                callback.onSuccess(soundBank);
            } catch (Exception e) {
                callback.onFailed(e);
            }
        });
    }

    private static List<File> getSF2Files(Context context) {
        try {
            return Arrays.asList(new File(context.getFilesDir(), SF_DIR).listFiles());
        } catch (Exception e) {
            return new ArrayList<>();
        }

    }

    public static File getSoundFontDir(Context context) {
        return new File(context.getFilesDir(), SF_DIR);
    }

    public static boolean removeSF2File(Context context, String fileName) {
        return new File(getSoundFontDir(context), fileName).delete();
    }

    public static void installSF2File(Context context, Uri uri, OnSoundFontInstalledCallback callback) {
        File sfDir = getSoundFontDir(context);
        if (!sfDir.exists())
            sfDir.mkdirs();

        String fileName = FileUtils.getUriFileName(context, uri);
        if (fileName == null) {
            callback.onFailed(ERROR_UNKNOWN);
            return;
        }

        File dest = new File(sfDir, fileName);
        if (dest.exists()) {
            callback.onFailed(ERROR_EXIST);
            return;
        }

        Executors.newSingleThreadExecutor().execute(() -> {
            if (FileUtils.copy(context, uri, dest)) {
                try {
                    new SF2Soundbank(dest);
                    callback.onSuccess();
                } catch (Exception e) {
                    dest.delete();
                    callback.onFailed(ERROR_BADFORMAT);
                }
            }
            else
                callback.onFailed(ERROR_UNKNOWN);
        });
    }

    public static void loadSFSpinner(Spinner spinner) {
        Context context = spinner.getContext();
        List<String> filesName = new ArrayList<>();
        List<File> sfFiles = getSF2Files(spinner.getContext());

        filesName.add("-- " + context.getString(R.string.disabled) + " --");
        filesName.add(DEFAULT_SF2_FILE);
        for (File file : sfFiles)
            filesName.add(file.getName());

        spinner.setAdapter(new ArrayAdapter<>(spinner.getContext(), android.R.layout.simple_spinner_dropdown_item, filesName));
    }

    public static void loadSFSpinnerWithoutDisabled(Spinner spinner) {
        Context context = spinner.getContext();
        List<String> filesName = new ArrayList<>();
        List<File> sfFiles = getSF2Files(spinner.getContext());

        filesName.add(DEFAULT_SF2_FILE);
        for (File file : sfFiles)
            filesName.add(file.getName());

        spinner.setAdapter(new ArrayAdapter<>(spinner.getContext(), android.R.layout.simple_spinner_dropdown_item, filesName));
    }

}
