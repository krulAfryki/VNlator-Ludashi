package com.winlator.cmod.core;

import android.content.SharedPreferences;
import android.view.Display;

import java.util.TreeSet;

/**
 * Display refresh policy for game sessions.
 *
 * Without a vote, Android runs 90/120/144 Hz panels at their peak rate for a fullscreen app,
 * so the panel, SurfaceFlinger and the display pipeline refresh two or more times per game
 * frame of a VN locked to 60 fps. Visual novels never need more than 60 Hz, so unless the user
 * picked a rate (slider in the settings and the sidebar), the session asks for the lowest mode (at the current resolution)
 * that still covers max(60, FPS limit). Frame generation needs the panel's full rate (its
 * automatic target is the panel refresh), so it keeps Android's default.
 */
public final class PanelRefresh {
    public static final int VN_RATE = 60;

    /** The rate the user picked in Hz; 0: automatic. Not there: only the old "High refresh rate" switch says something. */
    public static final String PREF_KEY = "panel_refresh_rate";
    private static final String OLD_PREF_KEY = "high_refresh_rate_mode";
    /** Slower modes exist for still pictures and would make a game stutter. */
    private static final int LOWEST_CHOICE = 47;

    private PanelRefresh() {}

    /** The rates the screen has at its current resolution, whole Hz, lowest first. */
    public static int[] rates(Display display) {
        TreeSet<Integer> rates = new TreeSet<>();
        Display.Mode current = display != null ? display.getMode() : null;
        Display.Mode[] modes = display != null ? display.getSupportedModes() : null;
        if (current != null && modes != null) for (Display.Mode mode : modes) {
            int rate = Math.round(mode.getRefreshRate());
            if (sameSize(mode, current) && rate >= LOWEST_CHOICE) rates.add(rate);
        }
        int[] result = new int[rates.size()];
        int i = 0;
        for (int rate : rates) result[i++] = rate;
        return result;
    }

    /** The user's rate as one of {@code rates} (the screen may have lost it, e.g. in power saving), 0 for automatic. */
    public static int chosen(SharedPreferences preferences, int[] rates) {
        if (rates.length == 0) return 0;
        int highest = rates[rates.length - 1];
        if (!preferences.contains(PREF_KEY)) return preferences.getBoolean(OLD_PREF_KEY, false) ? highest : 0;
        int wanted = preferences.getInt(PREF_KEY, 0);
        if (wanted <= 0) return 0;
        for (int rate : rates) if (rate >= wanted) return rate;
        return highest;
    }

    private static boolean sameSize(Display.Mode a, Display.Mode b) {
        return a.getPhysicalWidth() == b.getPhysicalWidth() && a.getPhysicalHeight() == b.getPhysicalHeight();
    }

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
            if (!sameSize(mode, current)) continue;
            // 59.94 Hz panels count as 60 Hz.
            if (mode.getRefreshRate() < rate - 1f) continue;
            if (best == null || mode.getRefreshRate() < best.getRefreshRate()) best = mode;
        }
        return best;
    }
}
