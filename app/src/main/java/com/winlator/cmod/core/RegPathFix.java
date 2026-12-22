package com.winlator.cmod.core;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the paths in a .reg file that point to the game's folder on another PC ("C:\Muv-Luv") and moves only
 * those to where the game is here ("D:\VisualNovels\Muv-Luv"). Every other path is left alone.
 *
 * A folder of the .reg counts as the game folder when
 *  - paths below it name things that exist at the same place in the real game folder
 *    ("C:\Muv-Luv\muvluv16.rio" and the game folder has muvluv16.rio), or
 *  - no folder qualifies that way and its last component is the game folder's name.
 * Never: drive roots, Windows, Program Files itself, Common Files, user documents/AppData, and folders whose
 * paths are already valid in this container. No Android dependencies (host-testable).
 */
public final class RegPathFix {
    private RegPathFix() {}

    /** A game of this container: its folder as Windows path ("D:\Games\X") and on disk. */
    public static final class Game {
        final String winDir;
        final File dir;
        public Game(String winDir, File dir) { this.winDir = trim(winDir.replace('/', '\\')); this.dir = dir; }
    }

    /** Old folder -> new folder; empty when nothing in the .reg points to a game folder. */
    public static final class Plan {
        public final Map<String, String> moves = new LinkedHashMap<>();
        public int values;
        public boolean isEmpty() { return moves.isEmpty(); }

        /** Applies the moves to a string value; only whole path components match, case is ignored. */
        public String apply(String value) {
            for (Map.Entry<String, String> e : moves.entrySet()) value = move(value, e.getKey(), e.getValue());
            return value;
        }
    }

    private static final Pattern PATH = Pattern.compile("(?<![A-Za-z0-9])[A-Za-z]:[\\\\/][^\"|<>*?;\\x00\\r\\n]*");
    // Names many programs have: they do not identify a game folder on their own.
    private static final Set<String> GENERIC = new HashSet<>(Arrays.asList("readme.txt", "readme.html", "license.txt",
        "setup.exe", "install.exe", "uninstall.exe", "uninst.exe", "unins000.exe", "autorun.inf", "autorun.exe",
        "config.ini", "setup.ini", "settings.ini", "launcher.exe", "steam_api.dll", "desktop.ini"));

    private static String trim(String path) {
        while (path.length() > 2 && path.endsWith("\\")) path = path.substring(0, path.length() - 1);
        return path;
    }

    private static String lower(String s) { return s.toLowerCase(Locale.ROOT); }

    /** True when the folder can never be a game's own folder. */
    static boolean isShared(String dir) {
        String[] p = lower(dir).split("\\\\");
        if (p.length < 2) return true;                                  // drive root
        String top = p[1];
        if (top.equals("windows") || top.equals("winnt") || top.equals("programdata")) return true;
        if (top.startsWith("program files")) return p.length == 2 || p[2].equals("common files");
        if (top.equals("users") || top.equals("documents and settings")) {
            if (p.length < 5) return true;                              // C:\Users\name\Desktop
            for (int i = 3; i < p.length; i++)
                if (p[i].startsWith("appdata") || p[i].equals("application data") || p[i].equals("local settings")
                        || p[i].equals("documents") || p[i].equals("my documents") || p[i].equals("saved games")) return true;
        }
        return false;
    }

    private static final class Disk {
        private final Map<File, Map<String, File>> cache = new HashMap<>();

        /** Case-insensitive lookup of a relative Windows path, or null. */
        File find(File dir, String rel) {
            for (String part : rel.split("\\\\")) {
                if (part.isEmpty()) continue;
                if (part.equals(".") || part.equals("..") || dir == null) return null;
                Map<String, File> names = cache.get(dir);
                if (names == null) {
                    names = new HashMap<>();
                    File[] files = dir.listFiles();
                    if (files != null) for (File f : files) names.put(lower(f.getName()), f);
                    cache.put(dir, names);
                }
                dir = names.get(lower(part));
            }
            return dir;
        }
    }

    private static String plain(String name) {
        StringBuilder sb = new StringBuilder();
        for (char c : lower(name).toCharArray()) if (Character.isLetterOrDigit(c)) sb.append(c);
        return sb.toString();
    }

    private static final class Evidence { int score; int here; }

    /**
     * @param values the string values of the .reg
     * @param drive  drive letter (lower case) -> folder on disk of this container, null when there is no such drive
     */
    public static Plan plan(List<String> values, List<Game> games, Function<String, File> drive) {
        Disk disk = new Disk();
        Set<String> paths = new LinkedHashSet<>();
        for (String v : values) {
            Matcher m = PATH.matcher(v);
            while (m.find()) paths.add(trim(m.group().replace('/', '\\').replaceAll("\\\\{2,}", "\\\\").trim()));
        }
        Map<String, String> best = new LinkedHashMap<>();
        int bestScore = 0;
        String bestGame = null;
        Set<String> seen = new HashSet<>();
        for (Game g : games) {
            if (!seen.add(lower(g.winDir)) || isShared(g.winDir)) continue;
            int[] score = new int[1];
            Map<String, String> moves = planFor(paths, g, drive, disk, score);
            if (score[0] > bestScore) { best = moves; bestScore = score[0]; bestGame = g.winDir; }
            else if (score[0] == bestScore && bestScore > 0 && !g.winDir.equalsIgnoreCase(bestGame)) best = new LinkedHashMap<>(); // ambiguous
        }
        Plan plan = new Plan();
        plan.moves.putAll(best);
        if (!plan.isEmpty()) for (String v : values) if (!plan.apply(v).equals(v)) plan.values++;
        return plan;
    }

    private static Map<String, String> planFor(Set<String> paths, Game g, Function<String, File> drive, Disk disk, int[] total) {
        Map<String, Evidence> roots = new LinkedHashMap<>();
        Map<String, String> spelling = new HashMap<>();
        for (String path : paths) {
            boolean valid = exists(path, drive, disk);
            for (int cut = path.lastIndexOf('\\'); cut > 2; cut = path.lastIndexOf('\\', cut - 1)) {
                String root = path.substring(0, cut);
                if (isShared(root) || within(root, g.winDir)) continue;
                File found = disk.find(g.dir, path.substring(cut + 1));
                if (found == null) continue;
                String key = lower(root);
                spelling.putIfAbsent(key, root);
                Evidence e = roots.computeIfAbsent(key, k -> new Evidence());
                e.score += found.isDirectory() || GENERIC.contains(lower(found.getName())) ? 1 : 2;
                if (valid) e.here++; else e.here--;
            }
        }
        String gameName = plain(g.winDir.substring(g.winDir.lastIndexOf('\\') + 1));
        for (Map.Entry<String, Evidence> e : roots.entrySet())
            if (plain(e.getKey().substring(e.getKey().lastIndexOf('\\') + 1)).equals(gameName)) e.getValue().score += 2;
        roots.values().removeIf(e -> e.score < 2 || e.here >= 0);

        // The name alone is enough only when no file says otherwise.
        if (roots.isEmpty() && gameName.length() >= 3) {
            for (String path : paths) {
                for (String dir = path; dir.length() > 3; dir = dir.substring(0, dir.lastIndexOf('\\'))) {
                    if (dir.lastIndexOf('\\') < 2) break;
                    if (!plain(dir.substring(dir.lastIndexOf('\\') + 1)).equals(gameName)) continue;
                    if (isShared(dir) || within(dir, g.winDir) || within(g.winDir, dir) || exists(dir, drive, disk)) continue;
                    spelling.putIfAbsent(lower(dir), dir);
                    roots.computeIfAbsent(lower(dir), k -> new Evidence()).score = 1;
                    break;
                }
            }
        }

        List<String> order = new ArrayList<>(roots.keySet());
        order.sort((a, b) -> roots.get(a).score != roots.get(b).score
            ? Integer.compare(roots.get(b).score, roots.get(a).score) : Integer.compare(b.length(), a.length()));
        Map<String, String> moves = new LinkedHashMap<>();
        for (String root : order) {
            boolean nested = false;
            for (String other : moves.keySet()) nested |= within(root, other) || within(other, root);
            if (nested) continue;
            moves.put(spelling.get(root), g.winDir);
            total[0] += roots.get(root).score;
        }
        return moves;
    }

    private static boolean exists(String path, Function<String, File> drive, Disk disk) {
        File root = drive.apply(lower(path.substring(0, 1)));
        return root != null && disk.find(root, path.substring(2)) != null;
    }

    /** True when path is dir or below it. */
    private static boolean within(String path, String dir) {
        String p = lower(path), d = lower(dir);
        return p.equals(d) || p.startsWith(d + "\\");
    }

    private static String move(String value, String from, String to) {
        StringBuilder rx = new StringBuilder("(?<![a-z0-9])");
        String[] parts = from.split("\\\\");
        for (int i = 0; i < parts.length; i++) rx.append(i > 0 ? "[\\\\/]+" : "").append(Pattern.quote(parts[i]));
        rx.append("(?=[\\\\/\"|;,\\x00\\r\\n]|\\s*$)");
        return Pattern.compile(rx.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(value).replaceAll(Matcher.quoteReplacement(to));
    }
}
