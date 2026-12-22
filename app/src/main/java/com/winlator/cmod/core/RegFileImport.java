package com.winlator.cmod.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.UnaryOperator;

/**
 * Merges a Windows .reg file (REGEDIT4 / Windows Registry Editor Version 5.00) into a Wine prefix by editing
 * system.reg / user.reg directly. Only valid while no Wine process of the prefix runs (wineserver would
 * overwrite the files when it exits); callers hold the container session gate.
 *
 * No Android dependencies (host-testable). Registry semantics:
 *  - HKLM -> system.reg, HKCU -> user.reg, HKCR -> HKLM\Software\Classes, HKU\S-1-5-21-0-0-0-1000 -> user.reg.
 *  - A 32-bit program sees HKLM\Software\X as HKLM\Software\Wow6432Node\X. A .reg exported from a 64-bit
 *    Windows regedit for a 32-bit game has no Wow6432Node in it, so with {@code view32} such keys are moved
 *    (like running Wine's "regedit /reg:32"). Files that already name Wow6432Node anywhere are taken as is.
 *  - [-key] deletes a key tree, "name"=- deletes a value.
 */
public final class RegFileImport {
    private RegFileImport() {}

    public static final class Result {
        public int keysCreated, valuesSet, keysDeleted, valuesDeleted, skipped;
        public final List<String> warnings = new ArrayList<>();
        @Override public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(valuesSet).append(" values set, ").append(keysCreated).append(" keys created");
            if (keysDeleted > 0 || valuesDeleted > 0)
                sb.append(", ").append(keysDeleted).append(" keys and ").append(valuesDeleted).append(" values deleted");
            if (skipped > 0) sb.append(", ").append(skipped).append(" entries skipped");
            for (String w : warnings) sb.append('\n').append(w);
            return sb.toString();
        }
    }

    // ---------------------------------------------------------------- decoding

    /** UTF-16 with BOM, else UTF-8 when valid, else Shift-JIS (Japanese games) / windows-1252. */
    public static String decode(byte[] data) {
        if (data.length >= 2 && (data[0] & 0xff) == 0xff && (data[1] & 0xff) == 0xfe)
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16LE);
        if (data.length >= 2 && (data[0] & 0xff) == 0xfe && (data[1] & 0xff) == 0xff)
            return new String(data, 2, data.length - 2, StandardCharsets.UTF_16BE);
        int off = data.length >= 3 && (data[0] & 0xff) == 0xef && (data[1] & 0xff) == 0xbb && (data[2] & 0xff) == 0xbf ? 3 : 0;
        // UTF-16LE without BOM: every second byte of the header is 0.
        if (data.length >= 4 && data[1] == 0 && data[3] == 0 && data[0] != 0)
            return new String(data, StandardCharsets.UTF_16LE);
        try {
            CharsetDecoder dec = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
            return dec.decode(ByteBuffer.wrap(data, off, data.length - off)).toString();
        } catch (Exception e) {
            try {
                return new String(data, off, data.length - off, Charset.forName("windows-31j"));
            } catch (Exception e2) {
                return new String(data, off, data.length - off, StandardCharsets.ISO_8859_1);
            }
        }
    }

    // ---------------------------------------------------------------- operations

    private static final class Op {
        int type;            // 0 set value, 1 delete value, 2 create key, 3 delete key tree
        boolean user;        // user.reg else system.reg
        String key;          // Wine file form (segments escaped, joined with two backslashes)
        String name;         // Wine file form without quotes; null = default value
        String value;        // Wine file form of the data (after '=')
    }

    private static String escape(String str) {
        StringBuilder sb = new StringBuilder(str.length() + 8);
        for (int i = 0; i < str.length(); i++) {
            char c = str.charAt(i);
            if (c == '\\' || c == '"') sb.append('\\').append(c);
            else if (c > 0x7f) sb.append(String.format(Locale.ROOT, "\\x%04x", (int) c));
            else sb.append(c);
        }
        return sb.toString();
    }

    private static String escapeKey(String path) {
        StringBuilder sb = new StringBuilder();
        String[] segs = path.split("\\\\", -1);
        for (int i = 0; i < segs.length; i++) {
            if (i > 0) sb.append("\\\\");
            sb.append(escape(segs[i]));
        }
        return sb.toString();
    }

    private static boolean startsWithIgnoreCase(String s, String prefix) {
        return s.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /** Returns {hive, path} or null. hive: "u" user.reg, "s" system.reg. */
    private static String[] mapKey(String full, boolean view32, boolean hasWow) {
        int slash = full.indexOf('\\');
        String root = slash == -1 ? full : full.substring(0, slash);
        String rest = slash == -1 ? "" : full.substring(slash + 1);
        String r = root.toUpperCase(Locale.ROOT);
        switch (r) {
            case "HKEY_CURRENT_USER": case "HKCU":
                return new String[]{"u", fixCase(rest)};
            case "HKEY_USERS": case "HKU": {
                if (!startsWithIgnoreCase(rest, "S-1-5-21-0-0-0-1000")) return null;
                int s2 = rest.indexOf('\\');
                return new String[]{"u", fixCase(s2 == -1 ? "" : rest.substring(s2 + 1))};
            }
            case "HKEY_CLASSES_ROOT": case "HKCR":
                return new String[]{"s", rest.isEmpty() ? "Software\\Classes" : "Software\\Classes\\" + rest};
            case "HKEY_LOCAL_MACHINE": case "HKLM": {
                String p = fixCase(rest);
                if (view32 && !hasWow && startsWithIgnoreCase(p, "Software\\")) {
                    String sub = p.substring("Software\\".length());
                    if (!startsWithIgnoreCase(sub, "Wow6432Node") && !startsWithIgnoreCase(sub, "Classes"))
                        p = "Software\\Wow6432Node\\" + sub;
                }
                return new String[]{"s", p};
            }
            default:
                return null;
        }
    }

    private static String fixCase(String path) {
        if (startsWithIgnoreCase(path, "SOFTWARE") && (path.length() == 8 || path.charAt(8) == '\\'))
            return "Software" + path.substring(8);
        if (startsWithIgnoreCase(path, "SYSTEM") && (path.length() == 6 || path.charAt(6) == '\\'))
            return "System" + path.substring(6);
        return path;
    }

    private static String stripQuotesRegEscapes(String quoted) {
        // quoted includes the surrounding quotes; reg escapes: \\ and \" (others kept literally)
        StringBuilder sb = new StringBuilder(quoted.length());
        for (int i = 1; i < quoted.length() - 1; i++) {
            char c = quoted.charAt(i);
            if (c == '\\' && i + 1 < quoted.length() - 1) {
                char n = quoted.charAt(i + 1);
                if (n == '\\' || n == '"') { sb.append(n); i++; continue; }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /** Index of the closing quote of a quoted string starting at s[0], or -1. */
    private static int closingQuote(String s) {
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') i++;
            else if (c == '"') return i;
        }
        return -1;
    }

    private static String wrapHex(String prefix, String payload) {
        // payload: "aa,bb,cc"; Wine wraps long lines with a trailing backslash and two spaces.
        StringBuilder sb = new StringBuilder(prefix);
        int col = prefix.length();
        String[] parts = payload.isEmpty() ? new String[0] : payload.split(",");
        for (int i = 0; i < parts.length; i++) {
            String b = parts[i].trim().toLowerCase(Locale.ROOT);
            if (b.isEmpty()) continue;
            if (b.length() == 1) b = "0" + b;
            String piece = b + (i + 1 < parts.length ? "," : "");
            if (col + piece.length() > 76) { sb.append("\\\n  "); col = 2; }
            sb.append(piece);
            col += piece.length();
        }
        return sb.toString();
    }

    private static String ansiHexToUtf16(String payload, Charset cs) {
        String[] p = payload.isEmpty() ? new String[0] : payload.split(",");
        byte[] b = new byte[p.length];
        for (int i = 0; i < p.length; i++) b[i] = (byte) Integer.parseInt(p[i].trim(), 16);
        byte[] u = new String(b, cs).getBytes(StandardCharsets.UTF_16LE);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < u.length; i++) { if (i > 0) sb.append(','); sb.append(String.format(Locale.ROOT, "%02x", u[i] & 0xff)); }
        return sb.toString();
    }

    /** Runs {@code strings} over UTF-16 string data (REG_SZ/EXPAND_SZ/MULTI_SZ written as hex); unchanged data stays byte-identical. */
    private static String mapHexString(String payload, UnaryOperator<String> strings) {
        String[] p = payload.isEmpty() ? new String[0] : payload.split(",");
        if (p.length % 2 != 0) return payload;
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < p.length; i += 2)
            text.append((char) (Integer.parseInt(p[i].trim(), 16) | Integer.parseInt(p[i + 1].trim(), 16) << 8));
        String before = text.toString(), after = strings.apply(before);
        if (after.equals(before)) return payload;
        StringBuilder sb = new StringBuilder();
        for (char c : after.toCharArray())
            sb.append(sb.length() > 0 ? "," : "").append(String.format(Locale.ROOT, "%02x,%02x", c & 0xff, c >> 8));
        return sb.toString();
    }

    /** Converts the data part of a .reg value to Wine's file syntax, or null when not understood. */
    private static String convertData(String data, boolean ansi, UnaryOperator<String> strings) {
        data = data.trim();
        if (data.startsWith("\"")) {
            int end = closingQuote(data);
            if (end == -1) return null;
            return "\"" + escape(strings.apply(stripQuotesRegEscapes(data.substring(0, end + 1)))) + "\"";
        }
        String lower = data.toLowerCase(Locale.ROOT);
        if (lower.startsWith("dword:")) {
            String h = data.substring(6).trim();
            long v = Long.parseLong(h, 16);
            return String.format(Locale.ROOT, "dword:%08x", v & 0xffffffffL);
        }
        if (lower.startsWith("hex")) {
            int colon = data.indexOf(':');
            if (colon == -1) return null;
            String type = data.substring(3, colon).trim();
            String payload = data.substring(colon + 1).replaceAll("[\\s]", "");
            if (payload.endsWith(",")) payload = payload.substring(0, payload.length() - 1);
            if (type.isEmpty()) return wrapHex("hex:", payload);
            if (!type.startsWith("(") || !type.endsWith(")")) return null;
            int t = Integer.parseInt(type.substring(1, type.length() - 1), 16);
            if (ansi && (t == 1 || t == 2 || t == 7)) payload = ansiHexToUtf16(payload, Charset.forName("windows-31j"));
            if (t == 1 || t == 2 || t == 7) payload = mapHexString(payload, strings);
            return wrapHex("hex(" + Integer.toHexString(t) + "):", payload);
        }
        return null;
    }

    private static List<Op> parse(String text, boolean view32, Result result, UnaryOperator<String> strings) {
        List<Op> ops = new ArrayList<>();
        String[] rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        // join continuation lines (value lines ending with a backslash)
        List<String> lines = new ArrayList<>();
        StringBuilder cur = null;
        for (String l : rawLines) {
            if (cur != null) {
                String t = l.trim();
                cur.append(t);
                if (t.endsWith("\\")) { cur.setLength(cur.length() - 1); continue; }
                lines.add(cur.toString());
                cur = null;
                continue;
            }
            String t = l.trim();
            boolean valueLine = t.startsWith("\"") || t.startsWith("@");
            if (valueLine && t.endsWith("\\") && t.toLowerCase(Locale.ROOT).contains("=hex")) {
                cur = new StringBuilder(t.substring(0, t.length() - 1));
                continue;
            }
            lines.add(t);
        }
        if (cur != null) lines.add(cur.toString());

        boolean ansi = !lines.isEmpty() && lines.get(0).trim().toUpperCase(Locale.ROOT).startsWith("REGEDIT4");
        boolean hasWow = text.toLowerCase(Locale.ROOT).contains("wow6432node");
        String[] mapped = null;
        boolean skipKey = false;
        for (String l : lines) {
            if (l.isEmpty() || l.startsWith(";")) continue;
            String up = l.toUpperCase(Locale.ROOT);
            if (up.startsWith("WINDOWS REGISTRY EDITOR") || up.startsWith("REGEDIT")) continue;
            if (l.startsWith("[")) {
                int end = l.lastIndexOf(']');
                if (end == -1) { result.skipped++; mapped = null; skipKey = true; continue; }
                String k = l.substring(1, end);
                boolean del = k.startsWith("-");
                if (del) k = k.substring(1);
                mapped = mapKey(k, view32, hasWow);
                skipKey = mapped == null;
                if (skipKey) {
                    result.skipped++;
                    String w = "Skipped key outside HKLM/HKCU/HKCR: " + k;
                    if (result.warnings.size() < 8 && !result.warnings.contains(w)) result.warnings.add(w);
                    continue;
                }
                Op op = new Op();
                op.type = del ? 3 : 2;
                op.user = mapped[0].equals("u");
                op.key = escapeKey(mapped[1]);
                ops.add(op);
                continue;
            }
            if (skipKey || mapped == null) { if (!skipKey) result.skipped++; continue; }
            String name; String data;
            try {
                if (l.startsWith("@=")) { name = null; data = l.substring(2); }
                else if (l.startsWith("\"")) {
                    int end = closingQuote(l);
                    if (end == -1 || end + 1 >= l.length() || l.charAt(end + 1) != '=') { result.skipped++; continue; }
                    name = escape(stripQuotesRegEscapes(l.substring(0, end + 1)));
                    data = l.substring(end + 2);
                } else { result.skipped++; continue; }
                Op op = new Op();
                op.user = mapped[0].equals("u");
                op.key = escapeKey(mapped[1]);
                op.name = name;
                if (data.trim().equals("-")) { op.type = 1; }
                else {
                    String v = convertData(data, ansi, strings);
                    if (v == null) { result.skipped++; continue; }
                    op.type = 0;
                    op.value = v;
                }
                ops.add(op);
            } catch (RuntimeException e) {
                result.skipped++;
            }
        }
        return ops;
    }

    // ---------------------------------------------------------------- hive model

    private static final class Entry {
        String nameKey;   // lower-case file-form name ("@" default) or null for meta/other lines
        String text;      // full text incl. continuation lines
        Entry(String nameKey, String text) { this.nameKey = nameKey; this.text = text; }
    }

    private static final class Key {
        String header;    // "[Software\\X] 1234" as in the file
        String path;      // file form without brackets
        List<Entry> entries = new ArrayList<>();
        boolean created;
    }

    private static final class Hive {
        final List<String> head = new ArrayList<>();
        final List<Key> keys = new ArrayList<>();
        boolean modified;

        Key find(String path) {
            for (Key k : keys) if (k.path.equalsIgnoreCase(path)) return k;
            return null;
        }
    }

    private static String entryNameKey(String line) {
        if (line.startsWith("@=")) return "@";
        if (!line.startsWith("\"")) return null;
        int end = closingQuote(line);
        if (end == -1) return null;
        return line.substring(1, end).toLowerCase(Locale.ROOT);
    }

    private static Hive load(File f) throws IOException {
        Hive h = new Hive();
        if (!f.isFile()) return h;
        String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        String[] lines = text.split("\n", -1);
        Key key = null;
        Entry last = null;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (i == lines.length - 1 && l.isEmpty()) break;
            if (last != null && last.text.endsWith("\\")) { last.text += "\n" + l; continue; }
            if (l.startsWith("[")) {
                int end = l.lastIndexOf(']');
                key = new Key();
                key.header = l;
                key.path = end > 0 ? l.substring(1, end) : l.substring(1);
                h.keys.add(key);
                last = null;
                continue;
            }
            if (key == null) { h.head.add(l); continue; }
            if (l.isEmpty()) { last = null; continue; }
            last = new Entry(l.startsWith("#") ? null : entryNameKey(l), l);
            key.entries.add(last);
        }
        return h;
    }

    private static void save(Hive h, File f) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String l : h.head) sb.append(l).append('\n');
        for (Key k : h.keys) {
            sb.append('\n').append(k.header).append('\n');
            for (Entry e : k.entries) sb.append(e.text).append('\n');
        }
        File tmp = new File(f.getParentFile(), f.getName() + ".vntmp");
        Files.write(tmp.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static Key ensureKey(Hive h, String path, Result r) {
        Key k = h.find(path);
        if (k != null) return k;
        long now = System.currentTimeMillis();
        long ticks = (now + 86400L * (369 * 365 + 89) * 1000L) * 10000L;
        k = new Key();
        k.path = path;
        k.header = "[" + path + "] " + (now / 1000);
        k.entries.add(new Entry(null, String.format(Locale.ROOT, "#time=%x", ticks)));
        k.created = true;
        h.keys.add(k);
        h.modified = true;
        r.keysCreated++;
        return k;
    }

    private static void apply(Hive h, Op op, Result r) {
        switch (op.type) {
            case 2: ensureKey(h, op.key, r); break;
            case 3: {
                String prefix = op.key + "\\\\";
                boolean any = false;
                for (int i = h.keys.size() - 1; i >= 0; i--) {
                    String p = h.keys.get(i).path;
                    if (p.equalsIgnoreCase(op.key) || startsWithIgnoreCase(p, prefix)) { h.keys.remove(i); any = true; }
                }
                if (any) { r.keysDeleted++; h.modified = true; }
                break;
            }
            case 1: {
                Key k = h.find(op.key);
                if (k == null) break;
                String nk = op.name == null ? "@" : op.name.toLowerCase(Locale.ROOT);
                for (int i = 0; i < k.entries.size(); i++)
                    if (nk.equals(k.entries.get(i).nameKey)) { k.entries.remove(i); r.valuesDeleted++; h.modified = true; break; }
                break;
            }
            default: {
                Key k = ensureKey(h, op.key, r);
                String nk = op.name == null ? "@" : op.name.toLowerCase(Locale.ROOT);
                String text = (op.name == null ? "@" : "\"" + op.name + "\"") + "=" + op.value;
                boolean replaced = false;
                for (Entry e : k.entries)
                    if (nk.equals(e.nameKey)) { e.text = text; replaced = true; break; }
                if (!replaced) k.entries.add(new Entry(nk, text));
                r.valuesSet++;
                h.modified = true;
            }
        }
    }

    /** Every string value (REG_SZ, EXPAND_SZ, MULTI_SZ) the file would import, for {@link RegPathFix}. */
    public static List<String> stringValues(byte[] regFile) {
        List<String> values = new ArrayList<>();
        parse(decode(regFile), false, new Result(), s -> { values.add(s); return s; });
        return values;
    }

    public static Result importInto(byte[] regFile, boolean view32, File systemReg, File userReg) throws IOException {
        return importInto(regFile, view32, systemReg, userReg, UnaryOperator.identity());
    }

    /**
     * Imports reg file bytes into system.reg / user.reg (either may be missing = created empty is not done:
     * a missing hive is skipped with a warning). Originals are kept as {@code <name>.vnreg.bak}.
     * {@code strings} may rewrite string data (see {@link RegPathFix.Plan#apply}).
     */
    public static Result importInto(byte[] regFile, boolean view32, File systemReg, File userReg,
                                    UnaryOperator<String> strings) throws IOException {
        Result r = new Result();
        List<Op> ops = parse(decode(regFile), view32, r, strings);
        boolean needSystem = false, needUser = false;
        for (Op op : ops) { if (op.user) needUser = true; else needSystem = true; }
        Hive system = needSystem && systemReg.isFile() ? load(systemReg) : null;
        Hive user = needUser && userReg.isFile() ? load(userReg) : null;
        if (needSystem && system == null) r.warnings.add("system.reg not found; HKLM/HKCR entries skipped");
        if (needUser && user == null) r.warnings.add("user.reg not found; HKCU entries skipped");
        for (Op op : ops) {
            Hive h = op.user ? user : system;
            if (h == null) { r.skipped++; continue; }
            apply(h, op, r);
        }
        if (system != null && system.modified) {
            Files.copy(systemReg.toPath(), new File(systemReg.getPath() + ".vnreg.bak").toPath(), StandardCopyOption.REPLACE_EXISTING);
            save(system, systemReg);
        }
        if (user != null && user.modified) {
            Files.copy(userReg.toPath(), new File(userReg.getPath() + ".vnreg.bak").toPath(), StandardCopyOption.REPLACE_EXISTING);
            save(user, userReg);
        }
        return r;
    }
}
