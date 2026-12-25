package com.winlator.cmod.box64;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.ProcessHelper;

import java.util.Locale;

/**
 * How much of x86 memory order this phone's CPU gives away for free. The ordered loads and stores
 * WoWBox64 0.4.5-vn uses cost nothing on some ARM CPUs and a multiple on others, where ordered
 * stores alone can still be free. So they are timed once per app start (some milliseconds) on the
 * cores games run on.
 */
public enum MemoryOrder {
    /** As on a PC. */
    FULL,
    /** Locks and published pointers work; two independent loads can swap. */
    STORES,
    NONE;

    /** Ordered copies may take this many times as long as plain ones. */
    static final float LIMIT = 2f;

    private static MemoryOrder cheap;
    private static String report;

    /** The strongest order that costs next to nothing here. */
    public static synchronized MemoryOrder cheapest() {
        if (cheap == null) {
            try {
                System.loadLibrary("winlator");
                float[] cost = nativeCost(ProcessHelper.getAffinityMask(Container.getFallbackCPUList()));
                cheap = choose(cost);
                report = describe(cost);
            } catch (Throwable e) {
                cheap = NONE;
                report = "failed: " + e;
            }
        }
        return cheap;
    }

    /** For the log: ns per copied element, plain / ordered stores / ordered loads and stores, per core. */
    public static synchronized String report() {
        cheapest();
        return report;
    }

    /** [cost]: these three times per CPU number, 0 for a CPU that was not measured. */
    static MemoryOrder choose(float[] cost) {
        float stores = 0, full = 0;
        for (int i = 0; cost != null && i + 2 < cost.length; i += 3) {
            if (!(cost[i] > 0)) continue;
            stores = Math.max(stores, cost[i + 1] / cost[i]);
            full = Math.max(full, cost[i + 2] / cost[i]);
        }
        if (stores == 0) return NONE;
        return full <= LIMIT ? FULL : stores <= LIMIT ? STORES : NONE;
    }

    static String describe(float[] cost) {
        if (cost == null) return "none, CPU without LRCPC2";
        StringBuilder text = new StringBuilder(choose(cost).name().toLowerCase(Locale.ENGLISH));
        for (int i = 0; i + 2 < cost.length; i += 3)
            if (cost[i] > 0)
                text.append(String.format(Locale.ENGLISH, " cpu%d=%.2f/%.2f/%.2fns", i / 3, cost[i], cost[i + 1], cost[i + 2]));
        return text.toString();
    }

    private static native float[] nativeCost(int cpuMask);
}
