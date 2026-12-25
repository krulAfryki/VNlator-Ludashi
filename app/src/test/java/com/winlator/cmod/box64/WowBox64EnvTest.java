package com.winlator.cmod.box64;

import static org.junit.Assert.assertEquals;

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
        WowBox64Env.preset(env, Box64Preset.PERFORMANCE_TSO, "0.4.4", () -> MemoryOrder.FULL);
        assertEquals("0", env.get("BOX64_DYNAREC_CALLRET"));
        assertEquals("", env.get("BOX64_UNITYPLAYER"));
    }

    @Test
    public void customPresetsAreLeftAlone() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_CALLRET=1 BOX64_UNITYPLAYER=0");
        WowBox64Env.preset(env, Box64Preset.CUSTOM + "-1", "0.4.4", () -> MemoryOrder.FULL);
        assertEquals("1", env.get("BOX64_DYNAREC_CALLRET"));
        assertEquals("0", env.get("BOX64_UNITYPLAYER"));
    }

    @Test
    public void savedPatchedVersionMovesOn() {
        assertEquals("0.4.5-vn", WowBox64Env.currentVersion("0.4.4-vn"));
        assertEquals("0.4.4", WowBox64Env.currentVersion("0.4.4"));
        assertEquals("0.4.5", WowBox64Env.currentVersion("0.4.5"));
    }

    private static String order(String preset, String version, MemoryOrder cheapest) {
        EnvVars env = new EnvVars("BOX64_DYNAREC_STRONGMEM=1");
        WowBox64Env.preset(env, preset, version, () -> cheapest);
        assertEquals("0", env.get("BOX64_DYNAREC_ALIGNMENT"));
        return env.get("BOX64_DYNAREC_STRONGMEM") + "/" + env.get("BOX64_DYNAREC_LDORDER");
    }

    @Test
    public void memoryOrderOnlyWhereItIsCheap() {
        String tso = Box64Preset.PERFORMANCE_TSO;
        assertEquals("1/1", order(tso, "0.4.5-vn", MemoryOrder.FULL));
        assertEquals("1/0", order(tso, "0.4.5-vn", MemoryOrder.STORES));
        assertEquals("0/1", order(tso, "0.4.5-vn", MemoryOrder.NONE));
        // stock builds order with slow barriers
        assertEquals("0/1", order(tso, "0.4.4", MemoryOrder.FULL));
        assertEquals("0/1", order(tso, "0.4.5", MemoryOrder.FULL));
        // presets and values chosen for order keep it, whatever it costs
        assertEquals("1/", order(Box64Preset.STABILITY, "0.4.5-vn", MemoryOrder.NONE));
        assertEquals("1/", order(Box64Preset.COMPATIBILITY, "0.4.4", MemoryOrder.FULL));
        assertEquals("1/", order(Box64Preset.CUSTOM + "-1", "0.4.4", MemoryOrder.FULL));
    }

    @Test
    public void measuredOrder() {
        float[] cost = new float[96];
        assertEquals(MemoryOrder.NONE, MemoryOrder.choose(null));
        assertEquals(MemoryOrder.NONE, MemoryOrder.choose(cost));
        set(cost, 3, 0.3f, 0.3f, 0.31f);
        assertEquals(MemoryOrder.FULL, MemoryOrder.choose(cost));
        set(cost, 7, 0.32f, 0.32f, 6.4f); // one slow core is enough
        assertEquals(MemoryOrder.STORES, MemoryOrder.choose(cost));
        assertEquals("stores cpu3=0.30/0.30/0.31ns cpu7=0.32/0.32/6.40ns", MemoryOrder.describe(cost));
        set(cost, 5, 0.3f, 3f, 3f);
        assertEquals(MemoryOrder.NONE, MemoryOrder.choose(cost));
    }

    private static void set(float[] cost, int cpu, float plain, float stores, float full) {
        cost[cpu * 3] = plain;
        cost[cpu * 3 + 1] = stores;
        cost[cpu * 3 + 2] = full;
    }

    @Test
    public void ownAlignmentValueStays() {
        EnvVars env = new EnvVars("BOX64_DYNAREC_ALIGNMENT=1");
        WowBox64Env.preset(env, Box64Preset.CUSTOM + "-1", "0.4.5-vn", () -> MemoryOrder.FULL);
        assertEquals("1", env.get("BOX64_DYNAREC_ALIGNMENT"));
    }
}
