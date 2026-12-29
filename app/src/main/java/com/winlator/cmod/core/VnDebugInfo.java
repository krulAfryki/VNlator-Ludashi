package com.winlator.cmod.core;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.view.Display;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * The facts a compatibility report needs, written once near the start of a "VN full debug" log
 * (lines prefixed [vndebug]): device, app/patch build, the settings and environment actually used,
 * the prefix (fonts, overrides, components), and the game folder (exe headers, engine, DLLs,
 * movies). Runs on its own thread; a failing part is reported and the others still run.
 */
public final class VnDebugInfo {
    private VnDebugInfo() {}

    private interface Part { void run() throws Exception; }

    public static void dump(Context context, String settings, File exe) {
        part("device", () -> device(context));
        emit("settings: " + settings);
        Map<String, String> env = new TreeMap<>(EnvironmentManager.getEnvVars());
        part("env", () -> env(env));
        String prefix = env.get("WINEPREFIX");
        File containerDir = prefix != null ? new File(prefix).getAbsoluteFile().getParentFile() : null;
        if (containerDir != null) {
            File dir = containerDir;
            part("container", () -> container(context, dir));
        }
        part("patches", () -> patches(context, settings, env));
        if (exe != null) part("game", () -> game(exe, env));
    }

    private static void part(String name, Part part) {
        try {
            part.run();
        }
        catch (Throwable t) {
            emit(name + " failed: " + t);
        }
    }

    private static void emit(String line) {
        ProcessHelper.emitDebugLine("[vndebug] " + VnLogText.INSTANCE.redact(line));
    }

    private static void device(Context context) throws Exception {
        emit("device: " + Build.MANUFACTURER + " " + Build.MODEL + " soc=" + (Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE)
                + " android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT + " abi=" + Build.SUPPORTED_ABIS[0]);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
        StatFs internal = new StatFs(context.getFilesDir().getPath());
        emit("memory: total=" + mi.totalMem / 1048576 + "MB avail=" + mi.availMem / 1048576 + "MB free storage="
                + internal.getAvailableBytes() / 1048576 + "MB cores=" + Runtime.getRuntime().availableProcessors() + " cpuMaxMHz=" + maxFreqs());
        emit("x86 memory order: " + com.winlator.cmod.box64.MemoryOrder.report());
        Display display = ((DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(Display.DEFAULT_DISPLAY);
        if (display != null) {
            Display.Mode mode = display.getMode();
            emit("panel: " + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + " " + Math.round(display.getRefreshRate()) + "Hz");
        }
    }

    private static void env(Map<String, String> env) {
        if (env.isEmpty()) emit("env: not available");
        for (Map.Entry<String, String> e : env.entrySet()) {
            if (e.getKey().contains("DNS")) continue;
            String value = e.getValue();
            if (value.length() > 400) value = value.substring(0, 400) + "...";
            emit("env " + e.getKey() + "=" + value);
        }
    }

    private static void container(Context context, File dir) throws Exception {
        JSONObject data = new JSONObject(FileUtils.readString(new File(dir, ".container")));
        for (java.util.Iterator<String> it = data.keys(); it.hasNext(); ) {
            String key = it.next();
            String value = String.valueOf(data.get(key));
            if (value.length() > 600) value = value.substring(0, 600) + "...";
            emit("container " + key + "=" + value);
        }
        File shortcut = newestShortcut(dir);
        if (shortcut != null) {
            emit("shortcut: " + shortcut.getName());
            for (String line : FileUtils.readString(shortcut).split("\n"))
                if (!line.trim().isEmpty() && !line.startsWith("[")) emit("shortcut " + line.trim());
        }
        String id = dir.getName().substring(dir.getName().lastIndexOf('-') + 1);
        SharedPreferences installs = context.getSharedPreferences("component_installs", Context.MODE_PRIVATE);
        SharedPreferences missing = context.getSharedPreferences("missing_components", Context.MODE_PRIVATE);
        emit("components installed: " + installs.getStringSet("c" + id, new HashSet<>())
                + " asked for by games: " + missing.getStringSet("c" + id, new HashSet<>()));

        File windows = new File(dir, ".wine/drive_c/windows");
        fonts(new File(windows, "Fonts"));
        File userReg = new File(dir, ".wine/user.reg");
        if (userReg.isFile() && userReg.length() < 8 << 20)
            emit("dll overrides: " + VnLogGame.INSTANCE.dllOverrides(FileUtils.readString(userReg)));
        // What is really in the prefix for the graphics DLLs: a wrapper or DXVK replaces the builtin.
        StringBuilder dlls = new StringBuilder("syswow64:");
        for (String name : new String[] {"ddraw.dll", "d3d8.dll", "d3d9.dll", "d3d11.dll", "dxgi.dll", "dsound.dll", "winmm.dll", "quartz.dll"}) {
            File file = new File(windows, "syswow64/" + name);
            if (!file.isFile()) continue;
            VnLogPe.Info info = VnLogPe.INSTANCE.read(file);
            String product = info.getVersion().get("ProductName");
            dlls.append(' ').append(name).append('=').append(file.length()).append('(').append(product != null ? product : "?");
            String version = info.getVersion().get("FileVersion");
            if (version != null) dlls.append(' ').append(version);
            dlls.append(')');
        }
        emit(dlls.toString());
    }

    /** The shortcut that started this session: the launcher stamps lastRunAt on it. */
    static File newestShortcut(File containerDir) {
        File[] files = new File(containerDir, ".wine/drive_c/users/xuser/Desktop").listFiles();
        File best = null;
        long bestAt = 0;
        for (File file : files != null ? files : new File[0]) {
            if (!file.getName().endsWith(".desktop")) continue;
            String text = FileUtils.readString(file);
            int at = text.indexOf("\nlastRunAt=");
            if (at < 0) continue;
            int end = text.indexOf('\n', at + 1);
            try {
                long stamp = Long.parseLong(text.substring(at + 11, end < 0 ? text.length() : end).trim());
                if (stamp > bestAt) { bestAt = stamp; best = file; }
            }
            catch (NumberFormatException ignored) {
            }
        }
        return best;
    }

    private static void fonts(File dir) {
        String[] names = dir.list();
        if (names == null) { emit("fonts: folder missing"); return; }
        java.util.Arrays.sort(names);
        List<String> japanese = new ArrayList<>();
        for (String name : names) {
            String n = name.toLowerCase(Locale.ROOT);
            if (n.startsWith("msgothic") || n.startsWith("msmincho") || n.startsWith("meiryo") || n.startsWith("yugoth")
                    || n.startsWith("ipa") || n.contains("cjk")) japanese.add(name);
        }
        boolean windowsFonts = false;
        for (String name : japanese) if (name.toLowerCase(Locale.ROOT).startsWith("ms")) windowsFonts = true;
        emit("fonts: " + names.length + " files, Windows Japanese fonts " + (windowsFonts ? "present" : "NOT installed") + ", japanese=" + japanese);
    }

    private static void patches(Context context, String settings, Map<String, String> env) throws Exception {
        VnUpdates.Source source = VnUpdates.source(context);
        emit("wowbox64 " + DefaultVersion.WOWBOX64_VN + ": " + VnWowBox64.label(context));
        int at = settings.indexOf("wine=");
        String id = at < 0 ? "" : settings.substring(at + 5).split(" ")[0];
        String path = env.get("PATH");
        if (path == null || id.isEmpty()) { emit("patches: " + source.label() + " (not checked)"); return; }
        File runtime = new File(path.split(":")[0]).getParentFile();
        String base = "wine_patches/" + id;
        List<String> files = source.list(base);
        List<String> wrong = new ArrayList<>();
        for (String relative : files) {
            File target = new File(runtime, relative);
            try (InputStream a = source.open(base + "/" + relative)) {
                if (!target.isFile() || !hash(a).equals(hash(new FileInputStream(target)))) wrong.add(target.getName());
            }
        }
        File marker = new File(runtime, ".vn_patches");
        emit("patches: " + source.label() + ", " + (files.size() - wrong.size()) + "/" + files.size() + " patched DLLs in place"
                + (wrong.isEmpty() ? "" : ", NOT applied: " + wrong) + (marker.isFile() ? "" : ", no patch marker"));
        if (marker.isFile()) {
            String[] lines = FileUtils.readString(marker).trim().split("\n");
            if (lines.length > 1) emit("binary patches skipped (unknown build): " + java.util.Arrays.asList(lines).subList(1, lines.length));
        }
    }

    private static String hash(InputStream in) throws Exception {
        try (InputStream closing = in) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = closing.read(buffer)) != -1) digest.update(buffer, 0, read);
            return android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP);
        }
    }

    private static void game(File exe, Map<String, String> env) throws IOException {
        VnLogSession session = VnLogSession.getCurrent();
        String mounts = FileUtils.readString(new File("/proc/mounts"));
        boolean noexec = mounts != null && VnLogGame.INSTANCE.isNoexec(exe.getAbsolutePath(), mounts);
        emit("exe: " + exe.getAbsolutePath() + " size=" + exe.length() + (noexec ? " ON NOEXEC STORAGE" : ""));
        VnLogPe.Info pe = VnLogPe.INSTANCE.read(exe);
        for (String line : pe.describe()) emit("exe " + line);
        ExeFile header = ExeFile.read(exe);
        if (session != null && (pe.getLooksPacked() || header != null && header.getPacked())) session.flag("packed-exe");
        boolean japanese = JapaneseGame.isJapanese(exe);
        String locale = env.get("LC_ALL");
        emit("exe resources japanese=" + japanese + " LC_ALL=" + locale);
        if (session != null && japanese && (locale == null || !locale.startsWith("ja"))) session.flag("japanese-exe-no-ja-locale");

        File dir = VnEngine.INSTANCE.gameDirOf(exe);
        // A folder holding many games says nothing about this one.
        if (dir == null || dir.equals(Environment.getExternalStorageDirectory())
                || dir.equals(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))) {
            emit("engine: unknown (game files are not in a folder of their own)");
            return;
        }
        if (session != null) session.setGameDir(dir);
        VnEngine.Detection detection = VnEngine.INSTANCE.forFolder(dir);
        emit("engine: " + (detection == null ? "unknown" : detection.getName()) + " (judged from the file names below)");
        for (String line : VnLogGame.INSTANCE.listing(dir)) emit("file " + line);
        HashSet<String> builtins = new HashSet<>();
        String path = env.get("PATH");
        if (path != null) {
            String[] names = new File(new File(path.split(":")[0]).getParentFile(), "lib/wine/i386-windows").list();
            if (names != null) for (String name : names) builtins.add(name.toLowerCase(Locale.ROOT));
        }
        for (String line : VnLogGame.INSTANCE.dlls(dir, builtins)) emit("game dll " + line);
        for (String line : VnLogGame.INSTANCE.movies(dir)) emit("movie file " + line);
    }

    private static String maxFreqs() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors(); i++) {
            try (RandomAccessFile f = new RandomAccessFile("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq", "r")) {
                if (sb.length() > 0) sb.append('/');
                sb.append(Long.parseLong(f.readLine().trim()) / 1000);
            }
            catch (Exception e) {
                sb.append('?');
            }
        }
        return sb.toString();
    }
}
