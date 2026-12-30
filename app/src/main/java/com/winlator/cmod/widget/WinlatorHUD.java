package com.winlator.cmod.widget;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.CPUStatus;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.VnPerfLog;
import com.winlator.cmod.widget.hud.FrameSource;
import com.winlator.cmod.widget.hud.HudContent;
import com.winlator.cmod.widget.hud.HudPanel;
import com.winlator.cmod.widget.hud.HudSampler;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.widget.gpu.KgslLoadFallback;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;

public class WinlatorHUD extends View {
    public static final String PREFS = "winlator_hud";
    private static final String KEY_X = "hud_x";
    private static final String KEY_Y = "hud_y";
    private static final String KEY_VIS = "hud_vis";
    public static final String KEY_SHOW = "hud_show";
    private static final String KEY_SHOW_V2 = "hud_show_v2";
    private static final String KEY_SCALE = "hud_scale";
    private static final String KEY_ALPHA = "hud_alpha_int";
    public static final String KEY_VERT = "hud_vertical";
    public static final String KEY_DUAL_CELL = "hud_dual_cell_correction";
    /** The HUD stays where it is and touches go through it to the game. */
    public static final String KEY_LOCK = "hud_locked";

    public static final int SHOW_FPS = 1;
    public static final int SHOW_GPU_USAGE = 1 << 1;
    public static final int SHOW_CPU_USAGE = 1 << 2;
    public static final int SHOW_POWER = 1 << 3;
    public static final int SHOW_RENDERER = 1 << 5;
    public static final int SHOW_RAM = 1 << 6;
    public static final int SHOW_GPU_NAME = 1 << 7;
    public static final int SHOW_CPU_TEMP = 1 << 8;
    public static final int SHOW_BATTERY_TEMP = 1 << 9;
    public static final int SHOW_CHARGE_STATE = 1 << 10;
    public static final int SHOW_FRAME_TIME = 1 << 11;
    public static final int SHOW_FRAME_GRAPH = 1 << 12;
    /** Every window that draws, with the graphics interface it uses and its own frame rate. */
    public static final int SHOW_SOURCES = 1 << 13;
    /** Size of the game's picture, pictures shown per second and the refresh rate of the panel. */
    public static final int SHOW_SCREEN = 1 << 14;
    public static final int SHOW_CORES = 1 << 15;
    public static final int SHOW_CORE_CLOCKS = 1 << 16;
    public static final int SHOW_BUSY_THREAD = 1 << 17;
    public static final int SHOW_GAME_RAM = 1 << 18;
    public static final int SHOW_MOVIE = 1 << 19;
    public static final int SHOW_BATTERY_LEVEL = 1 << 20;
    public static final int SHOW_CLOCK = 1 << 21;
    public static final int SHOW_SETUP = 1 << 22;
    public static final int SHOW_GPU_CLOCK = 1 << 23;
    private static final int SHOW_ALL = (1 << 24) - 1 & ~(1 << 4);

    private static final int LEGACY_SHOW_DEFAULT = 0x6F;
    private static final int SHOW_DEFAULT = SHOW_FPS | SHOW_FRAME_TIME | SHOW_SOURCES | SHOW_MOVIE | SHOW_CPU_USAGE | SHOW_CPU_TEMP
            | SHOW_BUSY_THREAD | SHOW_GPU_USAGE | SHOW_RAM | SHOW_POWER | SHOW_CHARGE_STATE;

    /** Ready-made selections, in the order the sidebar shows them. */
    public static final int[] PRESETS = {
            SHOW_FPS,
            SHOW_CLOCK | SHOW_BATTERY_LEVEL | SHOW_CHARGE_STATE | SHOW_BATTERY_TEMP,
            SHOW_DEFAULT,
            SHOW_ALL
    };

    private static final long STATS_INTERVAL_MS = 1000L;
    private static final long BATT_REGISTER_INTERVAL_NS = 5_000_000_000L;
    private static final float DRAG_THRESH = 10f;

    private static final String[] GPU_STATIC_PATHS = {
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/class/misc/mali0/device/utilization",
            "/sys/class/misc/mali0/device/gpuinfo",
            "/sys/devices/platform/mali/utilization",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/devices/platform/gpusysfs/gpu_busy",
            "/sys/class/misc/pvrsrvkm/device/utilisation",
            "/sys/class/pvr/utilisation",
            "/sys/class/pvr/gpu_utilisation",
            "/sys/class/drm/card0/device/gpu_busy_percent",
            "/sys/class/devfreq/gpu/load",
            "/sys/kernel/ged/hal/gpu_utilization",
            "/sys/module/ged/parameters/gpu_loading",
            "/proc/mtk_mali/utilization"
    };

    private static final String[] GPU_USAGE_FILES = {
            "gpu_busy_percentage", "gpu_busy_percent", "gpu_load", "utilisation",
            "utilization", "load", "gpu_busy", "gpuinfo"
    };

    private static final String[] GPU_NODE_TOKENS = {
            "gpu", "mali", "g3d", "kgsl", "panfrost", "pvr", "powervr", "xclipse", "sgpu"
    };

    private static final String[] CURRENT_CHANNELS = {
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/bms/current_now",
            "/sys/class/power_supply/main/current_now"
    };

    private static final String[] VOLTAGE_CHANNELS = {
            "/sys/class/power_supply/battery/voltage_now",
            "/sys/class/power_supply/bms/voltage_now",
            "/sys/class/power_supply/main/voltage_now"
    };

    private static final String[] POWER_CHANNELS = {
            "/sys/class/power_supply/battery/power_now",
            "/sys/class/power_supply/bms/power_now",
            "/sys/class/power_supply/main/power_now"
    };

    private HudPanel panel;
    /** Written by the stats thread and the UI thread, each its own fields; read when the lines are made. */
    private final HudContent content = new HudContent();
    private HudSampler sampler;

    private volatile int showMask = SHOW_DEFAULT;
    private float hudAlpha = 1f;
    private volatile boolean userEnabled = false;
    private volatile boolean rendererActive = false;
    private boolean vertical = false;

    private final SharedPreferences prefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sharedPreferences, key) -> {
                if (KEY_LOCK.equals(key)) { locked = sharedPreferences.getBoolean(KEY_LOCK, false); return; }
                if (KEY_VERT.equals(key)) { uiHandler.post(this::readLayout); return; }
                if (!KEY_SHOW.equals(key)) return;
                uiHandler.post(() -> {
                    // Read the latest value: several toggles may change before this runs.
                    int newMask = readShowMask(sharedPreferences);
                    if (showMask == newMask) return;
                    showMask = newMask;
                    if ((newMask & SHOW_GPU_USAGE) == 0) stopGpuSampling();
                    panel.resetWidth();
                    refresh();
                    // Values that were not collected so far.
                    if (userEnabled) startStatsThread();
                });
            };

    private volatile boolean locked;
    /** Without the native X server: when the game's window was drawn, a ring; guarded by itself. */
    private final long[] ownFrames = new long[256];
    private long ownFrameCount;
    private boolean nativeSource;
    private long shownCount = -1, shownNs;
    private VulkanRendererControls frameGenerationSource = null;
    private long lastGeneratedFrames = 0, generatedNs;
    private boolean generatedCounterPrimed = false;
    private boolean frameGenerationActive = false;

    private volatile String gpuNameLabel = "GPU";
    private volatile String rendererLabel = "Vulkan";
    private boolean isNative = false;
    private boolean mesaRendererActive = false;

    private float touchX, touchY, startX, startY;
    private boolean dragging = false;
    private long touchDownMs = 0;
    private boolean redrawScheduled = false;

    private HandlerThread statsThread = null;
    private volatile Handler statsHandler = null;
    /** A thread that was told to quit may still be sampling when the next one starts. */
    private final Object statsLock = new Object();
    private final Runnable statsRunnable = this::doStats;

    private final BatteryManager batteryManager;
    private final IntentFilter batteryIntentFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private Intent cachedBatteryIntent = null;
    private long lastBatteryRegisterNs = 0;

    private String[] gpuPaths = new String[0];
    private boolean gpuUnavailable;
    private int gpuConsecutiveFailures;
    private Long lastMaliGpuInfoMs;
    private long lastMaliGpuInfoWallMs;
    private boolean battFailed = false;

    private final Runnable redrawRunnable = () -> {
        redrawScheduled = false;
        try {
            if (!nativeSource) readOwnFrames();
            refresh();
        } catch (Throwable e) { fail("redraw", e); }
        if (getVisibility() == VISIBLE) scheduleRedraw();
    };

    public WinlatorHUD(Context context) {
        this(context, null);
    }

    public WinlatorHUD(Context context, AttributeSet attrs) {
        super(context, attrs);
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        batteryManager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);

        panel = new HudPanel(context.getResources().getDisplayMetrics().density);
        detectGpuPathsOnce();
        detectGpuNameOnce();
        loadPrefs();
        refreshBackendRenderer(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private void detectGpuNameOnce() {
        try {
            String name = sanitizeGpuName(GPUInformation.getSystemRenderer());
            if (isUsefulGpuName(name)) {
                gpuNameLabel = name;
            }
        } catch (Throwable ignored) {}
    }

    private String sanitizeGpuName(String name) {
        if (name == null) return "";
        return name.trim().replaceFirst("(?i)^wrapper\\s*[:\\-]?\\s*", "").trim();
    }

    private boolean isUsefulGpuName(String name) {
        if (name == null) return false;
        String value = name.trim();
        if (value.isEmpty()) return false;
        String lower = value.toLowerCase(Locale.US);
        return !"unknown".equals(lower) && !"device".equals(lower) && !"n/a".equals(lower);
    }

    private String resolveBackendRenderer() {
        try {
            Context context = getContext();
            if (context instanceof XServerDisplayActivity) {
                XServerDisplayActivity activity = (XServerDisplayActivity) context;
                XServerRendererView view = activity.getXServerView();

                if (view != null) return activity.getHudGraphicsFallback();
            }
        } catch (Throwable ignored) {}
        return "Vulkan";
    }

    private void refreshBackendRenderer(boolean relayout) {
        if (mesaRendererActive) return;
        rendererLabel = resolveBackendRenderer();
        if (relayout) refresh();
    }

    private void detectGpuPathsOnce() {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (String path : GPU_STATIC_PATHS) {
            try {
                if (new File(path).canRead()) found.add(path);
            } catch (Exception ignored) {}
        }

        scanGpuNodesOnce(new File("/sys/class/devfreq"), found);
        scanGpuNodesOnce(new File("/sys/devices/virtual/devfreq"), found);
        scanPlatformGpuNodesOnce(new File("/sys/devices/platform"), found);

        gpuPaths = found.toArray(new String[0]);
        gpuUnavailable = gpuPaths.length == 0;
    }

    private void scanGpuNodesOnce(File root, LinkedHashSet<String> found) {
        try {
            if (!root.isDirectory()) return;
            File[] nodes = root.listFiles(File::isDirectory);
            if (nodes == null) return;
            for (File node : nodes) {
                if (!looksLikeGpuNode(node.getPath())) continue;
                addGpuUsageFiles(node, found);
            }
        } catch (Exception ignored) {}
    }

    private void scanPlatformGpuNodesOnce(File root, LinkedHashSet<String> found) {
        try {
            if (!root.isDirectory()) return;
            File[] nodes = root.listFiles(File::isDirectory);
            if (nodes == null) return;
            for (File node : nodes) {
                if (!looksLikeGpuNode(node.getName())) continue;
                addGpuUsageFiles(node, found);
            }
        } catch (Exception ignored) {}
    }

    private void addGpuUsageFiles(File node, LinkedHashSet<String> found) {
        for (String fileName : GPU_USAGE_FILES) {
            File candidate = new File(node, fileName);
            if (candidate.canRead()) found.add(candidate.getPath());
        }
    }

    private boolean looksLikeGpuNode(String path) {
        String lower = path.toLowerCase(Locale.US);
        for (String token : GPU_NODE_TOKENS) {
            if (lower.contains(token)) return true;
        }
        return false;
    }

    /** A frame of the game's window, counted by the Java X server. */
    public void onFrame() {
        if (!rendererActive && !userEnabled) return;
        synchronized (ownFrames) { ownFrames[(int) (ownFrameCount++ % ownFrames.length)] = System.nanoTime(); }
    }

    public void update() {
        onFrame();
    }

    private void readOwnFrames() {
        int[] ages;
        long now = System.nanoTime();
        synchronized (ownFrames) {
            ages = new int[(int) Math.min(ownFrameCount, ownFrames.length)];
            for (int i = 0; i < ages.length; i++)
                ages[i] = (int) Math.min(5_000_000, (now - ownFrames[(int) ((ownFrameCount - 1 - i) % ownFrames.length)]) / 1000);
        }
        content.sources = ages.length == 0 ? Collections.emptyList() : Collections.singletonList(
                new FrameSource(0, 0, FrameSource.Kind.PRESENT, 0, 0, true, rendererLabel, ages));
        countGeneratedFrames();
    }

    /** What the native X server counted (NativeScreen::DescribeFrames). */
    public void onFrameSources(String[] lines) {
        if (lines == null || lines.length == 0 || !userEnabled) return;
        try {
            readFrameSources(lines);
        } catch (Throwable e) { fail("frames", e); }
    }

    private void readFrameSources(String[] lines) {
        nativeSource = true;
        content.sources = FrameSource.parse(lines);
        long shown = Long.parseLong(lines[0]), now = System.nanoTime();
        if (shownCount < 0 || shown < shownCount || now - shownNs > 3_000_000_000L) {
            shownCount = shown; shownNs = now;
        } else if (now - shownNs >= 900_000_000L) {
            content.shownFps = (shown - shownCount) * 1e9 / (now - shownNs);
            shownCount = shown; shownNs = now;
        }
        countGeneratedFrames();
        refresh();
    }

    private void countGeneratedFrames() {
        long now = System.nanoTime();
        if (generatedNs != 0 && now - generatedNs < 450_000_000L) return;
        long generated = sampleGeneratedFrames();
        content.generatedFps = frameGenerationActive && generatedNs != 0
                ? FrameSource.fps(content.sources) + generated * 1e9 / (now - generatedNs) : -1;
        generatedNs = now;
    }

    /** What the game runs with (emulator, wrappers), one short line. */
    public void setSetup(String setup) {
        content.setup = setup;
    }

    public void setIsNative(boolean n) {
        isNative = n;
        if (!mesaRendererActive) uiHandler.post(() -> refreshBackendRenderer(true));
    }

    private void doStats() {
        try {
            synchronized (statsLock) { readStats(); }
        } catch (Throwable e) { fail("stats", e); }

        // Read once: the UI thread clears it when the HUD is switched off. Only the current thread goes on.
        Handler handler = statsHandler;
        if (userEnabled && handler != null && handler.getLooper() == Looper.myLooper()) {
            handler.postDelayed(statsRunnable, STATS_INTERVAL_MS);
        }
    }

    /** A failure of the HUD is written to the log and never ends the game. */
    public static void report(String where, Throwable error) {
        String message = "[hud] " + where + " failed, HUD switched off\n" + android.util.Log.getStackTraceString(error);
        android.util.Log.e("WinlatorHUD", message);
        // The game's log; its native library is missing in unit tests.
        try { ProcessHelper.emitDebugLine(message); } catch (Throwable ignored) {}
    }

    /** Any thread. The saved choice stays, so the HUD is tried again at the next start. */
    private void fail(String where, Throwable error) {
        userEnabled = false;
        report(where, error);
        // Posted: this may be inside drawing or layout.
        uiHandler.post(() -> { if (!userEnabled) disableByUser(false); });
    }

    private static final int NEEDS_THREADS = SHOW_CPU_USAGE | SHOW_CORES | SHOW_BUSY_THREAD | SHOW_GAME_RAM | SHOW_MOVIE | SHOW_SOURCES;

    private void readStats() {
        int mask = showMask;
        if ((mask & SHOW_GPU_USAGE) != 0 && userEnabled && isShown()) readGpu();
        else KgslLoadFallback.stop();
        if ((mask & SHOW_GPU_CLOCK) != 0) content.gpuMhz = VnPerfLog.gpuClockMhz();
        if ((mask & NEEDS_THREADS) != 0) {
            if (sampler == null) sampler = new HudSampler();
            HudSampler.Load load = sampler.sample(System.nanoTime());
            if (load != null) content.load = load;
        } else {
            sampler = null;
            content.load = null;
        }
        if ((mask & SHOW_CPU_USAGE) != 0) content.systemCpu = CPUStatus.getSystemUsagePercent();
        if ((mask & SHOW_CPU_TEMP) != 0) content.cpuTemp = CPUStatus.getCpuTempC();
        if ((mask & SHOW_CORE_CLOCKS) != 0) content.clocks = CPUStatus.getCurrentClockSpeeds();
        if ((mask & SHOW_RAM) != 0) readRam();
        if ((mask & (SHOW_POWER | SHOW_BATTERY_TEMP | SHOW_CHARGE_STATE | SHOW_BATTERY_LEVEL)) != 0) readBattery();
        if ((mask & SHOW_CLOCK) != 0) {
            content.time = android.text.format.DateFormat.getTimeFormat(getContext()).format(new java.util.Date());
            if (getContext() instanceof XServerDisplayActivity)
                content.playedMinutes = ((XServerDisplayActivity) getContext()).getSessionMinutes();
        }
    }

    private void readGpu() {
        int value = -1;
        boolean fromSysfs = false;
        if (!gpuUnavailable) {
            for (String path : gpuPaths) {
                value = readGpuSample(path);
                if (value >= 0) break;
            }
            fromSysfs = value >= 0;
            if (fromSysfs) gpuConsecutiveFailures = 0;
            else if (++gpuConsecutiveFailures >= 3) gpuUnavailable = true;
        }
        if (fromSysfs) KgslLoadFallback.stop();
        else {
            Integer fallback = KgslLoadFallback.busyPercent(getContext());
            if (fallback != null) value = fallback;
        }

        content.gpu = value;
    }

    private int readGpuSample(String path) {
        try {
            if (path.endsWith("/gpubusy")) {
                String line = readFirstLine(path);
                if (line == null) return -1;
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 2) return -1;
                long busy = Long.parseLong(parts[0]);
                long total = Long.parseLong(parts[1]);
                return total > 0L ? clampPercent((int) ((busy * 100L) / total)) : -1;
            }

            if (path.endsWith("/gpuinfo")) {
                String line = readFirstLine(path);
                if (line == null) return -1;
                String[] parts = line.trim().split("\\s+");
                long gpuMs = Long.parseLong(parts[parts.length - 1]);
                long nowMs = SystemClock.elapsedRealtime();
                Long oldGpuMs = lastMaliGpuInfoMs;
                long oldWallMs = lastMaliGpuInfoWallMs;
                lastMaliGpuInfoMs = gpuMs;
                lastMaliGpuInfoWallMs = nowMs;
                if (oldGpuMs == null || oldWallMs <= 0L) return -1;
                long wallDelta = nowMs - oldWallMs;
                long gpuDelta = Math.max(0L, gpuMs - oldGpuMs);
                return wallDelta > 0L
                        ? clampPercent((int) ((gpuDelta * 100L) / wallDelta)) : -1;
            }

            if (path.endsWith("/proc/mtk_mali/utilization")) {
                try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        int idx = line.indexOf("ACTIVE=");
                        if (idx < 0) continue;
                        int start = idx + 7;
                        int end = line.indexOf(' ', start);
                        String token = end > start
                                ? line.substring(start, end) : line.substring(start);
                        token = token.replaceAll("[^0-9]", "");
                        if (!token.isEmpty()) {
                            return clampPercent(Integer.parseInt(token));
                        }
                    }
                }
                return -1;
            }

            return readPercent(path);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private int readPercent(String path) {
        String line = readFirstLine(path);
        if (line == null) return -1;
        for (String token : line.trim().split("\\s+")) {
            String digits = token.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                try {
                    return clampPercent(Integer.parseInt(digits));
                } catch (Exception ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private String readFirstLine(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            return reader.readLine();
        } catch (Exception ignored) {
            return null;
        }
    }

    private int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private void readRam() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
            long total = -1;
            long avail = -1;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    total = parseMeminfoKb(line);
                } else if (line.startsWith("MemAvailable:")) {
                    avail = parseMeminfoKb(line);
                    break;
                }
            }

            content.ram = total > 0 && avail >= 0 ? (int) (100L * (total - avail) / total) : -1;
        } catch (Exception e) {
            content.ram = -1;
        }
    }

    private long parseMeminfoKb(String line) {
        try {
            return Long.parseLong(line.trim().split("\\s+")[1]);
        } catch (Exception e) {
            return -1;
        }
    }

    private void readBattery() {
        if (battFailed) return;

        try {
            long now = System.nanoTime();
            if (cachedBatteryIntent == null
                    || now - lastBatteryRegisterNs >= BATT_REGISTER_INTERVAL_NS) {
                cachedBatteryIntent = getContext().registerReceiver(null, batteryIntentFilter);
                lastBatteryRegisterNs = now;
            }

            Intent batt = cachedBatteryIntent;
            if (batt == null) return;

            int rawTemp = batt.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            content.batteryTemp = rawTemp > 0 ? Math.round(rawTemp / 10f) : -1;
            int scale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int level = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            content.battery = level >= 0 && scale > 0 ? level * 100 / scale : -1;
            int status = batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;

            int voltageMv = batt.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            if (voltageMv <= 0) {
                long voltageUv = readFirstSysFsLong(VOLTAGE_CHANNELS);
                if (voltageUv != 0L) {
                    voltageMv = (int) (Math.abs(voltageUv) / 1000L);
                }
            }

            float amps = getBatteryCurrentAmps();
            float watts = (amps > 0f && voltageMv > 0)
                    ? (voltageMv / 1000f) * amps : -1f;

            if (watts <= 0f) {
                long powerUw = readFirstSysFsLong(POWER_CHANNELS);
                if (powerUw != 0L) watts = Math.abs(powerUw) / 1_000_000f;
            }

            if (watts > 0f && prefs.getBoolean(KEY_DUAL_CELL, false)) {
                watts *= 2f;
            }

            content.charging = charging;
            content.milliwatts = watts > 0f ? Math.round(watts * 1000f) : -1;
        } catch (Exception e) {
            battFailed = true;
        }
    }

    private float getBatteryCurrentAmps() {
        long raw = 0L;
        if (batteryManager != null) {
            raw = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        }
        if (raw == 0L || raw == Long.MIN_VALUE) raw = readFirstSysFsLong(CURRENT_CHANNELS);
        if (raw == 0L || raw == Long.MIN_VALUE) return -1f;

        long magnitude = Math.abs(raw);
        return magnitude < 20000L ? magnitude / 1000f : magnitude / 1_000_000f;
    }

    private long readFirstSysFsLong(String[] paths) {
        for (String path : paths) {
            long value = readSysFsLong(path);
            if (value != 0L && value != Long.MIN_VALUE) return value;
        }
        return 0L;
    }

    private long readSysFsLong(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line = reader.readLine();
            return line != null ? Long.parseLong(line.trim()) : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    /** Makes the lines again and measures them; the view is only laid out anew when its size changed. */
    private void refresh() {
        try {
            layoutLines();
        } catch (Throwable e) { fail("layout", e); }
    }

    private void layoutLines() {
        content.renderer = rendererLabel;
        content.gpuName = gpuNameLabel;
        android.view.Display display = getDisplay();
        content.panelHz = display != null ? Math.round(display.getRefreshRate()) : -1;
        View parent = getParent() instanceof View ? (View) getParent() : null;
        float room = parent != null && parent.getWidth() > 0 ? (parent.getWidth() - Math.max(0f, getX())) / Math.max(.1f, getScaleX())
                : getResources().getDisplayMetrics().widthPixels;
        float width = panel.getWidth(), height = panel.getHeight();
        panel.layout(content.items(showMask), vertical, room);
        if (width != panel.getWidth() || height != panel.getHeight()) requestLayout();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        try {
            panel.draw(canvas, Color.argb((int) (190 * hudAlpha), 0x12, 0x14, 0x18));
        } catch (Throwable e) { fail("drawing", e); }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension((int) Math.ceil(panel.getWidth()), (int) Math.ceil(panel.getHeight()));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (locked) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (event.getPointerCount() > 1) return true;
                touchX = event.getRawX();
                touchY = event.getRawY();
                startX = getX();
                startY = getY();
                dragging = false;
                touchDownMs = System.currentTimeMillis();
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - touchX;
                float dy = event.getRawY() - touchY;
                if (!dragging && Math.hypot(dx, dy) > DRAG_THRESH) dragging = true;
                if (dragging) {
                    setX(startX + dx);
                    setY(startY + dy);
                }
                return true;

            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                touchDownMs = 0;
                return true;

            case MotionEvent.ACTION_UP:
                if (event.getPointerCount() > 1) {
                    dragging = false;
                    return true;
                }

                if (dragging) {
                    savePosition();
                } else if (touchDownMs > 0
                        && System.currentTimeMillis() - touchDownMs < 300) {
                    prefs.edit().putBoolean(KEY_VERT, !vertical).apply();
                }
                dragging = false;
                return true;

            default:
                return false;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        if (userEnabled) {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            setVisibility(VISIBLE);
            scheduleRedraw();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        uiHandler.removeCallbacks(redrawRunnable);
        stopStatsThread();
        redrawScheduled = false;
    }

    private void startStatsThread() {
        if (statsThread == null) {
            statsThread = new HandlerThread("WinlatorHUD-stats", Process.THREAD_PRIORITY_BACKGROUND);
            statsThread.start();
            statsHandler = new Handler(statsThread.getLooper());
        }
        statsHandler.removeCallbacks(statsRunnable);
        statsHandler.post(statsRunnable);
    }

    private void stopGpuSampling() {
        if (statsHandler != null) statsHandler.post(KgslLoadFallback::stop);
        else KgslLoadFallback.stop();
    }

    private void stopStatsThread() {
        if (statsHandler != null) {
            statsHandler.removeCallbacks(statsRunnable);
            statsHandler.post(KgslLoadFallback::stop);
        } else KgslLoadFallback.stop();
        if (statsThread != null) {
            statsThread.quitSafely();
            statsThread = null;
            statsHandler = null;
        }
    }

    private void ensureVisible() {
        if (userEnabled) {
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            scheduleRedraw();
        }
    }

    private void savePosition() {
        prefs.edit().putFloat(KEY_X, getX()).putFloat(KEY_Y, getY()).apply();
    }

    private void scheduleRedraw() {
        if (!redrawScheduled) {
            redrawScheduled = true;
            uiHandler.postDelayed(redrawRunnable, 500);
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && userEnabled) {
            scheduleRedraw();
        } else {
            if (statsHandler != null) statsHandler.post(KgslLoadFallback::stop);
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        uiHandler.removeCallbacks(redrawRunnable);
        redrawScheduled = false;
        // Nothing to show: /proc and the GPU (a sample every millisecond) are not read behind another app's back.
        if (visibility != VISIBLE) stopStatsThread();
        else if (userEnabled) {
            startStatsThread();
            uiHandler.postDelayed(this::ensureVisible, 150);
        }
    }

    private void loadPrefs() {
        showMask = readShowMask(prefs);
        hudAlpha = prefs.getInt(KEY_ALPHA, 100) / 100f;
        vertical = prefs.getBoolean(KEY_VERT, false);
        locked = prefs.getBoolean(KEY_LOCK, false);
        float scale = prefs.getFloat(KEY_SCALE, 1f);
        setScaleX(scale);
        setScaleY(scale);
        setX(prefs.getFloat(KEY_X, 16f));
        setY(prefs.getFloat(KEY_Y, 16f));
        userEnabled = false;
        setVisibility(GONE);
    }

    private void readLayout() {
        boolean value = prefs.getBoolean(KEY_VERT, false);
        if (value == vertical) return;
        vertical = value;
        panel.resetWidth();
        refresh();
        uiHandler.postDelayed(this::ensureVisible, 250);
    }

    private static int readShowMask(SharedPreferences prefs) {
        int mask;
        if (!prefs.getBoolean(KEY_SHOW_V2, false)) {
            if (prefs.contains(KEY_SHOW)) {
                int legacy = prefs.getInt(KEY_SHOW, LEGACY_SHOW_DEFAULT);
                mask = legacy;
                if ((legacy & SHOW_GPU_USAGE) != 0) mask |= SHOW_GPU_NAME;
                if ((legacy & SHOW_CPU_USAGE) != 0) mask |= SHOW_CPU_TEMP;
                if ((legacy & SHOW_POWER) != 0) {
                    mask |= SHOW_BATTERY_TEMP | SHOW_CHARGE_STATE;
                }
            } else {
                mask = SHOW_DEFAULT;
            }

            prefs.edit()
                    .putInt(KEY_SHOW, mask)
                    .putBoolean(KEY_SHOW_V2, true)
                    .apply();
        } else {
            mask = prefs.getInt(KEY_SHOW, SHOW_DEFAULT);
        }

        return mask & SHOW_ALL;
    }

    public static boolean isOptionEnabled(Context context, int bit) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return (readShowMask(prefs) & bit) != 0;
    }

    public static void setOptionPreference(Context context, int bit, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int mask = readShowMask(prefs);
        mask = enabled ? (mask | bit) : (mask & ~bit);
        prefs.edit().putInt(KEY_SHOW, mask).apply();
    }

    /** The ready-made selection that is active, or -1. */
    public static int currentPreset(Context context) {
        int mask = readShowMask(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE));
        for (int i = 0; i < PRESETS.length; i++) if (PRESETS[i] == mask) return i;
        return -1;
    }

    public static void applyPreset(Context context, int preset) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putInt(KEY_SHOW, PRESETS[preset]).putBoolean(KEY_SHOW_V2, true).apply();
    }

    public boolean hasSavedPref() {
        return prefs.contains(KEY_VIS);
    }

    public boolean isSavedVisible() {
        return prefs.getBoolean(KEY_VIS, false);
    }

    public boolean isUserEnabled() {
        return userEnabled;
    }

    public void enableByUser() {
        userEnabled = true;
        rendererActive = true;
        prefs.edit().putBoolean(KEY_VIS, true).apply();
        uiHandler.removeCallbacks(redrawRunnable);
        redrawScheduled = false;
        if (!mesaRendererActive) refreshBackendRenderer(true);
        startStatsThread();
        setVisibility(VISIBLE);
        scheduleRedraw();
    }

    public void disableByUser() {
        disableByUser(true);
    }

    public void disableByUser(boolean savePrefs) {
        userEnabled = false;
        stopStatsThread();
        if (savePrefs) prefs.edit().putBoolean(KEY_VIS, false).apply();
        uiHandler.removeCallbacks(redrawRunnable);
        redrawScheduled = false;
        setVisibility(GONE);
    }

    public void resetFromContainer() {
        uiHandler.post(() -> {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            resetFpsTracking();
            mesaRendererActive = false;
            refreshBackendRenderer(true);

            if (userEnabled) {
                setVisibility(VISIBLE);
                scheduleRedraw();
                startStatsThread();
            } else {
                setVisibility(GONE);
                stopStatsThread();
            }
        });
    }

    public void onRendererDetected(String name) {
        rendererActive = true;
        uiHandler.post(() -> {
            if (name != null && !name.trim().isEmpty()) {
                mesaRendererActive = true;
                rendererLabel = name.trim();
                refresh();
            } else {
                mesaRendererActive = false;
                refreshBackendRenderer(true);
            }

            if (userEnabled) {
                startStatsThread();
                setVisibility(VISIBLE);
                scheduleRedraw();
            }
        });
    }

    public void onRendererGone() {
        rendererActive = false;
        uiHandler.post(() -> {
            mesaRendererActive = false;
            refreshBackendRenderer(true);
        });

        uiHandler.postDelayed(() -> {
            if (rendererActive) return;
            resetFpsTracking();

            if (userEnabled) {
                refresh();
                return;
            }

            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            stopStatsThread();
            setVisibility(GONE);
        }, 400);
    }

    public void setRenderer(String name) {
        if (name == null || name.trim().isEmpty()) return;

        rendererActive = true;
        String clean = name.trim();
        uiHandler.post(() -> {
            mesaRendererActive = true;
            rendererLabel = clean;
            refresh();

            if (userEnabled) {
                startStatsThread();
                if (getVisibility() != VISIBLE) {
                    setVisibility(VISIBLE);
                    scheduleRedraw();
                }
            }
        });
    }

    public void setGpuName(String name) {
        String clean = sanitizeGpuName(name);
        if (!isUsefulGpuName(clean) || clean.equals(gpuNameLabel)) return;

        gpuNameLabel = clean;
        uiHandler.post(this::refresh);
    }

    public void toggleElement(int idx, boolean on) {
        int bit = idxToMask(idx);
        if (bit == 0) return;
        showMask = readShowMask(prefs);
        if (on) showMask |= bit;
        else showMask &= ~bit;
        if (bit == SHOW_GPU_USAGE && !on && statsHandler != null)
            statsHandler.post(KgslLoadFallback::stop);
        prefs.edit().putInt(KEY_SHOW, showMask).apply();
        panel.resetWidth();
        refresh();
    }

    public float getHudAlpha() {
        return hudAlpha;
    }

    public float getHudScale() {
        return getScaleX();
    }

    public void syncCheckboxes(android.widget.CheckBox cbFps,
            android.widget.CheckBox cbGpu,
            android.widget.CheckBox cbCpuRam,
            android.widget.CheckBox cbBattTemp,
            android.widget.CheckBox cbRenderer,
            android.widget.CheckBox cbRam) {
        showMask = readShowMask(prefs);
        if (cbFps != null) cbFps.setChecked((showMask & SHOW_FPS) != 0);
        if (cbGpu != null) cbGpu.setChecked((showMask & SHOW_GPU_USAGE) != 0);
        if (cbCpuRam != null) cbCpuRam.setChecked((showMask & SHOW_CPU_USAGE) != 0);
        if (cbBattTemp != null) cbBattTemp.setChecked((showMask & SHOW_POWER) != 0);
        if (cbRenderer != null) cbRenderer.setChecked((showMask & SHOW_RENDERER) != 0);
        if (cbRam != null) cbRam.setChecked((showMask & SHOW_RAM) != 0);
    }

    public void setDataSource(Object dataSource) {}

    public void setFrameGenerationSource(VulkanRendererControls source) {
        frameGenerationSource = source;
        generatedCounterPrimed = false;
        lastGeneratedFrames = 0;
    }

    public void setHudScale(float scale, boolean isFinalInput) {
        setScaleX(scale);
        setScaleY(scale);
        if (isFinalInput) prefs.edit().putFloat(KEY_SCALE, scale).apply();
    }

    public void setHudAlpha(float alpha, boolean isFinalInput) {
        hudAlpha = Math.max(0f, Math.min(1f, alpha));
        if (isFinalInput) prefs.edit().putInt(KEY_ALPHA, (int) (hudAlpha * 100)).apply();
        invalidate();
    }

    public void reset() {
        resetFpsTracking();
        mesaRendererActive = false;
        refreshBackendRenderer(true);
    }

    public void forceReset() {
        showMask = SHOW_DEFAULT;
        hudAlpha = 1.0f;
        vertical = false;
        setScaleX(1.0f);
        setScaleY(1.0f);
        setX(16f);
        setY(16f);
        uiHandler.post(() -> {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            resetFpsTracking();
            dragging = false;
            touchDownMs = 0;
            rendererActive = true;
            userEnabled = true;
            prefs.edit()
                    .putInt(KEY_SHOW, SHOW_DEFAULT)
                    .putInt(KEY_ALPHA, 100)
                    .putBoolean(KEY_VERT, false)
                    .putFloat(KEY_SCALE, 1.0f)
                    .putFloat(KEY_X, 16f)
                    .putFloat(KEY_Y, 16f)
                    .putBoolean(KEY_VIS, true)
                    .putBoolean(KEY_DUAL_CELL, false)
                    .putBoolean(KEY_LOCK, false)
                    .apply();
            if (!mesaRendererActive) refreshBackendRenderer(true);
            startStatsThread();
            setVisibility(VISIBLE);
            scheduleRedraw();
            panel.resetWidth();
            refresh();
        });
    }

    private long sampleGeneratedFrames() {
        VulkanRendererControls source = frameGenerationSource;
        boolean active = source != null && source.isFrameGenerationEnabled();
        if (active != frameGenerationActive) {
            frameGenerationActive = active;
            generatedCounterPrimed = false;
        }

        if (!active) {
            lastGeneratedFrames = 0;
            return 0;
        }

        long current = source.getGeneratedFrameCount();
        if (!generatedCounterPrimed || current < lastGeneratedFrames) {
            lastGeneratedFrames = current;
            generatedCounterPrimed = true;
            return 0;
        }

        long delta = current - lastGeneratedFrames;
        lastGeneratedFrames = current;

        return Math.max(0L, delta);
    }

    private void resetFpsTracking() {
        synchronized (ownFrames) { ownFrameCount = 0; }
        content.sources = Collections.emptyList();
        content.generatedFps = content.shownFps = -1;
        shownCount = -1;
        lastGeneratedFrames = 0;
        generatedNs = 0;
        generatedCounterPrimed = false;
        frameGenerationActive = false;
    }

    private int idxToMask(int idx) {
        switch (idx) {
            case 0:
                return SHOW_FPS;
            case 2:
                return SHOW_GPU_USAGE;
            case 3:
                return SHOW_CPU_USAGE;
            case 4:
                return SHOW_POWER;
            case 6:
                return SHOW_RENDERER;
            case 7:
                return SHOW_RAM;
            default:
                return 0;
        }
    }
}
