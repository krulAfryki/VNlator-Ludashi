package com.winlator.cmod.box64;

import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;

import java.util.ArrayList;
import java.util.List;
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
     * What a built-in preset means for WoWBox64. Call return tracking stays off: 0.4.4 never
     * read the preset's value, and upstream keeps it off in the Windows build. Unity detection
     * stays on: 0.4.4 did not read that variable at all, newer builds do.
     */
    public static void builtinPreset(EnvVars env, String presetId) {
        if (presetId.startsWith(Box64Preset.CUSTOM)) return;
        env.put("BOX64_DYNAREC_CALLRET", "0");
        env.remove("BOX64_UNITYPLAYER");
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
