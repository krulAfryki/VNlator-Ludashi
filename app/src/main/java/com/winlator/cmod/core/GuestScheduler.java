package com.winlator.cmod.core;

import android.os.Process;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Linux-side control of the game's processes, independent of the Windows process ids:
 *  - CPU affinity: applied to every thread of every guest .exe process (and re-applied, since Wine
 *    creates threads and processes all the time). The old path asked winhandler.exe to call
 *    SetProcessAffinityMask for the pid in _NET_WM_PID, which on stock Wine is the Unix pid.
 *  - Device simulation: CPU quota (SIGSTOP/SIGCONT duty cycle) and a RAM ballast.
 */
public final class GuestScheduler {
    private static final String[] SKIP = {"winhandler", "services", "explorer", "winedevice", "wineboot", "plugplay",
            "svchost", "rpcss", "conhost", "start", "tabtip", "winemenubuilder", "wineconsole", "wmplayer"};

    private static volatile boolean running;
    private static Thread affinityThread, quotaThread, ramThread;
    private static final Set<Integer> stopped = new HashSet<>();
    private static final Map<Integer, Boolean> wow64Cache = new HashMap<>();
    private static final Map<String, Integer> overrides = new java.util.concurrent.ConcurrentHashMap<>();

    private static String key(String processName) {
        String n = processName == null ? "" : processName.toLowerCase(Locale.US).trim();
        return n.endsWith(".exe") ? n.substring(0, n.length() - 4) : n;
    }

    /** Task manager: the user picked an affinity for this process name; it stays until the game exits. */
    public static void setManualAffinity(String processName, int mask) {
        String k = key(processName);
        if (mask == 0) overrides.remove(k); else overrides.put(k, mask);
        for (Map.Entry<Integer, String> e : guestProcesses().entrySet())
            if (e.getValue().equals(k) && mask != 0) ProcessHelper.nativeSetAllThreadsAffinity(e.getKey(), mask);
    }

    /** Linux pid of a guest process by its (Windows) exe name, or 0. */
    public static int findPid(String processName) {
        String k = key(processName);
        for (Map.Entry<Integer, String> e : guestProcesses().entrySet())
            if (e.getValue().equals(k)) return e.getKey();
        return 0;
    }

    private GuestScheduler() {}

    /**
     * @param mask64 affinity for 64-bit processes (0 = none)
     * @param mask32 affinity for 32-bit processes (0 = none)
     * @param sim    simulation profile or null
     */
    public static synchronized void start(final int mask64, final int mask32, final SimProfile sim) {
        stop();
        final int simMask = sim != null ? sim.coreMask() : 0;
        final int cpuPercent = sim != null ? sim.cpuPercent : 100;
        final int ramMb = sim != null ? sim.ramAvailableMb : 0;
        final int eff64 = combine(mask64, simMask);
        final int eff32 = combine(mask32, simMask);
        running = true;

        {
            affinityThread = new Thread(() -> affinityLoop(eff64, eff32), "VnAffinity");
            affinityThread.setDaemon(true);
            affinityThread.start();
        }
        if (cpuPercent < 100) {
            quotaThread = new Thread(() -> quotaLoop(cpuPercent), "VnCpuQuota");
            quotaThread.setDaemon(true);
            quotaThread.start();
        }
        if (ramMb > 0) {
            ramThread = new Thread(() -> ramLoop(ramMb), "VnRamLimit");
            ramThread.setDaemon(true);
            ramThread.start();
        }
        log("scheduler: affinity64=" + hex(eff64) + " affinity32=" + hex(eff32)
                + (sim != null && sim.limitsAnything() ? " simulation=[" + sim.name + ": " + sim.describe() + "]" : ""));
    }

    public static synchronized void stop() {
        running = false;
        for (Thread t : new Thread[] {affinityThread, quotaThread, ramThread}) if (t != null) t.interrupt();
        affinityThread = quotaThread = ramThread = null;
        synchronized (stopped) {
            for (int pid : stopped) Process.sendSignal(pid, 18); // SIGCONT
            stopped.clear();
        }
        wow64Cache.clear();
        overrides.clear();
        try {
            ProcessHelper.nativeSetBallast(0);
        }
        catch (Throwable ignored) {
        }
    }

    /** Simulation mask wins when the affinity is unset; otherwise intersect (never empty). */
    private static int combine(int affinity, int simMask) {
        if (simMask == 0) return affinity;
        if (affinity == 0) return simMask;
        int both = affinity & simMask;
        return both != 0 ? both : simMask;
    }

    private static String hex(int mask) {
        return mask == 0 ? "none" : "0x" + Integer.toHexString(mask);
    }

    private static void log(String text) {
        try {
            ProcessHelper.emitDebugLine("[vnsched] " + text);
        }
        catch (Throwable ignored) {
        }
    }

    // ---- guest process discovery ----

    private static String readSmall(File file) {
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        }
        catch (Exception e) {
            return null;
        }
    }

    private static String exeName(File proc) {
        String cmdline = readSmall(new File(proc, "cmdline"));
        if (cmdline == null) return null;
        int end = cmdline.indexOf('\0');
        String first = (end >= 0 ? cmdline.substring(0, end) : cmdline).trim();
        if (first.isEmpty()) return null;
        int slash = Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\'));
        String name = (slash >= 0 ? first.substring(slash + 1) : first).toLowerCase(Locale.US);
        return name.endsWith(".exe") ? name.substring(0, name.length() - 4) : null;
    }

    private static boolean skipped(String name) {
        for (String s : SKIP) if (name.equals(s)) return true;
        return false;
    }

    /** Guest game processes: pid -> lower-case name without ".exe". */
    private static Map<Integer, String> guestProcesses() {
        Map<Integer, String> result = new HashMap<>();
        File[] list = new File("/proc").listFiles();
        if (list == null) return result;
        for (File f : list) {
            String n = f.getName();
            if (n.isEmpty() || n.charAt(0) < '0' || n.charAt(0) > '9') continue;
            String name = exeName(f);
            if (name == null || skipped(name)) continue;
            try {
                result.put(Integer.parseInt(n), name);
            }
            catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    private static boolean isWow64(int pid) {
        Boolean cached = wow64Cache.get(pid);
        if (cached != null) return cached;
        String maps = readSmall(new File("/proc/" + pid + "/maps"));
        if (maps == null || maps.isEmpty()) return false;
        boolean wow = maps.contains("wow64");
        // Only trust a "no" once the process has loaded enough to tell (wow64.dll is mapped early).
        if (wow || maps.length() > 20000) wow64Cache.put(pid, wow);
        return wow;
    }

    // ---- affinity ----

    private static void affinityLoop(int mask64, int mask32) {
        final long begin = System.currentTimeMillis();
        final Set<Integer> reported = new HashSet<>();
        while (running) {
            try {
                for (Map.Entry<Integer, String> e : guestProcesses().entrySet()) {
                    int pid = e.getKey();
                    boolean wow = isWow64(pid);
                    int mask = wow ? mask32 : mask64;
                    if (mask == 0) mask = wow ? mask64 : mask32;
                    Integer manual = overrides.get(e.getValue());
                    if (manual != null) mask = manual;
                    if (mask == 0) continue;
                    int changed = ProcessHelper.nativeSetAllThreadsAffinity(pid, mask);
                    if (changed != 0 && reported.size() < 40 && reported.add(pid * 2 + (changed > 0 ? 1 : 0))) {
                        log((changed > 0 ? "affinity set " : "affinity failed ") + e.getValue() + " pid=" + pid
                                + (wow ? " (32-bit) " : " (64-bit) ") + hex(mask) + " threads=" + changed);
                    }
                }
                Thread.sleep(System.currentTimeMillis() - begin < 20000 ? 500 : 1500);
            }
            catch (InterruptedException e) {
                return;
            }
            catch (Throwable t) {
                log("affinity error: " + t);
                try { Thread.sleep(2000); } catch (InterruptedException i) { return; }
            }
        }
    }

    // ---- CPU quota ----

    private static void quotaLoop(int percent) {
        final long periodNs = 40_000_000L;
        final long runNs = periodNs * percent / 100;
        Map<Integer, String> procs = new HashMap<>();
        long lastScan = 0;
        while (running) {
            try {
                long now = System.nanoTime();
                if (now - lastScan > 500_000_000L || procs.isEmpty()) {
                    procs = guestProcesses();
                    lastScan = now;
                }
                long start = System.nanoTime();
                sleepNs(runNs);
                if (!running) break;
                synchronized (stopped) {
                    for (int pid : procs.keySet()) {
                        Process.sendSignal(pid, 19); // SIGSTOP
                        stopped.add(pid);
                    }
                }
                sleepNs(periodNs - (System.nanoTime() - start));
                synchronized (stopped) {
                    for (int pid : stopped) Process.sendSignal(pid, 18); // SIGCONT
                    stopped.clear();
                }
            }
            catch (InterruptedException e) {
                break;
            }
        }
        synchronized (stopped) {
            for (int pid : stopped) Process.sendSignal(pid, 18);
            stopped.clear();
        }
    }

    private static void sleepNs(long ns) throws InterruptedException {
        if (ns <= 0) return;
        Thread.sleep(ns / 1_000_000L, (int) (ns % 1_000_000L));
    }

    // ---- RAM ballast ----

    private static long memAvailableMb() {
        String text = readSmall(new File("/proc/meminfo"));
        if (text == null) return -1;
        for (String line : text.split("\n")) {
            if (line.startsWith("MemAvailable:")) {
                String[] p = line.trim().split("\\s+");
                try {
                    return Long.parseLong(p[1]) / 1024;
                }
                catch (Exception e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static void ramLoop(int targetFreeMb) {
        long ballast = 0;
        long lastLog = 0;
        while (running) {
            try {
                long avail = memAvailableMb();
                if (avail >= 0) {
                    // Ballast is counted in MemAvailable's complement: add it when too much is free, drop it when too little.
                    long diff = avail - targetFreeMb;
                    if (Math.abs(diff) > 128) {
                        long want = Math.max(0, ballast + diff);
                        want = Math.min(want, Math.max(0, avail + ballast - 256)); // always leave the system 256 MB
                        ballast = ProcessHelper.nativeSetBallast(want);
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastLog > 15000) {
                        lastLog = now;
                        log("ram: free=" + avail + " MB target=" + targetFreeMb + " MB ballast=" + ballast + " MB");
                    }
                }
                Thread.sleep(2000);
            }
            catch (InterruptedException e) {
                break;
            }
            catch (Throwable t) {
                log("ram error: " + t);
                break;
            }
        }
    }
}
