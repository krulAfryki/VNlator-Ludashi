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
 */
public final class GuestScheduler {
    private static final String[] SKIP = {"winhandler", "services", "explorer", "winedevice", "wineboot", "plugplay", "vnclip", "vndisc",
            "svchost", "rpcss", "conhost", "start", "tabtip", "winemenubuilder", "wineconsole", "wmplayer", "wfm", "rundll32"};

    /** Exe name (lower case, without ".exe") of the game being started, or null: it is never taken for a helper. */
    private static volatile String gameExe;

    public static void setGameExe(String fileName) {
        gameExe = fileName == null ? null : key(fileName);
    }

    private static volatile boolean running;
    /** The game is stopped (background, pause): no new threads to place, so no need to wake up often. */
    private static volatile boolean paused;

    public static void setPaused(boolean value) {
        paused = value;
    }
    private static Thread affinityThread;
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
     */
    public static synchronized void start(final int mask64, final int mask32) {
        stop();
        running = true;
        paused = false;
        affinityThread = new Thread(() -> affinityLoop(mask64, mask32), "VnAffinity");
        affinityThread.setDaemon(true);
        affinityThread.start();
        log("scheduler: affinity64=" + hex(mask64) + " affinity32=" + hex(mask32));
    }

    public static synchronized void stop() {
        running = false;
        if (affinityThread != null) affinityThread.interrupt();
        affinityThread = null;
        wow64Cache.clear();
        overrides.clear();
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

    private static String program(File proc) {
        String cmdline = readSmall(new File(proc, "cmdline"));
        if (cmdline == null) return null;
        int end = cmdline.indexOf('\0');
        String first = (end >= 0 ? cmdline.substring(0, end) : cmdline).trim();
        return first.isEmpty() ? null : first;
    }

    private static String exeName(String first) {
        if (first == null) return null;
        int slash = Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\'));
        String name = (slash >= 0 ? first.substring(slash + 1) : first).toLowerCase(Locale.US);
        return name.endsWith(".exe") ? name.substring(0, name.length() - 4) : null;
    }

    /**
     * Whether the process [name] (lower case, without ".exe") started as [program] (the first word of its command
     * line, may be null) is one of Wine's or our own helpers. Games have launchers called start.exe or
     * services.exe too: with a path, only a program in the Windows folder or in our helper folder counts; without
     * one, every listed name except the game's own.
     */
    static boolean isHelper(String name, String program, String game) {
        // Programs the test suite runs inside the container.
        if (program != null && program.indexOf(":\\") == 1 && program.toLowerCase(Locale.US).startsWith("\\vnsuite\\", 2)) return true;
        boolean listed = false;
        for (String s : SKIP) listed |= name.equals(s);
        if (!listed) return false;
        if (program != null && program.indexOf(":\\") == 1) {
            String path = program.toLowerCase(Locale.US);
            return path.startsWith("\\windows\\", 2) || path.startsWith("\\vnprobe\\", 2);
        }
        return !name.equals(game);
    }

    /** [isHelper] for a window: [className] is its WM_CLASS (the exe name), [pid] the Linux process or 0. */
    public static boolean isHelperWindow(String className, int pid) {
        return isHelper(key(className), pid > 0 ? program(new File("/proc/" + pid)) : null, gameExe);
    }

    /** Guest game processes: pid -> lower-case name without ".exe". */
    public static Map<Integer, String> guestProcesses() {
        Map<Integer, String> result = new HashMap<>();
        File[] list = new File("/proc").listFiles();
        if (list == null) return result;
        for (File f : list) {
            String n = f.getName();
            if (n.isEmpty() || n.charAt(0) < '0' || n.charAt(0) > '9') continue;
            String program = program(f);
            String name = exeName(program);
            if (name == null || isHelper(name, program, gameExe)) continue;
            try {
                result.put(Integer.parseInt(n), name);
            }
            catch (NumberFormatException ignored) {
            }
        }
        return result;
    }

    /**
     * The Windows name (lower case, with ".exe") of a process, from the first word of its command line and its
     * thread name, which Wine sets to the exe's (cut to 15 characters); null for a Linux program. A program started
     * by a command line without the extension ("winedbg --auto ...") has no ".exe" in the first word.
     */
    static String programName(String first, String comm) {
        if (first == null) return null;
        String name = first.substring(Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\')) + 1).toLowerCase(Locale.US);
        if (name.endsWith(".exe")) return name;
        String thread = comm == null ? "" : comm.trim().toLowerCase(Locale.US);
        if (thread.endsWith(".exe")) return thread;
        if (first.indexOf(":\\") == 1 || thread.startsWith(name + ".e") || name.equals("winedbg")) return name + ".exe";
        for (String known : SKIP) if (name.equals(known)) return name + ".exe";
        return null;
    }

    /** Every Windows program of the container, Wine's own included: pid -> lower-case exe name. */
    public static Map<Integer, String> allPrograms() {
        Map<Integer, String> result = new HashMap<>();
        File[] list = new File("/proc").listFiles();
        if (list == null) return result;
        for (File f : list) {
            String n = f.getName();
            if (n.isEmpty() || n.charAt(0) < '0' || n.charAt(0) > '9') continue;
            String name = programName(program(f), readSmall(new File(f, "comm")));
            if (name == null) continue;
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
                if (paused) {
                    Thread.sleep(1500);
                    continue;
                }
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
}
