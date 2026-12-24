package com.winlator.cmod.core;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.xenvironment.ImageFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Per-game save discovery, backup and restore.
 *
 * Backups live beside the public artwork directories:
 *   /storage/emulated/0/Winlator/Saves/<Game Name>/
 *
 * Save locations are discovered under the Wine user's common save roots, then persisted in
 * save.json so discovery only has to succeed once. Automatic backups are intentionally scoped:
 * if no per-game root is known they do nothing instead of archiving the whole Wine profile.
 */
public final class GameSaveManager {
    private static final String TAG = "GameSaveManager";
    public static final String EXTRA_ENABLED = "gameSavesEnabled";
    public static final String EXTRA_AUTO_BACKUP = "autoSaveBackup";
    private static final String EXTRA_SAVE_FOLDER = "gameSaveFolder";
    private static final String EXTRA_BACKUP_LOCATION = "gameBackupLocation";
    private static final String CUSTOM_ENTRY_PREFIX = ".ludashi-save-folder/";
    public static final String PREF_ALL_SHORTCUTS = "game_saves_all_shortcuts";
    /** Saves kept next to the game's exe (most visual novels), relative to the game folder. */
    private static final String GAME_FOLDER_ENTRY_PREFIX = ".vnlator-game-folder/";
    private static final String AUTO_FILE = "auto-latest.zip";
    private static final int AUTO_GENERATIONS = 5;
    private static final String SAFETY_FILE = "before-restore.zip";
    private static final String OWNER_FILE = ".owner";
    private static final long MAX_GAME_FOLDER_SAVES = 256L * 1024 * 1024;
    private static final String MAP_FILE = "save.json";
    private static final String TEST_FILE = "before-test.zip";
    private static final String KEPT_TEST_PREFIX = "before-test-";
    private static final int KEEP_THRESHOLD = 50;

    private static final String[] SAVE_ROOTS = {
            "Documents/My Games",
            "Saved Games",
            "AppData/Roaming",
            "Documents",
            "AppData/Local",
            "AppData/LocalLow"
    };

    private static final String[] IDENTITY_ROOTS = {
            "AppData/Roaming/FLT",
            "AppData/Roaming/GSE Saves/settings"
    };

    /** Save folder names used by visual novel engines inside the game folder (lower case). */
    private static final Set<String> GAME_SAVE_DIRS = new HashSet<>(java.util.Arrays.asList(
            "save", "saves", "savedata", "save data", "save_data", "savefile", "savefiles", "sav", "userdata", "user"));

    private GameSaveManager() {}

    public static final class BackupResult {
        public final boolean ok;
        public final String path;
        public final int fileCount;
        public final boolean wholeProfile;
        public final String error;

        BackupResult(boolean ok, String path, int fileCount, boolean wholeProfile, String error) {
            this.ok = ok;
            this.path = path;
            this.fileCount = fileCount;
            this.wholeProfile = wholeProfile;
            this.error = error;
        }
    }

    public static final class RestoreResult {
        public final boolean ok;
        public final int fileCount;
        public final String error;

        RestoreResult(boolean ok, int fileCount, String error) {
            this.ok = ok;
            this.fileCount = fileCount;
            this.error = error;
        }
    }

    private static final class Candidate {
        final String relPath;
        final int score;

        Candidate(String relPath, int score) {
            this.relPath = relPath;
            this.score = score;
        }
    }

    public static File getGameDir(Shortcut shortcut) {
        String selected = shortcut.getExtra(EXTRA_BACKUP_LOCATION);
        if (!selected.isEmpty()) return ownFolder(shortcut, new File(selected, sanitize(shortcut.name)));
        return defaultGameDir(shortcut);
    }

    /**
     * Two installed games with the same title must not share a backup folder. The folder belongs to
     * the shortcut recorded in it as long as that shortcut exists; after a reinstall it is free again.
     */
    private static File ownFolder(Shortcut shortcut, File folder) {
        File owner = readOwner(folder);
        if (owner == null || owner.equals(shortcut.file.getAbsoluteFile()) || !owner.isFile()) return folder;
        return new File(folder.getParentFile(), folder.getName() + " [" + shortcut.container.id + "]");
    }

    private static File readOwner(File folder) {
        File file = new File(folder, OWNER_FILE);
        if (!file.isFile()) return null;
        String path = FileUtils.readString(file).trim();
        return path.isEmpty() ? null : new File(path);
    }

    static File defaultGameDir(Shortcut shortcut) {
        File root = new File(Environment.getExternalStorageDirectory(), "Winlator/Saves");
        File named = new File(root, sanitize(shortcut.name));
        if (!named.isDirectory() && (!shortcut.getExtra("gogGameId").isEmpty() || !shortcut.getExtra("ludashiStore").isEmpty())) {
            File legacy = new File(root, sanitize(FileUtils.getBasename(shortcut.file.getPath())));
            if (legacy.isDirectory()) return legacy;
        }
        return ownFolder(shortcut, named);
    }

    public static String getSaveFolder(Shortcut shortcut) {
        String path = shortcut.getExtra(EXTRA_SAVE_FOLDER);
        return path.isEmpty() ? "" : "C:\\" + path.replace('/', '\\');
    }

    public static String getBackupLocation(Shortcut shortcut) {
        return shortcut.getExtra(EXTRA_BACKUP_LOCATION);
    }

    public static void setLocations(Shortcut shortcut, String saveFolder, String backupLocation) throws IOException {
        String source = saveFolder.trim().isEmpty() ? "" : normalizeSaveFolder(saveFolder);
        if (!source.isEmpty()) {
            File directory = resolveSaveFolder(shortcut, source);
            if (directory.exists() && !directory.isDirectory()) throw new IOException("The save path is not a folder");
        }
        File destination = backupLocation.trim().isEmpty() ? null : new File(backupLocation).getCanonicalFile();
        if (destination != null && (!destination.isDirectory() || !destination.canWrite())) {
            throw new IOException("The backup folder is not writable");
        }
        shortcut.putExtra(EXTRA_SAVE_FOLDER, source.isEmpty() ? null : source);
        shortcut.putExtra(EXTRA_BACKUP_LOCATION, destination == null ? null : destination.getPath());
        shortcut.saveData();
    }

    static String normalizeSaveFolder(String input) throws IOException {
        String path = input.trim().replace('\\', '/');
        if (path.regionMatches(true, 0, "C:/", 0, 3)) path = path.substring(3);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..") || part.indexOf(':') >= 0
                    || part.indexOf(0) >= 0) throw new IOException("Enter a folder inside the C: drive");
        }
        return path;
    }

    private static File resolveSaveFolder(Shortcut shortcut, String source) throws IOException {
        File drive = new File(shortcut.container.getRootDir(), ".wine/drive_c").getCanonicalFile();
        File current = drive;
        for (String component : normalizeSaveFolder(source).split("/")) {
            File next = new File(current, component);
            if (!next.exists()) {
                File[] matches = current.listFiles((dir, name) -> name.equalsIgnoreCase(component));
                if (matches != null && matches.length == 1) next = matches[0];
            }
            current = next.getCanonicalFile();
            if (!current.getPath().startsWith(drive.getPath() + File.separator)) {
                throw new IOException("The save folder points outside the C: drive");
            }
        }
        return current;
    }

    private static File customSaveFolder(Shortcut shortcut) throws IOException {
        String source = shortcut.getExtra(EXTRA_SAVE_FOLDER);
        return source.isEmpty() ? null : resolveSaveFolder(shortcut, source);
    }

    public static boolean isEnabled(Shortcut shortcut) {
        return "1".equals(shortcut.getExtra(EXTRA_ENABLED, "0"));
    }

    public static void setEnabled(Shortcut shortcut, boolean enabled) {
        shortcut.putExtra(EXTRA_ENABLED, enabled ? "1" : "0");
        if (!enabled) shortcut.putExtra(EXTRA_AUTO_BACKUP, "0");
        shortcut.saveData();
    }

    public static boolean isAutoBackupEnabled(Shortcut shortcut) {
        return "1".equals(shortcut.getExtra(EXTRA_AUTO_BACKUP, "0"));
    }

    public static void setAutoBackupEnabled(Shortcut shortcut, boolean enabled) {
        shortcut.putExtra(EXTRA_AUTO_BACKUP, enabled ? "1" : "0");
        if (enabled) shortcut.putExtra(EXTRA_ENABLED, "1");
        shortcut.saveData();
    }

    public static boolean isGlobalAutoBackupEnabled(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(PREF_ALL_SHORTCUTS, false);
    }

    public static boolean shouldAutoBackup(Context context, Shortcut shortcut) {
        return isGlobalAutoBackupEnabled(context)
                || (isEnabled(shortcut) && isAutoBackupEnabled(shortcut));
    }

    public static File getLatestBackup(Shortcut shortcut) {
        for (File backup : listBackups(shortcut)) if (!isSafetyCopy(backup)) return backup;
        return null;
    }

    /** All backups of the game, newest first, including the copy made before the last restore. */
    public static List<File> listBackups(Shortcut shortcut) {
        File[] files = getGameDir(shortcut).listFiles((d, name) -> name.toLowerCase(Locale.ROOT).endsWith(".zip"));
        List<File> backups = files == null ? new ArrayList<>() : new ArrayList<>(java.util.Arrays.asList(files));
        backups.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        return backups;
    }

    public static boolean isSafetyCopy(File backup) {
        return backup.getName().equals(SAFETY_FILE) || backup.getName().equals(TEST_FILE)
                || backup.getName().startsWith(KEPT_TEST_PREFIX);
    }

    public static boolean isAutomatic(File backup) {
        return backup.getName().startsWith("auto-");
    }

    /** Folders and files next to the game's exe that look like saves, relative to the game folder. */
    static List<String> gameFolderSaves(File folder) {
        List<String> found = new ArrayList<>();
        File[] children = folder == null ? null : folder.listFiles();
        if (children == null) return found;
        for (File child : children) {
            String name = child.getName().toLowerCase(Locale.ROOT);
            if (child.isDirectory()) {
                if (GAME_SAVE_DIRS.contains(name)) found.add(child.getName());
                else if (name.equals("game") && new File(child, "saves").isDirectory()) found.add(child.getName() + "/saves");
            }
            else if (name.endsWith(".sav") || name.matches("save\\d+\\.dat") || name.equals("envdata")
                    // NScripter: read text and unlocked scenes.
                    || name.equals("kidoku.dat") || name.matches("nscr[fl]log\\.dat")) found.add(child.getName());
        }
        return found;
    }

    private static File gameFolder(Shortcut shortcut) {
        try {
            File folder = com.winlator.cmod.ui.library.GameStatsLoader.gameFolder(shortcut);
            if (folder == null || com.winlator.cmod.ui.library.GameStatsLoader.isBroadFolder(shortcut, folder)) return null;
            return folder.getCanonicalFile();
        }
        catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not resolve the game folder", e);
            return null;
        }
    }

    /** The found save locations inside the game folder as full paths, for display. */
    public static List<String> getGameFolderSaves(Shortcut shortcut) {
        List<String> paths = new ArrayList<>();
        if (!getSaveFolder(shortcut).isEmpty()) return paths;
        File folder = gameFolder(shortcut);
        for (String rel : gameFolderSaves(folder)) paths.add(new File(folder, rel).getPath());
        return paths;
    }

    public static List<String> getSaveRoots(Shortcut shortcut) {
        String selected = getSaveFolder(shortcut);
        if (!selected.isEmpty()) return Collections.singletonList(selected);
        List<String> remembered = loadMap(shortcut);
        if (!remembered.isEmpty()) return remembered;
        return rediscoverSaveRoots(shortcut);
    }

    public static List<String> rediscoverSaveRoots(Shortcut shortcut) {
        String selected = getSaveFolder(shortcut);
        if (!selected.isEmpty()) return Collections.singletonList(selected);
        List<String> roots = discover(shortcut);
        if (!roots.isEmpty()) saveMap(shortcut, roots);
        return roots;
    }

    public static BackupResult backup(Shortcut shortcut, boolean automatic) {
        return backup(shortcut, automatic, null);
    }

    private static BackupResult backup(Shortcut shortcut, boolean automatic, String fileName) {
        try {
            File custom = customSaveFolder(shortcut);
            File profile = profileDir(shortcut);
            if (custom != null && !custom.isDirectory()) {
                return new BackupResult(false, null, 0, false, "The configured save folder does not exist");
            }
            if (custom == null && !profile.isDirectory()) {
                return new BackupResult(false, null, 0, false, "Wine profile not found");
            }

            List<String> roots = custom == null ? getSaveRoots(shortcut) : Collections.emptyList();
            File gameFolder = custom == null ? gameFolder(shortcut) : null;
            List<String> gameSaves = gameFolderSaves(gameFolder);
            if (!gameSaves.isEmpty() && treeSize(gameFolder, gameSaves) > MAX_GAME_FOLDER_SAVES) {
                Log.w(TAG, "Save folders in " + gameFolder + " are too large to be saves only, skipped");
                gameSaves = Collections.emptyList();
            }
            boolean wholeProfile = custom == null && roots.isEmpty() && gameSaves.isEmpty();
            if (automatic && wholeProfile) {
                return new BackupResult(false, null, 0, false, "No per-game save location detected");
            }

            File gameDir = getGameDir(shortcut);
            File canonicalGameDir = gameDir.getCanonicalFile();
            if (custom != null && (canonicalGameDir.equals(custom)
                    || canonicalGameDir.getPath().startsWith(custom.getPath() + File.separator))) {
                return new BackupResult(false, null, 0, false, "The backup folder is inside the save folder");
            }
            if (!gameDir.exists() && !gameDir.mkdirs()) {
                return new BackupResult(false, null, 0, wholeProfile, "Could not create save folder");
            }

            if (readOwner(gameDir) == null || !shortcut.file.getAbsoluteFile().equals(readOwner(gameDir)))
                FileUtils.writeString(new File(gameDir, OWNER_FILE), shortcut.file.getAbsolutePath());

            File out = fileName != null ? new File(gameDir, fileName) : automatic
                    ? new File(gameDir, AUTO_FILE)
                    : new File(gameDir, sanitize(shortcut.name) + "_" + System.currentTimeMillis() + ".zip");
            File tmp = new File(gameDir, out.getName() + ".tmp");
            if (tmp.exists()) tmp.delete();

            List<String> effectiveRoots = wholeProfile || custom != null ? null : new ArrayList<>(roots);
            if (effectiveRoots != null) {
                for (String identityRoot : IDENTITY_ROOTS) {
                    if (new File(profile, identityRoot).exists() && !effectiveRoots.contains(identityRoot)) {
                        effectiveRoots.add(identityRoot);
                    }
                }
            }

            int count = 0;
            try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                count += writeZip(custom == null ? profile : custom, effectiveRoots, zos,
                        custom == null ? "" : CUSTOM_ENTRY_PREFIX);
                if (!gameSaves.isEmpty()) count += writeZip(gameFolder, gameSaves, zos, GAME_FOLDER_ENTRY_PREFIX);
            }
            catch (IOException e) {
                tmp.delete();
                throw e;
            }
            if (count == 0) {
                tmp.delete();
                return new BackupResult(false, null, 0, wholeProfile, "No save files to back up");
            }

            // Only the automatic backup rotates: the copy before a restore must leave the others where they are.
            if (automatic && fileName == null && out.isFile()) {
                // An unchanged save must not push older, different ones out of the rotation.
                if (contents(tmp).equals(contents(out))) {
                    tmp.delete();
                    return new BackupResult(true, out.getAbsolutePath(), count, wholeProfile, null);
                }
                rotateAutomatic(gameDir);
            }
            // renameTo replaces an existing file in one step, so the old backup survives a failure.
            if (!tmp.renameTo(out)) {
                boolean copied = FileUtils.copy(tmp, out);
                tmp.delete();
                if (!copied) return new BackupResult(false, null, count, wholeProfile, "Could not replace previous backup");
            }
            if (!out.isFile()) {
                return new BackupResult(false, null, count, wholeProfile, "Could not finish backup");
            }

            return new BackupResult(true, out.getAbsolutePath(), count, wholeProfile, null);
        } catch (Exception e) {
            Log.e(TAG, "Backup failed", e);
            return new BackupResult(false, null, 0, false,
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    /** auto-latest.zip → auto-2.zip → … → auto-5.zip; the oldest one is replaced. */
    private static void rotateAutomatic(File gameDir) {
        for (int i = AUTO_GENERATIONS; i >= 2; i--) {
            File from = new File(gameDir, i == 2 ? AUTO_FILE : "auto-" + (i - 1) + ".zip");
            if (from.isFile() && !from.renameTo(new File(gameDir, "auto-" + i + ".zip")))
                Log.w(TAG, "Could not keep the older backup " + from);
        }
    }

    /** File names with size and checksum, to compare two backups without unpacking them. */
    private static Map<String, String> contents(File zip) {
        Map<String, String> entries = new java.util.HashMap<>();
        try (java.util.zip.ZipFile file = new java.util.zip.ZipFile(zip)) {
            for (ZipEntry entry : Collections.list(file.entries()))
                entries.put(entry.getName(), entry.getSize() + ":" + entry.getCrc());
        }
        catch (IOException e) {
            entries.put("unreadable:" + zip.getName(), "");
        }
        return entries;
    }

    private static long treeSize(File base, List<String> relatives) {
        long size = 0;
        ArrayDeque<File> stack = new ArrayDeque<>();
        for (String rel : relatives) stack.add(new File(base, rel));
        while (!stack.isEmpty() && size <= MAX_GAME_FOLDER_SAVES) {
            File file = stack.removeLast();
            if (Files.isSymbolicLink(file.toPath())) continue;
            File[] children = file.listFiles();
            if (children != null) Collections.addAll(stack, children);
            else size += file.length();
        }
        return size;
    }

    public static RestoreResult restoreLatest(Shortcut shortcut) {
        return restore(shortcut, getLatestBackup(shortcut));
    }

    public static RestoreResult restore(Shortcut shortcut, File archive) {
        return restore(shortcut, archive, true);
    }

    /** The test mode's copy of the saves, taken before a game is started; named files are not rotated. */
    public static BackupResult backupBeforeTest(Shortcut shortcut) {
        File dir = getGameDir(shortcut);
        File old = new File(dir, TEST_FILE);
        // A copy that is still here was never restored: it may be all that is left of those saves.
        if (old.isFile()) {
            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new java.util.Date(old.lastModified()));
            File kept = new File(dir, KEPT_TEST_PREFIX + stamp + ".zip");
            for (int i = 2; kept.exists(); i++) kept = new File(dir, KEPT_TEST_PREFIX + stamp + "-" + i + ".zip");
            if (!old.renameTo(kept)) {
                return new BackupResult(false, null, 0, false, "An older copy of the saves could not be moved out of the way: " + old);
            }
        }
        return backup(shortcut, true, TEST_FILE);
    }

    /** Copies made before earlier tests that were never put back. */
    public static List<File> keptTestCopies(Shortcut shortcut) {
        List<File> kept = new ArrayList<>();
        for (File file : listBackups(shortcut)) if (file.getName().startsWith(KEPT_TEST_PREFIX)) kept.add(file);
        return kept;
    }

    /** The files in the places saves go to: the profile's save folders, the game folder's save entries, a chosen folder. */
    public static Set<String> saveFiles(Shortcut shortcut) {
        Set<String> found = new java.util.TreeSet<>();
        try {
            File custom = customSaveFolder(shortcut);
            if (custom != null) listFiles(custom, custom, "save folder/", found);
            File profile = profileDir(shortcut);
            for (String root : new String[]{"Documents", "Saved Games", "AppData/Roaming", "AppData/Local", "AppData/LocalLow"})
                listFiles(profile, new File(profile, root), "", found);
            File folder = gameFolder(shortcut);
            for (String rel : gameFolderSaves(folder)) listFiles(folder, new File(folder, rel), "game folder/", found);
        } catch (Exception e) {
            Log.w(TAG, "Could not list the save files", e);
        }
        return found;
    }

    private static void listFiles(File base, File start, String prefix, Set<String> out) {
        ArrayDeque<File> stack = new ArrayDeque<>();
        stack.add(start);
        while (!stack.isEmpty() && out.size() < 50_000) {
            File file = stack.removeLast();
            if (!file.exists() || Files.isSymbolicLink(file.toPath())) continue;
            if (file.isDirectory()) {
                String name = file.getName().toLowerCase(Locale.ROOT);
                if (name.equals("microsoft") || name.equals("temp") || name.equals("crashdumps")
                        || name.equals("dxvk") || name.equals("cache")) continue;
                File[] children = file.listFiles();
                if (children != null) Collections.addAll(stack, children);
            } else if (!file.getName().endsWith(".log")) {
                out.add(prefix + relative(base, file));
            }
        }
    }

    /** Puts the saves back after a test; the files the test wrote are not worth a safety copy. */
    public static RestoreResult restoreAfterTest(Shortcut shortcut, File archive) {
        return restore(shortcut, archive, false);
    }

    private static RestoreResult restore(Shortcut shortcut, File archive, boolean keepCurrent) {
        if (archive == null || !archive.isFile()) return new RestoreResult(false, 0, "No backup found");

        try {
            // The saves about to be overwritten stay available as before-restore.zip.
            if (keepCurrent && !isSafetyCopy(archive)) {
                BackupResult safety = backup(shortcut, true, SAFETY_FILE);
                if (!safety.ok) Log.w(TAG, "No copy of the current saves before the restore: " + safety.error);
            }
            File profile = profileDir(shortcut);
            if (!profile.exists() && !profile.mkdirs()) {
                return new RestoreResult(false, 0, "Could not create Wine profile");
            }
            File canonicalProfile = profile.getCanonicalFile();
            File customTarget = null;
            File gameTarget = null;
            int written = 0;

            try (ZipInputStream zis = new ZipInputStream(
                    new BufferedInputStream(new FileInputStream(archive)))) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    String name = entry.getName().replace('\\', '/');
                    boolean customEntry = name.startsWith(CUSTOM_ENTRY_PREFIX);
                    if (customEntry && customTarget == null) {
                        customTarget = customSaveFolder(shortcut);
                        if (customTarget == null) {
                            return new RestoreResult(false, written, "Set the save folder before restoring this backup");
                        }
                    }
                    boolean gameEntry = name.startsWith(GAME_FOLDER_ENTRY_PREFIX);
                    if (gameEntry && gameTarget == null) {
                        gameTarget = gameFolder(shortcut);
                        if (gameTarget == null) return new RestoreResult(false, written, "Game folder not found");
                    }
                    File target = customEntry ? customTarget : gameEntry ? gameTarget : canonicalProfile;
                    String rel = customEntry ? name.substring(CUSTOM_ENTRY_PREFIX.length())
                            : gameEntry ? name.substring(GAME_FOLDER_ENTRY_PREFIX.length()) : remapArchiveEntry(name);
                    if (rel == null || rel.isEmpty()) {
                        zis.closeEntry();
                        continue;
                    }

                    File out = new File(target, rel).getCanonicalFile();
                    if (!out.getPath().startsWith(target.getPath() + File.separator)) {
                        zis.closeEntry();
                        continue;
                    }

                    if (entry.isDirectory()) {
                        out.mkdirs();
                    } else {
                        if (!customEntry && !gameEntry && isIdentityPath(rel) && out.isFile()) {
                            zis.closeEntry();
                            continue;
                        }
                        File parent = out.getParentFile();
                        if (parent != null) parent.mkdirs();
                        File partial = new File(out.getPath() + ".vnrestore");
                        try (BufferedOutputStream bos = new BufferedOutputStream(new FileOutputStream(partial))) {
                            byte[] buffer = new byte[64 * 1024];
                            int read;
                            while ((read = zis.read(buffer)) != -1) bos.write(buffer, 0, read);
                        }
                        catch (IOException e) {
                            partial.delete();
                            throw e;
                        }
                        if (!partial.renameTo(out)) {
                            partial.delete();
                            throw new IOException("Could not replace " + out.getName());
                        }
                        written++;
                    }
                    zis.closeEntry();
                }
            }
            return new RestoreResult(true, written, null);
        } catch (Exception e) {
            Log.e(TAG, "Restore failed", e);
            return new RestoreResult(false, 0,
                    e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private static File profileDir(Shortcut shortcut) {
        return new File(shortcut.container.getRootDir(), ".wine/drive_c/users/" + ImageFs.USER);
    }

    private static int writeZip(File profile, List<String> roots, ZipOutputStream zos, String entryPrefix) throws IOException {
        List<File> starts = new ArrayList<>();
        if (roots == null) {
            starts.add(profile);
        } else {
            File profileCanon = profile.getCanonicalFile();
            String base = profileCanon.getPath() + File.separator;
            for (String rel : roots) {
                File f = new File(profileCanon, rel).getCanonicalFile();
                if ((f.getPath().equals(profileCanon.getPath()) || f.getPath().startsWith(base))
                        && f.exists()) starts.add(f);
            }
        }

        int count = 0;
        Set<String> seen = new HashSet<>();
        ArrayDeque<File> stack = new ArrayDeque<>(starts);
        while (!stack.isEmpty()) {
            File f = stack.removeLast();
            if (!f.exists() || Files.isSymbolicLink(f.toPath())) continue;
            String rel = relative(profile, f);
            if (f.isDirectory()) {
                if (isNoiseDir(rel)) continue;
                File[] children = f.listFiles();
                if (children != null) {
                    for (File child : children) stack.addLast(child);
                }
                continue;
            }
            if (isFrontendShortcut(rel)) continue;
            if (!seen.add(rel)) continue;

            zos.putNextEntry(new ZipEntry(entryPrefix + rel));
            try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(f))) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) zos.write(buffer, 0, read);
            }
            zos.closeEntry();
            count++;
        }
        return count;
    }

    /**
     * Engines that keep saves under a brand or Japanese title folder are not found by name. The
     * folders the game wrote to during this session are remembered for it instead.
     */
    public static void rememberSessionSaves(Shortcut shortcut, long sessionStartMillis) {
        if (!getSaveFolder(shortcut).isEmpty()) return;
        List<String> written = writtenSaveRoots(profileDir(shortcut), sessionStartMillis - 2000);
        if (written.isEmpty()) return;
        List<String> roots = new ArrayList<>(getSaveRoots(shortcut));
        for (String rel : written) if (!roots.contains(rel)) roots.add(rel);
        Collections.sort(roots);
        List<String> kept = new ArrayList<>();
        for (String rel : roots) {
            boolean nested = false;
            for (String parent : kept) if (rel.startsWith(parent + "/")) nested = true;
            if (!nested) kept.add(rel);
        }
        saveMap(shortcut, kept);
    }

    /** Folders (two levels below a save root: brand/title) with files changed since the given time. */
    static List<String> writtenSaveRoots(File profile, long since) {
        List<String> found = new ArrayList<>();
        ArrayDeque<File> stack = new ArrayDeque<>();
        for (String root : new String[]{"Documents", "Saved Games", "AppData/Roaming", "AppData/Local",
                "AppData/LocalLow"}) stack.add(new File(profile, root));
        while (!stack.isEmpty()) {
            File file = stack.removeLast();
            if (Files.isSymbolicLink(file.toPath())) continue;
            String rel = relative(profile, file);
            if (file.isDirectory()) {
                String name = file.getName().toLowerCase(Locale.ROOT);
                // Windows' and Wine's own folders, temporary files, shader caches.
                if (name.equals("microsoft") || name.equals("temp") || name.equals("crashdumps")
                        || name.equals("dxvk") || name.equals("cache")) continue;
                File[] children = file.listFiles();
                if (children != null) Collections.addAll(stack, children);
                continue;
            }
            if (file.lastModified() < since || file.getName().endsWith(".log")) continue;
            String[] parts = rel.split("/");
            int base = rel.startsWith("AppData/") || rel.startsWith("Documents/My Games/") ? 2 : 1;
            int keep = Math.min(parts.length - 1, base + 2);
            if (keep <= base) keep = parts.length; // a file directly in the save root
            String folder = String.join("/", java.util.Arrays.copyOf(parts, keep));
            if (!found.contains(folder)) found.add(folder);
        }
        return found;
    }

    private static List<String> loadMap(Shortcut shortcut) {
        File mapFile = new File(defaultGameDir(shortcut), MAP_FILE);
        if (!mapFile.isFile()) return Collections.emptyList();
        try {
            JSONObject json = new JSONObject(FileUtils.readString(mapFile));
            JSONArray arr = json.optJSONArray("roots");
            if (arr == null) return Collections.emptyList();
            File profile = profileDir(shortcut);
            List<String> valid = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                String rel = arr.optString(i, "");
                if (!rel.isEmpty() && new File(profile, rel).exists()) valid.add(rel);
            }
            return valid;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private static void saveMap(Shortcut shortcut, List<String> roots) {
        try {
            File dir = defaultGameDir(shortcut);
            dir.mkdirs();
            JSONObject json = new JSONObject();
            json.put("game", shortcut.name);
            json.put("roots", new JSONArray(roots));
            json.put("updatedAt", System.currentTimeMillis());
            FileUtils.writeString(new File(dir, MAP_FILE), json.toString(2));
        } catch (Exception e) {
            Log.w(TAG, "Could not persist save map", e);
        }
    }

    private static List<String> discover(Shortcut shortcut) {
        File profile = profileDir(shortcut);
        if (!profile.isDirectory()) return Collections.emptyList();

        List<String> identifiers = new ArrayList<>();
        addIdentifier(identifiers, shortcut.name);
        String exe = shortcut.path != null ? shortcut.path.replace('\\', '/') : "";
        int slash = exe.lastIndexOf('/');
        if (slash >= 0) exe = exe.substring(slash + 1);
        int dot = exe.lastIndexOf('.');
        if (dot > 0) exe = exe.substring(0, dot);
        addIdentifier(identifiers, exe);
        addIdentifier(identifiers, shortcut.wmClass);
        if (identifiers.isEmpty()) return Collections.emptyList();

        Map<String, Candidate> hits = new LinkedHashMap<>();
        for (String root : SAVE_ROOTS) {
            File rootDir = new File(profile, root);
            File[] first = rootDir.listFiles();
            if (first == null) continue;
            for (File d1 : first) {
                if (!d1.isDirectory()) continue;
                scoreCandidate(profile, d1, identifiers, hits);
                File[] second = d1.listFiles();
                if (second != null) {
                    for (File d2 : second) {
                        if (d2.isDirectory()) scoreCandidate(profile, d2, identifiers, hits);
                    }
                }
            }
        }

        List<Candidate> ranked = new ArrayList<>(hits.values());
        ranked.sort((a, b) -> Integer.compare(b.score, a.score));
        List<String> kept = new ArrayList<>();
        for (Candidate candidate : ranked) {
            boolean nested = false;
            for (String parent : kept) {
                if (candidate.relPath.equals(parent) || candidate.relPath.startsWith(parent + "/")) {
                    nested = true;
                    break;
                }
            }
            if (!nested) kept.add(candidate.relPath);
        }
        return kept;
    }

    private static void scoreCandidate(File profile, File dir, List<String> ids,
                                       Map<String, Candidate> out) {
        String candidateName = normalize(dir.getName());
        if (candidateName.isEmpty()) return;
        int best = 0;
        for (String id : ids) best = Math.max(best, score(id, candidateName));
        if (best < KEEP_THRESHOLD) return;

        String rel = relative(profile, dir);
        Candidate old = out.get(rel);
        if (old == null || best > old.score) out.put(rel, new Candidate(rel, best));
    }

    private static void addIdentifier(List<String> out, String raw) {
        String n = normalize(raw);
        if (!n.isEmpty() && !out.contains(n)) out.add(n);
    }

    private static String normalize(String value) {
        if (value == null) return "";
        String lower = value.toLowerCase(Locale.ROOT)
                .replace("®", "").replace("™", "").replace("©", "");
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString();
    }

    private static int score(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 100;
        if (a.contains(b) || b.contains(a)) return 70;

        int max = Math.max(a.length(), b.length());
        if (max > 0) {
            double ratio = 1.0 - (double) levenshtein(a, b) / max;
            if (ratio >= 0.85) return 50;
        }
        return 0;
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }

    private static String relative(File profile, File f) {
        String base = profile.getAbsolutePath();
        String path = f.getAbsolutePath();
        if (path.equals(base)) return "";
        String rel = path.substring(Math.min(path.length(), base.length()));
        while (rel.startsWith(File.separator)) rel = rel.substring(1);
        return rel.replace(File.separatorChar, '/');
    }

    private static boolean isNoiseDir(String rel) {
        String p = rel.replace('\\', '/').toLowerCase(Locale.ROOT);
        return p.equals("appdata/local/temp")
                || p.startsWith("appdata/local/temp/")
                || p.equals("appdata/local/crashdumps")
                || p.startsWith("appdata/local/crashdumps/");
    }

    private static boolean isFrontendShortcut(String rel) {
        String p = rel.replace('\\', '/').toLowerCase(Locale.ROOT);
        if (!p.startsWith("desktop/")) return false;
        return p.endsWith(".lnk") || p.endsWith(".desktop") || p.endsWith(".url");
    }

    private static boolean isIdentityPath(String rel) {
        String p = rel.replace('\\', '/');
        for (String root : IDENTITY_ROOTS) {
            if (p.equalsIgnoreCase(root) || p.toLowerCase(Locale.ROOT)
                    .startsWith(root.toLowerCase(Locale.ROOT) + "/")) return true;
        }
        return false;
    }

    private static String remapArchiveEntry(String raw) {
        if (raw == null) return null;
        String p = raw.replace('\\', '/');
        while (p.startsWith("/")) p = p.substring(1);
        if (p.isEmpty()) return null;

        String lower = p.toLowerCase(Locale.ROOT);
        if (lower.startsWith("drive_c/users/")) {
            String[] parts = p.split("/", 4);
            if (parts.length < 4) return null;
            p = parts[3];
        }
        if (p.equals("..") || p.startsWith("../") || p.contains("/../")) return null;
        return p;
    }

    private static String sanitize(String name) {
        if (name == null) return "Game";
        String safe = name.replaceAll("[/\\\\:*?\"<>|]", "_").trim();
        return safe.isEmpty() ? "Game" : safe;
    }
}
