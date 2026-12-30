package com.winlator.cmod.core;

import android.content.SharedPreferences;
import android.system.Os;
import android.system.OsConstants;

import com.winlator.cmod.widget.NativeX11View;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Low-overhead performance log: every few seconds writes which processes and threads use
 * the CPU (from /proc of our own processes: the app, Wine, wineserver, ...), the CPU
 * clocks, and the native X server's window-copy counters into the game log.
 *
 * Unlike the VN media debug toggle it adds no Wine/GStreamer tracing, so the numbers
 * are close to a normal run. Nothing leaves the device; it only writes to the log file.
 */
public final class VnPerfLog {
    public static final String PREF_KEY = "enable_vn_perf_log";
    private static final long INTERVAL_MS = 3000;
    private static final int TOP_THREADS = 14;

    private static Thread thread;
    private static volatile boolean running;
    private static boolean capturing;
    private static volatile android.os.PowerManager powerManager;

    private VnPerfLog() {}

    public static boolean isEnabled(SharedPreferences preferences) {
        // The full debug log has frame rate and CPU in it too: one run must be enough.
        return preferences.getBoolean(PREF_KEY, false) || VnMediaDebug.isFullEnabled(preferences);
    }

    public static synchronized void start(android.content.Context context, NativeX11View view) {
        if (running) return;
        running = true;
        powerManager = (android.os.PowerManager) context.getSystemService(android.content.Context.POWER_SERVICE);
        if (view != null) {
            NativeX11View.setDiagnosticsCapture(true);
            capturing = true;
        }
        thread = new Thread(() -> run(view), "VnPerfLog");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    public static synchronized void stop() {
        running = false;
        if (thread != null) thread.interrupt();
        thread = null;
        // Only touch the native library if capture was started (stop() runs on every exit).
        if (capturing) {
            capturing = false;
            NativeX11View.setDiagnosticsCapture(false);
        }
    }

    public static void log(String line) {
        ProcessHelper.emitDebugLine("[vnperf] " + line);
    }

    private static final class Sample {
        final String process, name;
        final long ticks;
        Sample(String process, String name, long ticks) {
            this.process = process;
            this.name = name;
            this.ticks = ticks;
        }
    }

    private static void run(NativeX11View view) {
        long clockTicks = 100;
        try {
            clockTicks = Os.sysconf(OsConstants._SC_CLK_TCK);
        }
        catch (Throwable ignored) {
        }
        final int cores = Runtime.getRuntime().availableProcessors();
        log("started: CPU % below = share of ONE core (" + cores + " cores = " + (cores * 100)
                + "%).");

        Map<String, Sample> previous = sampleThreads();
        long previousTime = System.nanoTime();
        long[] previousCopies = view != null ? view.getCopyMetrics() : null;
        Map<String, String> processNames = new HashMap<>();
        int elapsed = 0;

        while (running) {
            try {
                Thread.sleep(INTERVAL_MS);
            }
            catch (InterruptedException e) {
                break;
            }
            if (!running) break;
            elapsed += (int)(INTERVAL_MS / 1000);

            Map<String, Sample> current = sampleThreads();
            long now = System.nanoTime();
            double seconds = (now - previousTime) / 1e9;
            double tickScale = 100.0 / (clockTicks * seconds);

            HashMap<String, Double> perProcess = new HashMap<>();
            ArrayList<Object[]> threads = new ArrayList<>();
            double total = 0;
            for (Map.Entry<String, Sample> entry : current.entrySet()) {
                Sample sample = entry.getValue();
                Sample before = previous.get(entry.getKey());
                long delta = sample.ticks - (before != null ? before.ticks : 0);
                if (delta <= 0) continue;
                double percent = delta * tickScale;
                total += percent;
                perProcess.merge(sample.process, percent, Double::sum);
                threads.add(new Object[]{percent, sample.process + "/" + sample.name});
            }

            StringBuilder line = new StringBuilder();
            line.append(String.format(Locale.US, "t=%ds total=%.0f%% (%.1f%% of all %d cores) |", elapsed, total, total / cores, cores));
            ArrayList<Map.Entry<String, Double>> processes = new ArrayList<>(perProcess.entrySet());
            Collections.sort(processes, (a, b) -> Double.compare(b.getValue(), a.getValue()));
            for (int i = 0; i < processes.size() && i < 8; i++) {
                if (processes.get(i).getValue() < 0.5) break;
                line.append(String.format(Locale.US, " %s %.0f%%", processes.get(i).getKey(), processes.get(i).getValue()));
            }
            log(line.toString());

            Collections.sort(threads, (a, b) -> Double.compare((Double)b[0], (Double)a[0]));
            line.setLength(0);
            line.append("threads:");
            for (int i = 0; i < threads.size() && i < TOP_THREADS; i++) {
                double percent = (Double)threads.get(i)[0];
                if (percent < 1) break;
                line.append(String.format(Locale.US, " %s %.0f%%;", threads.get(i)[1], percent));
            }
            log(line.toString());

            String clocks = readClocks(cores);
            if (clocks != null) log(clocks);
            log(readGpu());
            String thermal = readThermal();
            if (thermal != null) log(thermal);
            android.view.Display display = view != null ? view.getDisplay() : null;
            if (display != null) {
                int[] buffer = view.getBufferSize();
                log(String.format(Locale.US, "panel %.0f Hz, compositor buffer %s", display.getRefreshRate(),
                        buffer[0] > 0 ? buffer[0] + "x" + buffer[1] : "view size"));
            }

            if (view != null) {
                long[] copies = view.getCopyMetrics();
                if (copies != null && previousCopies != null && copies.length >= 5) {
                    log(String.format(Locale.US,
                            "x11 copies/s: gpu_alias=%.1f cpu_copy=%.1f (%.1f MB/s) alias_materialize=%.1f get_image=%.1f",
                            (copies[0] - previousCopies[0]) / seconds, (copies[1] - previousCopies[1]) / seconds,
                            (copies[2] - previousCopies[2]) / seconds / (1024 * 1024),
                            (copies[3] - previousCopies[3]) / seconds, (copies[4] - previousCopies[4]) / seconds));
                }
                if (copies != null) previousCopies = copies;
                StringBuilder frames = new StringBuilder("frames:");
                for (com.winlator.cmod.widget.hud.FrameSource source : com.winlator.cmod.widget.hud.FrameSource.parse(view.getFrameSources()))
                    frames.append(String.format(Locale.US, " %s %dx%d pid=%d%s%s %.1f fps;", source.getKind(), source.getWidth(), source.getHeight(),
                            source.getPid(), source.getVisible() ? "" : " hidden", source.getEngine().isEmpty() ? "" : " " + source.getEngine(), source.getFps()));
                log(frames.toString());
                String[] diagnostics = NativeX11View.takeDiagnostics();
                if (diagnostics != null) {
                    // X11Metrics is once per second; keep the newest of each kind to bound the log.
                    HashMap<String, String> newest = new HashMap<>();
                    for (String message : diagnostics) {
                        int space = message.indexOf(' ');
                        newest.put(space > 0 ? message.substring(0, space) : message, message);
                    }
                    for (String message : newest.values()) log("x11 " + message);
                }
            }

            previous = current;
            previousTime = now;
        }
    }

    /** Whether the phone is throttling: status 0 none ... 6 shutdown; headroom 1.0 = throttling starts. */
    private static String readThermal() {
        android.os.PowerManager power = powerManager;
        if (power == null || android.os.Build.VERSION.SDK_INT < 29) return null;
        String line = "thermal: status=" + power.getCurrentThermalStatus();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            float headroom = power.getThermalHeadroom(10);
            if (!Float.isNaN(headroom)) line += String.format(Locale.US, " headroom_10s=%.2f", headroom);
        }
        return line;
    }

    /** CPU time of every thread of every process we can read (our own uid). */
    private static Map<String, Sample> sampleThreads() {
        HashMap<String, Sample> samples = new HashMap<>();
        File[] processes = new File("/proc").listFiles();
        if (processes == null) return samples;
        for (File process : processes) {
            String pid = process.getName();
            if (pid.isEmpty() || !Character.isDigit(pid.charAt(0))) continue;
            File[] tasks = new File(process, "task").listFiles();
            if (tasks == null) continue;
            String processName = processName(process);
            if (processName == null) continue;
            for (File task : tasks) {
                String stat = readSmall(new File(task, "stat"));
                if (stat == null) continue;
                int open = stat.indexOf('('), close = stat.lastIndexOf(')');
                if (open < 0 || close < open) continue;
                String[] fields = stat.substring(close + 2).split(" ");
                if (fields.length < 13) continue;
                try {
                    long ticks = Long.parseLong(fields[11]) + Long.parseLong(fields[12]);
                    samples.put(pid + "/" + task.getName(),
                            new Sample(processName + "[" + pid + "]", stat.substring(open + 1, close), ticks));
                }
                catch (NumberFormatException ignored) {
                }
            }
        }
        return samples;
    }

    private static String processName(File process) {
        String cmdline = readSmall(new File(process, "cmdline"));
        if (cmdline == null) return null;
        int end = cmdline.indexOf('\0');
        String first = end >= 0 ? cmdline.substring(0, end) : cmdline;
        first = first.trim();
        if (first.isEmpty()) {
            String comm = readSmall(new File(process, "comm"));
            return comm != null ? comm.trim() : "?";
        }
        int slash = Math.max(first.lastIndexOf('/'), first.lastIndexOf('\\'));
        return slash >= 0 ? first.substring(slash + 1) : first;
    }

    private static String readClocks(int cores) {
        StringBuilder line = new StringBuilder("clocks MHz (cur/max):");
        boolean any = false;
        for (int i = 0; i < cores; i++) {
            String cur = readSmall(new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq"));
            String max = readSmall(new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq"));
            if (cur == null || max == null) continue;
            try {
                line.append(String.format(Locale.US, " %d/%d", Long.parseLong(cur.trim()) / 1000, Long.parseLong(max.trim()) / 1000));
                any = true;
            }
            catch (NumberFormatException ignored) {
            }
        }
        return any ? line.toString() : null;
    }

    private static final String KGSL = "/sys/class/kgsl/kgsl-3d0/";

    /** Adreno load and clock (kgsl sysfs); tells a GPU-bound game from one that waits on something else. */
    private static String readGpu() {
        StringBuilder line = new StringBuilder("gpu:");
        String busy = readSmall(new File(KGSL + "gpu_busy_percentage"));
        if (busy != null) line.append(" busy=").append(busy.trim().replace(" ", ""));
        else {
            // "busy total" in the last sampling window
            String gpubusy = readSmall(new File(KGSL + "gpubusy"));
            if (gpubusy != null) {
                String[] parts = gpubusy.trim().split("\\s+");
                try {
                    long b = Long.parseLong(parts[0]), t = Long.parseLong(parts[1]);
                    line.append(" busy=").append(t > 0 ? (b * 100 / t) + "%" : "0%");
                }
                catch (RuntimeException ignored) {
                    line.append(" busy=?");
                }
            }
            else line.append(" busy=n/a");
        }
        String clock = readSmall(new File(KGSL + "gpuclk"));
        if (clock == null) clock = readSmall(new File(KGSL + "devfreq/cur_freq"));
        String max = readSmall(new File(KGSL + "max_gpuclk"));
        if (max == null) max = readSmall(new File(KGSL + "devfreq/max_freq"));
        line.append(" clock MHz=").append(mhz(clock)).append('/').append(mhz(max));
        return line.toString();
    }

    /** Current GPU clock, or -1. */
    public static int gpuClockMhz() {
        String clock = readSmall(new File(KGSL + "gpuclk"));
        if (clock == null) clock = readSmall(new File(KGSL + "devfreq/cur_freq"));
        try {
            return clock == null ? -1 : (int) (Long.parseLong(clock.trim()) / 1000000);
        }
        catch (NumberFormatException e) {
            return -1;
        }
    }

    private static String mhz(String hz) {
        if (hz == null) return "n/a";
        try {
            return String.valueOf(Long.parseLong(hz.trim()) / 1000000);
        }
        catch (NumberFormatException e) {
            return "?";
        }
    }

    private static String readSmall(File file) {
        try {
            byte[] data = Files.readAllBytes(file.toPath());
            return new String(data, StandardCharsets.UTF_8);
        }
        catch (Throwable e) {
            return null;
        }
    }
}
