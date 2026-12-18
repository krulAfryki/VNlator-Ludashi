package com.winlator.cmod.core;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A device-simulation profile: how much of this phone a game may use, to judge how it would run on a
 * weaker device (Settings -> Experimental -> Device simulation).
 *
 * Profiles are small JSON files so they can be shared and imported:
 * <pre>
 * {"vnsim":1,"name":"Budget 4 GB","notes":"6 slow cores, 1.5 GB free",
 *  "coreCount":6,"coreSelect":"slowest","cpuPercent":70,"ramAvailableMb":1536}
 * </pre>
 * coreCount + coreSelect ("slowest" or "fastest") adapt to any phone; "cores":[0,1,2] pins exact cores
 * and wins over coreCount. cpuPercent 100 and ramAvailableMb 0 mean "no limit".
 */
public final class SimProfile {
    public static final String PREF_ENABLED = "vn_sim_enabled";
    public static final String PREF_ACTIVE = "vn_sim_active";
    private static final String DIR = "vn_sim_profiles";

    public String name = "Custom";
    public String notes = "";
    /** 0 = all cores. */
    public int coreCount = 0;
    public boolean slowest = true;
    /** Explicit core indexes; null/empty = use coreCount. */
    public int[] cores = null;
    public int cpuPercent = 100;
    public int ramAvailableMb = 0;

    public SimProfile copy() {
        SimProfile p = new SimProfile();
        p.name = name; p.notes = notes; p.coreCount = coreCount; p.slowest = slowest;
        p.cores = cores == null ? null : cores.clone();
        p.cpuPercent = cpuPercent; p.ramAvailableMb = ramAvailableMb;
        return p;
    }

    public boolean limitsAnything() {
        return (cores != null && cores.length > 0) || coreCount > 0 || cpuPercent < 100 || ramAvailableMb > 0;
    }

    // ---- JSON ----

    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("vnsim", 1);
            o.put("name", name);
            if (notes != null && !notes.isEmpty()) o.put("notes", notes);
            if (cores != null && cores.length > 0) {
                JSONArray a = new JSONArray();
                for (int c : cores) a.put(c);
                o.put("cores", a);
            }
            else if (coreCount > 0) {
                o.put("coreCount", coreCount);
                o.put("coreSelect", slowest ? "slowest" : "fastest");
            }
            o.put("cpuPercent", cpuPercent);
            o.put("ramAvailableMb", ramAvailableMb);
            return o.toString(2);
        }
        catch (JSONException e) {
            return "{}";
        }
    }

    /** Parses a profile; throws IllegalArgumentException with a readable message. */
    public static SimProfile fromJson(String text) {
        try {
            JSONObject o = new JSONObject(text.trim());
            if (o.optInt("vnsim", 0) != 1) throw new IllegalArgumentException("Not a device-simulation profile (missing \"vnsim\":1).");
            SimProfile p = new SimProfile();
            p.name = o.optString("name", "Imported").trim();
            if (p.name.isEmpty()) p.name = "Imported";
            p.notes = o.optString("notes", "");
            JSONArray a = o.optJSONArray("cores");
            if (a != null && a.length() > 0) {
                int[] list = new int[a.length()];
                for (int i = 0; i < list.length; i++) {
                    list[i] = a.getInt(i);
                    if (list[i] < 0 || list[i] > 31) throw new IllegalArgumentException("Core index out of range: " + list[i]);
                }
                p.cores = list;
            }
            p.coreCount = Math.max(0, Math.min(32, o.optInt("coreCount", 0)));
            p.slowest = !"fastest".equalsIgnoreCase(o.optString("coreSelect", "slowest"));
            p.cpuPercent = Math.max(5, Math.min(100, o.optInt("cpuPercent", 100)));
            p.ramAvailableMb = Math.max(0, Math.min(65536, o.optInt("ramAvailableMb", 0)));
            return p;
        }
        catch (JSONException e) {
            throw new IllegalArgumentException("Invalid JSON: " + e.getMessage());
        }
    }

    // ---- active profile (preferences) ----

    public static boolean isEnabled(SharedPreferences prefs) {
        return prefs.getBoolean(PREF_ENABLED, false);
    }

    public static SimProfile active(SharedPreferences prefs) {
        String text = prefs.getString(PREF_ACTIVE, "");
        if (text == null || text.isEmpty()) return new SimProfile();
        try {
            return fromJson(text);
        }
        catch (IllegalArgumentException e) {
            return new SimProfile();
        }
    }

    public static void setActive(SharedPreferences prefs, SimProfile profile) {
        prefs.edit().putString(PREF_ACTIVE, profile.toJson()).apply();
    }

    // ---- this phone's cores ----

    public static int coreTotal() {
        return Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    /** Core indexes ordered slowest first (by cpuinfo_max_freq; ties by index). */
    public static List<Integer> coresBySpeed() {
        final int n = coreTotal();
        final long[] freq = new long[n];
        for (int i = 0; i < n; i++) {
            try {
                String text = new String(Files.readAllBytes(new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq").toPath()),
                        StandardCharsets.UTF_8).trim();
                freq[i] = Long.parseLong(text);
            }
            catch (Exception e) {
                freq[i] = 0;
            }
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        Collections.sort(order, (a, b) -> freq[a] != freq[b] ? Long.compare(freq[a], freq[b]) : Integer.compare(a, b));
        return order;
    }

    /** The cores this profile allows on this phone, as a bit mask; 0 = no restriction. */
    public int coreMask() {
        int total = coreTotal();
        if (cores != null && cores.length > 0) {
            int mask = 0;
            for (int c : cores) if (c < total && c < 31) mask |= 1 << c;
            return mask;
        }
        if (coreCount <= 0 || coreCount >= total) return 0;
        List<Integer> order = coresBySpeed();
        if (!slowest) Collections.reverse(order);
        int mask = 0;
        for (int i = 0; i < coreCount && i < order.size(); i++) mask |= 1 << order.get(i);
        return mask;
    }

    // ---- built-in and saved profiles ----

    public static List<SimProfile> builtIn() {
        List<SimProfile> list = new ArrayList<>();
        list.add(make("Budget phone (4 GB, 6 slow cores)", "Typical 2021-23 budget SoC: 6 little-class cores, about 1.5 GB free for apps.", 6, true, 60, 1536));
        list.add(make("Low-end phone (3 GB, 4 cores)", "Entry level: 4 slow cores at reduced speed and about 1 GB free.", 4, true, 45, 1024));
        list.add(make("Mid-range (6 GB)", "Mid-range SoC: 6 cores, 70% speed, about 3 GB free.", 6, false, 70, 3072));
        list.add(make("Slow CPU only", "All the RAM, but 2 slow cores at 50%: shows CPU-bound games.", 2, true, 50, 0));
        list.add(make("Low memory only", "Normal CPU, about 1 GB free: shows memory problems.", 0, true, 100, 1024));
        return list;
    }

    private static SimProfile make(String name, String notes, int count, boolean slowest, int percent, int ram) {
        SimProfile p = new SimProfile();
        p.name = name; p.notes = notes; p.coreCount = count; p.slowest = slowest; p.cpuPercent = percent; p.ramAvailableMb = ram;
        return p;
    }

    private static File dir(Context context) {
        File d = new File(context.getFilesDir(), DIR);
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static String fileName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9._ -]", "_").trim();
        return (safe.isEmpty() ? "profile" : safe) + ".json";
    }

    public static List<SimProfile> saved(Context context) {
        List<SimProfile> list = new ArrayList<>();
        File[] files = dir(context).listFiles();
        if (files == null) return list;
        Arrays.sort(files);
        for (File f : files) {
            try {
                list.add(fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)));
            }
            catch (Exception ignored) {
            }
        }
        return list;
    }

    public static void save(Context context, SimProfile profile) throws java.io.IOException {
        Files.write(new File(dir(context), fileName(profile.name)).toPath(), profile.toJson().getBytes(StandardCharsets.UTF_8));
    }

    public static void delete(Context context, String name) {
        new File(dir(context), fileName(name)).delete();
    }

    public String describe() {
        StringBuilder text = new StringBuilder();
        int mask = coreMask();
        int total = coreTotal();
        text.append(mask == 0 ? "all " + total + " cores" : Integer.bitCount(mask) + " of " + total + " cores");
        if (mask != 0) {
            text.append(" (");
            boolean first = true;
            for (int i = 0; i < 31; i++) if ((mask & (1 << i)) != 0) { if (!first) text.append(','); text.append(i); first = false; }
            text.append(')');
        }
        text.append(", CPU ").append(cpuPercent).append('%');
        text.append(ramAvailableMb > 0 ? ", " + ramAvailableMb + " MB free RAM" : ", RAM unlimited");
        return text.toString();
    }
}
