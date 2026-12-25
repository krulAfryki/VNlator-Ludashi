package com.winlator.cmod.box64;

import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * WoWBox64 up to 0.4.4 reads every variable into one shared buffer and does not terminate it, so a
 * short value keeps the tail of a longer one read before: "1" after "512" is seen as "112", which
 * is out of range and silently replaced by the default. Ending each number with a character that
 * is no digit makes it read what was written. Builds with the upstream fix read the same number.
 */
public final class WowBox64Env {
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+");

    private WowBox64Env() {}

    /** A saved version name, moved on from a patched build this app no longer carries. */
    public static String currentVersion(String version) {
        return "0.4.4-vn".equals(version) ? DefaultVersion.WOWBOX64_VN : version;
    }

    /**
     * What a preset means for WoWBox64 [version]. Call return tracking stays off: 0.4.4 never
     * read the preset's value, and upstream keeps it off in the Windows build. Unity detection
     * stays on: 0.4.4 did not read that variable at all, newer builds do.
     *
     * Memory order (STRONGMEM): up to 0.4.4 it means barriers, which more than double the time of
     * copy and unpack loops (measured on ARM hardware) and never applied before
     * {@link #terminateNumbers}, so "Performance (TSO)" keeps running without it there. Newer
     * builds use the CPU's own ordered loads and stores, which cost nothing on some CPUs and a
     * multiple on others: only with [cheapOrder] ({@link MemoryOrder}). ALIGNMENT=0 keeps
     * unaligned copies fast.
     */
    public static void preset(EnvVars env, String presetId, String version, BooleanSupplier cheapOrder) {
        if (!env.has("BOX64_DYNAREC_ALIGNMENT")) env.put("BOX64_DYNAREC_ALIGNMENT", "0");
        if (presetId.startsWith(Box64Preset.CUSTOM)) return;
        env.put("BOX64_DYNAREC_CALLRET", "0");
        env.remove("BOX64_UNITYPLAYER");
        if (presetId.equals(Box64Preset.PERFORMANCE_TSO) && (isBefore045(version) || !cheapOrder.getAsBoolean()))
            env.put("BOX64_DYNAREC_STRONGMEM", "0");
    }

    private static boolean isBefore045(String version) {
        java.util.regex.Matcher m = Pattern.compile("^(\\d+)\\.(\\d+)\\.(\\d+)").matcher(version == null ? "" : version);
        if (!m.find()) return false;
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2)), patch = Integer.parseInt(m.group(3));
        return major == 0 && (minor < 4 || minor == 4 && patch < 5);
    }

    public static void terminateNumbers(EnvVars env) {
        List<String> names = new ArrayList<>();
        for (String name : env) names.add(name);
        for (String name : names) {
            if (!name.startsWith("BOX64_")) continue;
            String value = env.get(name);
            if (NUMBER.matcher(value).matches()) env.put(name, value + ".");
        }
    }
}
