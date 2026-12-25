package com.winlator.cmod.core;

import android.content.SharedPreferences;

/**
 * One-switch logging preset for visual-novel video/audio problems.
 *
 * Turns on the Wine channels that cover DirectShow, Windows Media, Media Foundation, DMO
 * decoders and DLL loading, plus GStreamer's own log (decoder/demuxer choice and the
 * winegstreamer bridge). Use it to capture one log of a failing movie scene.
 */
public final class VnMediaDebug {
    public static final String PREF_KEY = "enable_vn_media_debug";

    /** Wine channels: DirectShow/quartz, Windows Media reader, MF, DMOs, codecs, audio, DLL loading. */
    public static final String WINE_CHANNELS = String.join(",",
            "err", "warn", "fixme",
            "quartz", "strmbase", "amstream", "dmo", "msdmo",
            "wmvcore", "wmadec", "wmvdec", "winedmo",
            "mfplat", "mf", "mfreadwrite", "mfmediaengine",
            "msacm", "msvideo", "avifile", "mci",
            "loaddll",
            // Failed LoadLibrary calls (a plugin such as KiriKiri's krmovie.dll that is missing or
            // does not load) and the text of message boxes, which is often the error itself.
            "warn+module", "msgbox",
            // Window/surface decisions: shows which windows Wine renders offscreen and
            // attaches/detaches (needed for video drawn into child windows).
            "x11drv");
    // Not included on purpose: dsound/mmdevapi trace every audio mix (~100 lines per 10 ms)
    // and seh traces every C++ exception unwind; together they were ~75% of a log and the
    // logging overhead made games stutter. Their warnings/errors still show via warn/err.

    /**
     * GStreamer: warnings everywhere, plus info on the elements that show which demuxer and
     * decoder were picked and how winegstreamer linked them. Kept below LOG/TRACE level so a
     * single movie does not produce hundreds of MB.
     */
    public static final String GST_DEBUG = String.join(",",
            "2", "WINE:4", "decodebin:4", "decodebin3:4", "typefind:4",
            "GST_ELEMENT_FACTORY:4", "GST_PLUGIN_LOADING:2",
            "asfdemux:4", "qtdemux:3", "avidemux:3", "matroskademux:3", "oggdemux:3",
            "libav:3", "videoconvert:3", "audioconvert:3", "protonmediaconverter:4");

    /** "VN full debug": everything above plus exceptions, registry, processes, dialogs, emulator, DXVK. */
    public static final String FULL_PREF_KEY = "enable_vn_full_debug";

    public static final String FULL_CHANNELS = String.join(",",
            // warn+all already covers loader, file, DirectDraw, Direct3D, window and audio warnings.
            // Not on purpose: +module (100k lines of section mapping), +ddraw, +d3d, +win, +relay
            // and the audio traces (they change timing).
            // warn-d3d after warn+all, which wins otherwise: games poll the raster position and wined3d warns every
            // time (291,000 lines in one run). err and fixme of d3d stay.
            "err+all", "warn+all", "fixme+all", "warn-d3d_perf", "warn-d3d",
            // Exceptions and crashes (packers, anti-debug, emulator faults), DLL loads.
            "seh", "loaddll",
            // Registry lookups, process start with command line, dialog titles and texts.
            "reg", "process", "dialog", "msgbox",
            "x11drv",
            "timestamp", "pid");

    /**
     * Errors the app reads to tell the user why a game does not start: missing DLLs ("import_dll ...
     * not found"), DirectDraw errors, "Wine Mono is not installed", "Could not find Wine Gecko" and the text of
     * message boxes. Cheap: only printed on failures and once per message box.
     */
    private static final String ALWAYS_CHANNELS = "err+module,err+ddraw,err+mscoree,err+mshtml,trace+msgbox";

    private VnMediaDebug() {}

    public static boolean isFullEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(FULL_PREF_KEY, false);
    }

    /** Emulator, translation-layer and DXVK logging for the full debug switch. */
    public static void applyFull(EnvVars envVars) {
        envVars.put("DXVK_LOG_LEVEL", "info");
        envVars.put("DXVK_LOG_PATH", "none");
        envVars.put("VKD3D_DEBUG", "warn");
        envVars.put("VKD3D_SHADER_DEBUG", "warn");
        envVars.put("FEX_OUTPUTLOG", "stderr");
        envVars.put("FEX_SILENTLOG", "0");
        envVars.put("BOX64_LOG", "1");
        envVars.put("BOX64_NOBANNER", "0");
        envVars.put("BOX64_SHOWSEGV", "1");
        envVars.put("BOX64_SHOWBT", "1");
        envVars.put("BOX64_DYNAREC_MISSING", "1");
    }

    public static boolean isEnabled(SharedPreferences preferences) {
        return preferences.getBoolean(PREF_KEY, false);
    }

    /** Builds WINEDEBUG, merging the user's channel list when normal Wine debug is also on. */
    public static String wineDebug(boolean wineDebugEnabled, String userChannels, boolean vnDebugEnabled) {
        return wineDebug(wineDebugEnabled, userChannels, vnDebugEnabled, false);
    }

    public static String wineDebug(boolean wineDebugEnabled, String userChannels, boolean vnDebugEnabled, boolean full) {
        java.util.LinkedHashSet<String> channels = new java.util.LinkedHashSet<>();
        if (wineDebugEnabled && userChannels != null)
            for (String channel : userChannels.split(","))
                if (!channel.trim().isEmpty()) channels.add(channel.trim());
        if (vnDebugEnabled)
            for (String channel : WINE_CHANNELS.split(",")) channels.add(channel);
        if (full)
            for (String channel : FULL_CHANNELS.split(",")) channels.add(channel);
        if (channels.isEmpty()) return "-all," + ALWAYS_CHANNELS;
        StringBuilder out = new StringBuilder();
        for (String channel : channels) {
            if (out.length() > 0) out.append(',');
            // "warn+module" style entries already carry their class and sign.
            out.append(channel.contains("+") || channel.contains("-") ? channel : "+" + channel);
        }
        // Last, so that they win over anything the user's own channel list switched off.
        return out.append(',').append(ALWAYS_CHANNELS).toString();
    }

    public static void apply(EnvVars envVars) {
        envVars.put("GST_DEBUG", GST_DEBUG);
        envVars.put("GST_DEBUG_NO_COLOR", "1");
    }
}
