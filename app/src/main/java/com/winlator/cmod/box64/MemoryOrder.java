package com.winlator.cmod.box64;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.ProcessHelper;

import java.util.Locale;

/**
 * Whether this phone's CPU gives x86 memory order cheaply. The ordered loads and stores WoWBox64
 * 0.4.5-vn uses are free on some ARM CPUs and many times slower on others, so they are timed once
 * per app start (some milliseconds) on the cores games run on.
 */
public final class MemoryOrder {
    /** Ordered copies may take this many times as long as plain ones. */
    static final float LIMIT = 2f;

    private static Boolean cheap;
    private static String report = "not measured";

    private MemoryOrder() {}

    public static synchronized boolean isCheap() {
        if (cheap == null) {
            float[] cost = null;
            try {
                System.loadLibrary("winlator");
                cost = nativeCost(ProcessHelper.getAffinityMask(Container.getFallbackCPUList()));
                report = describe(cost);
            } catch (Throwable e) {
                report = "failed: " + e;
            }
            cheap = isCheap(cost);
        }
        return cheap;
    }

    /** For the log: ns per copied element, plain and ordered, per core. */
    public static synchronized String report() {
        isCheap();
        return report;
    }

    /** [cost]: plain and ordered time per CPU number, 0 for a CPU that was not measured. */
    static boolean isCheap(float[] cost) {
        float worst = 0;
        for (int i = 0; cost != null && i + 1 < cost.length; i += 2)
            if (cost[i] > 0) worst = Math.max(worst, cost[i + 1] / cost[i]);
        return worst > 0 && worst <= LIMIT;
    }

    static String describe(float[] cost) {
        if (cost == null) return "CPU without LRCPC2";
        StringBuilder text = new StringBuilder(isCheap(cost) ? "cheap" : "slow");
        for (int i = 0; i + 1 < cost.length; i += 2)
            if (cost[i] > 0) text.append(String.format(Locale.ENGLISH, " cpu%d=%.2f/%.2fns", i / 2, cost[i], cost[i + 1]));
        return text.toString();
    }

    private static native float[] nativeCost(int cpuMask);
}
