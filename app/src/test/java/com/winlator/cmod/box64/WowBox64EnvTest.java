package com.winlator.cmod.box64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.winlator.cmod.core.EnvVars;

import org.junit.Test;

public class WowBox64EnvTest {
    @Test
    public void endsEveryBox64NumberAndNothingElse() {
        EnvVars env = new EnvVars();
        env.put("BOX64_DYNAREC_X87DOUBLE", "1");
        env.put("BOX64_DYNAREC_FORWARD", "512");
        env.put("BOX64_DYNAREC_WAIT", "0");
        env.put("BOX64_DYNAREC_DUMP_RANGE", "0x1000-0x2000");
        env.put("BOX64_PATH", "");
        env.put("WINEESYNC", "1");
        WowBox64Env.terminateNumbers(env);
        assertEquals("1.", env.get("BOX64_DYNAREC_X87DOUBLE"));
        assertEquals("512.", env.get("BOX64_DYNAREC_FORWARD"));
        assertEquals("0.", env.get("BOX64_DYNAREC_WAIT"));
        assertEquals("0x1000-0x2000", env.get("BOX64_DYNAREC_DUMP_RANGE"));
        assertEquals("", env.get("BOX64_PATH"));
        assertEquals("1", env.get("WINEESYNC"));
    }

    @Test
    public void runningTwiceChangesNothing() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_SAFEFLAGS=2");
        WowBox64Env.terminateNumbers(env);
        WowBox64Env.terminateNumbers(env);
        assertEquals("2.", env.get("BOX64_DYNAREC_SAFEFLAGS"));
    }

    @Test
    public void builtinPresetsKeepWhatTheOldBuildDid() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_CALLRET=1 BOX64_UNITYPLAYER=0");
        WowBox64Env.preset(env, Box64Preset.PERFORMANCE_TSO, "0.4.4", () -> true);
        assertEquals("0", env.get("BOX64_DYNAREC_CALLRET"));
        assertEquals("", env.get("BOX64_UNITYPLAYER"));
    }

    @Test
    public void customPresetsAreLeftAlone() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_CALLRET=1 BOX64_UNITYPLAYER=0");
        WowBox64Env.preset(env, Box64Preset.CUSTOM + "-1", "0.4.4", () -> true);
        assertEquals("1", env.get("BOX64_DYNAREC_CALLRET"));
        assertEquals("0", env.get("BOX64_UNITYPLAYER"));
    }

    @Test
    public void savedPatchedVersionMovesOn() {
        assertEquals("0.4.5-vn", WowBox64Env.currentVersion("0.4.4-vn"));
        assertEquals("0.4.4", WowBox64Env.currentVersion("0.4.4"));
        assertEquals("0.4.5", WowBox64Env.currentVersion("0.4.5"));
    }

    private static String strongmem(String preset, String version) {
        return strongmem(preset, version, true);
    }

    private static String strongmem(String preset, String version, boolean cheap) {
        EnvVars env = new EnvVars("BOX64_DYNAREC_STRONGMEM=1");
        WowBox64Env.preset(env, preset, version, () -> cheap);
        assertEquals("0", env.get("BOX64_DYNAREC_ALIGNMENT"));
        return env.get("BOX64_DYNAREC_STRONGMEM");
    }

    @Test
    public void memoryOrderOnlyWhereItIsCheap() {
        assertEquals("0", strongmem(Box64Preset.PERFORMANCE_TSO, "0.4.4"));
        assertEquals("0", strongmem(Box64Preset.PERFORMANCE_TSO, "0.4.2"));
        assertEquals("1", strongmem(Box64Preset.PERFORMANCE_TSO, "0.4.5-vn"));
        assertEquals("1", strongmem(Box64Preset.PERFORMANCE_TSO, "0.4.5"));
        assertEquals("1", strongmem(Box64Preset.PERFORMANCE_TSO, "0.5.0"));
        assertEquals("1", strongmem(Box64Preset.COMPATIBILITY, "0.4.4"));
        assertEquals("1", strongmem(Box64Preset.CUSTOM + "-1", "0.4.4"));
    }

    @Test
    public void ownAlignmentValueStays() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_ALIGNMENT=1");
        WowBox64Env.preset(env, Box64Preset.CUSTOM + "-1", "0.4.5-vn", () -> true);
        assertEquals("1", env.get("BOX64_DYNAREC_ALIGNMENT"));
    }

    @Test
    public void slowOrderedAccessesTurnTheOrderOff() {
        assertEquals("0", strongmem(Box64Preset.PERFORMANCE_TSO, "0.4.5-vn", false));
        assertEquals("1", strongmem(Box64Preset.STABILITY, "0.4.5-vn", false));
        float[] cost = new float[64];
        assertFalse(MemoryOrder.isCheap(null));
        assertFalse(MemoryOrder.isCheap(cost));
        cost[6] = 0.3f; cost[7] = 0.31f;
        assertTrue(MemoryOrder.isCheap(cost));
        cost[14] = 0.25f; cost[15] = 2f; // one slow core is enough
        assertFalse(MemoryOrder.isCheap(cost));
        assertEquals("slow cpu3=0.30/0.31ns cpu7=0.25/2.00ns", MemoryOrder.describe(cost));
    }
}
