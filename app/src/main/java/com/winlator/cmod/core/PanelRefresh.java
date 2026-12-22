package com.winlator.cmod.core;

import android.view.Display;

/**
 * Display refresh policy for game sessions.
 *
 * Without a vote, Android runs 90/120/144 Hz panels at their peak rate for a fullscreen app,
 * so the panel, SurfaceFlinger and the display pipeline refresh two or more times per game
 * frame of a VN locked to 60 fps. Visual novels never need more than 60 Hz, so unless the user
 * turned on "High refresh rate", the session asks for the lowest mode (at the current resolution)
 * that still covers max(60, FPS limit). Frame generation needs the panel's full rate (its
 * automatic target is the panel refresh), so it keeps Android's default.
 */
public final class PanelRefresh {
    public static final int VN_RATE = 60;

    private PanelRefresh() {}

    /** Refresh rate the session needs, or 0 for no preference. */
    public static int neededRate(int fpsLimit, boolean frameGeneration) {
        if (frameGeneration) return 0;
        return Math.max(VN_RATE, fpsLimit);
    }

    /** Mode with the current resolution and the lowest refresh rate that covers {@code rate}; null if none. */
    public static Display.Mode pickMode(Display display, int rate) {
        if (display == null || rate <= 0) return null;
        Display.Mode current = display.getMode();
        Display.Mode[] modes = display.getSupportedModes();
        if (current == null || modes == null) return null;
        Display.Mode best = null;
        for (Display.Mode mode : modes) {
            if (mode.getPhysicalWidth() != current.getPhysicalWidth()
                    || mode.getPhysicalHeight() != current.getPhysicalHeight()) continue;
            // 59.94 Hz panels count as 60 Hz.
            if (mode.getRefreshRate() < rate - 1f) continue;
            if (best == null || mode.getRefreshRate() < best.getRefreshRate()) best = mode;
        }
        return best;
    }
}
