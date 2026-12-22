package com.winlator.cmod.core;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The facts a compatibility report needs, written once at the start of a "VN full debug" log
 * (lines prefixed [vndebug]): device, app/patch build, container settings, simulation, and a quick
 * look at the game's exe (bitness, unusual section names = packer/protection).
 */
public final class VnDebugInfo {
    private VnDebugInfo() {}

    public static void dump(Context context, String settings, File exe) {
        try {
            emit("device: " + Build.MANUFACTURER + " " + Build.MODEL + " soc=" + (Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : Build.HARDWARE)
                    + " android=" + Build.VERSION.RELEASE + " sdk=" + Build.VERSION.SDK_INT + " abi=" + Build.SUPPORTED_ABIS[0]);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(mi);
            emit("memory: total=" + mi.totalMem / 1048576 + "MB avail=" + mi.availMem / 1048576 + "MB cores=" + Runtime.getRuntime().availableProcessors()
                    + " cpuMaxMHz=" + maxFreqs());
            emit("app: " + context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName
                    + " patches=" + VnUpdates.source(context).label());
        }
        catch (Throwable t) {
            emit("device info failed: " + t);
        }
        emit("settings: " + settings);
        if (exe != null) {
            emit("exe: " + exe.getName() + " size=" + exe.length() + " " + peSummary(exe));
            emit("engine: " + engine(exe));
        }
    }

    private static String engine(File exe) {
        File dir = VnEngine.INSTANCE.gameDirOf(exe);
        // A folder holding many games says nothing about this one.
        if (dir == null || dir.equals(Environment.getExternalStorageDirectory())
                || dir.equals(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))) return "unknown";
        VnEngine.Detection detection = VnEngine.INSTANCE.forFolder(dir);
        return detection == null ? "unknown" : detection.getName() + " hints=" + detection.getHints();
    }

    private static void emit(String line) {
        ProcessHelper.emitDebugLine("[vndebug] " + line);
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

    private static final String[] COMMON = {".text", ".data", ".rdata", ".rsrc", ".reloc", ".idata", ".edata", ".bss", ".pdata", ".tls", ".crt", ".xdata",
            ".gfids", ".didat", ".00cfg", ".eh_fram", "code", "data", "bss", ".code", "text", "idata", "rsrc", "reloc", ".ctors", ".dtors", ".stab", ".stabstr"};

    /** Machine type, subsystem, sections; flags names that are not the usual compiler names. */
    static String peSummary(File file) {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[4096];
            int n = f.read(head);
            ByteBuffer b = ByteBuffer.wrap(head, 0, Math.max(n, 0)).order(ByteOrder.LITTLE_ENDIAN);
            if (n < 0x100 || b.getShort(0) != 0x5A4D) return "not a PE file";
            int pe = b.getInt(0x3c);
            if (pe < 0 || pe + 24 > n || b.getInt(pe) != 0x4550) return "no PE header";
            int machine = b.getShort(pe + 4) & 0xffff;
            int sections = b.getShort(pe + 6) & 0xffff;
            int optSize = b.getShort(pe + 20) & 0xffff;
            int opt = pe + 24;
            int magic = b.getShort(opt) & 0xffff;
            int entry = b.getInt(opt + 16);
            int sectionTable = opt + optSize;
            List<String> names = new ArrayList<>();
            List<String> odd = new ArrayList<>();
            byte[] more = head;
            if (sectionTable + sections * 40 > n) {
                more = new byte[sectionTable + sections * 40];
                f.seek(0);
                f.readFully(more);
            }
            for (int i = 0; i < sections && i < 64; i++) {
                int o = sectionTable + i * 40;
                int len = 0;
                while (len < 8 && more[o + len] != 0) len++;
                String name = new String(more, o, len, java.nio.charset.StandardCharsets.ISO_8859_1);
                names.add(name);
                boolean common = false;
                for (String c : COMMON) if (name.equalsIgnoreCase(c)) common = true;
                if (!common) odd.add(name);
            }
            return String.format(Locale.US, "machine=0x%x (%s) pe=%s entryRva=0x%x sections=%s%s", machine,
                    machine == 0x14c ? "i386" : machine == 0x8664 ? "x86_64" : "other", magic == 0x20b ? "PE32+" : "PE32", entry, names,
                    odd.isEmpty() ? "" : " UNUSUAL=" + odd + " (packer/protection likely)");
        }
        catch (Throwable t) {
            return "PE read failed: " + t;
        }
    }
}
