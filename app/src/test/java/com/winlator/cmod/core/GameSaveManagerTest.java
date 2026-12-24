package com.winlator.cmod.core;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.DisplayXPresentModeTest;
import com.winlator.cmod.container.Shortcut;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(shadows = DisplayXPresentModeTest.GpuShadow.class)
public class GameSaveManagerTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void savesWrittenDuringTheSessionAreFoundWithoutANameMatch() throws Exception {
        File profile = temporary.newFolder();
        File save = new File(profile, "Documents/\u3071\u308c\u3063\u3068/\u307e\u3057\u308d/save/s01.dat");
        assertTrue(save.getParentFile().mkdirs());
        assertTrue(save.createNewFile());
        File old = new File(profile, "AppData/Roaming/Other/old.dat");
        assertTrue(old.getParentFile().mkdirs());
        assertTrue(old.createNewFile());
        assertTrue(old.setLastModified(1000));
        File temp = new File(profile, "AppData/Local/Temp/x.tmp");
        assertTrue(temp.getParentFile().mkdirs());
        assertTrue(temp.createNewFile());
        assertEquals(java.util.Collections.singletonList("Documents/\u3071\u308c\u3063\u3068/\u307e\u3057\u308d"),
                GameSaveManager.writtenSaveRoots(profile, 100000));
    }

    @Test public void customFoldersSurviveReloadAndRestoreProgramDataSaves() throws Exception {
        Shortcut shortcut = shortcut();
        File drive = new File(shortcut.container.getRootDir(), ".wine/drive_c");
        File source = new File(drive, "ProgramData/Game/Saves");
        assertTrue(source.mkdirs());
        File save = new File(source, "slot1.sav");
        byte[] contents = "test save".getBytes(StandardCharsets.UTF_8);
        Files.write(save.toPath(), contents);
        File destination = temporary.newFolder();
        GameSaveManager.setLocations(shortcut, "c:\\programdata\\game\\Saves", destination.getPath());

        Shortcut reloaded = new Shortcut(shortcut.container, shortcut.file);
        assertEquals("C:\\programdata\\game\\Saves", GameSaveManager.getSaveFolder(reloaded));
        assertEquals(new File(destination, shortcut.name), GameSaveManager.getGameDir(reloaded));
        GameSaveManager.BackupResult backup = GameSaveManager.backup(reloaded, true);
        assertTrue(backup.error, backup.ok);
        assertEquals(1, backup.fileCount);
        assertTrue(save.delete());
        assertTrue(GameSaveManager.restoreLatest(reloaded).ok);
        assertArrayEquals(contents, Files.readAllBytes(save.toPath()));
    }

    @Test public void legacyProfileArchiveStillRestoresWithCustomFolderConfigured() throws Exception {
        Shortcut shortcut = shortcut();
        GameSaveManager.setLocations(shortcut, "C:\\ProgramData\\Game", temporary.newFolder().getPath());
        File folder = GameSaveManager.getGameDir(shortcut);
        assertTrue(folder.mkdirs());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(new File(folder, "old.zip").toPath()))) {
            zip.putNextEntry(new ZipEntry("drive_c/users/olduser/Documents/Game/slot1.sav"));
            zip.write(42);
            zip.closeEntry();
        }
        assertEquals(1, GameSaveManager.restoreLatest(shortcut).fileCount);
        File restored = new File(shortcut.container.getRootDir(), ".wine/drive_c/users/xuser/Documents/Game/slot1.sav");
        assertArrayEquals(new byte[]{42}, Files.readAllBytes(restored.toPath()));
    }

    @Test public void backsUpAndRestoresSavesInTheGameFolder() throws Exception {
        File game = temporary.newFolder("GameDir");
        Files.write(new File(game, "Game.exe").toPath(), new byte[]{1});
        Files.write(new File(game, "data.xp3").toPath(), new byte[]{2});
        File save = new File(game, "SaveData/slot1.bin");
        assertTrue(save.getParentFile().mkdirs());
        Files.write(save.toPath(), new byte[]{7});
        Shortcut shortcut = shortcutFor(1, new File(game, "Game.exe"), temporary.newFolder().getPath());

        GameSaveManager.BackupResult first = GameSaveManager.backup(shortcut, true);
        assertTrue(first.error, first.ok);
        assertEquals(1, first.fileCount);
        assertFalse(first.wholeProfile);

        // Unchanged saves do not rotate; changed ones keep the previous generation.
        assertTrue(GameSaveManager.backup(shortcut, true).ok);
        assertEquals(1, GameSaveManager.listBackups(shortcut).size());
        Files.write(save.toPath(), new byte[]{8, 8});
        assertTrue(GameSaveManager.backup(shortcut, true).ok);
        File older = new File(GameSaveManager.getGameDir(shortcut), "auto-2.zip");
        assertTrue(older.isFile());

        Files.write(save.toPath(), new byte[]{9, 9, 9});
        assertTrue(GameSaveManager.restore(shortcut, older).ok);
        assertArrayEquals(new byte[]{7}, Files.readAllBytes(save.toPath()));
        // The overwritten saves are still there, but never chosen as the "latest" backup.
        File safety = GameSaveManager.listBackups(shortcut).stream().filter(GameSaveManager::isSafetyCopy).findFirst().get();
        assertFalse(GameSaveManager.isSafetyCopy(GameSaveManager.getLatestBackup(shortcut)));
        assertTrue(GameSaveManager.restore(shortcut, safety).ok);
        assertArrayEquals(new byte[]{9, 9, 9}, Files.readAllBytes(save.toPath()));
    }

    @Test public void theCopyMadeBeforeARestoreDoesNotRotateTheAutomaticBackups() throws Exception {
        File game = temporary.newFolder("Rotate");
        Files.write(new File(game, "Game.exe").toPath(), new byte[]{1});
        File save = new File(game, "SaveData/slot1.bin");
        assertTrue(save.getParentFile().mkdirs());
        Shortcut shortcut = shortcutFor(1, new File(game, "Game.exe"), temporary.newFolder().getPath());
        for (byte generation = 1; generation <= 3; generation++) {
            Files.write(save.toPath(), new byte[generation]);
            assertTrue(GameSaveManager.backup(shortcut, true).ok);
        }
        File folder = GameSaveManager.getGameDir(shortcut);
        File middle = new File(folder, "auto-2.zip");
        // The first restore creates before-restore.zip, the second one replaces it.
        assertTrue(GameSaveManager.restore(shortcut, middle).ok);
        Files.write(save.toPath(), new byte[9]);
        GameSaveManager.RestoreResult result = GameSaveManager.restore(shortcut, middle);
        assertTrue(result.error, result.ok);
        assertEquals("the chosen generation, not its neighbour", 2, Files.readAllBytes(save.toPath()).length);
        assertTrue(new File(folder, "auto-latest.zip").isFile());
        assertFalse(new File(folder, "auto-4.zip").exists());
    }

    @Test public void savingSettingsOfADeletedShortcutDoesNotBringItBack() throws Exception {
        Shortcut shortcut = shortcut();
        shortcut.putExtra("screenSize", "800x600");
        assertTrue(shortcut.file.delete());
        shortcut.saveData();
        assertFalse(shortcut.file.exists());
    }

    @Test public void sameTitleInTwoContainersUsesSeparateFolders() throws Exception {
        String destination = temporary.newFolder().getPath();
        File game = temporary.newFolder("Same");
        Files.write(new File(game, "Game.exe").toPath(), new byte[]{1});
        assertTrue(new File(game, "save").mkdir());
        Files.write(new File(game, "save/a").toPath(), new byte[]{1});
        Shortcut one = shortcutFor(1, new File(game, "Game.exe"), destination);
        Shortcut two = shortcutFor(2, new File(game, "Game.exe"), destination);
        assertTrue(GameSaveManager.backup(one, true).ok);
        assertNotEquals(GameSaveManager.getGameDir(one), GameSaveManager.getGameDir(two));
        assertTrue(one.file.delete());
        assertEquals("a reinstalled game finds its old backups", new File(destination, "Game"), GameSaveManager.getGameDir(two));
    }

    private Shortcut shortcutFor(int id, File exe, String destination) throws IOException {
        Container container = new Container(id);
        container.setRootDir(temporary.newFolder());
        assertTrue(new File(container.getRootDir(), ".wine/drive_c/users/xuser").mkdirs());
        File file = new File(container.getRootDir(), "Game.desktop");
        Files.write(file.toPath(), ("[Desktop Entry]\nName=Game\nExec=wine " + exe.getPath() + "\n").getBytes(StandardCharsets.UTF_8));
        Shortcut shortcut = new Shortcut(container, file);
        GameSaveManager.setLocations(shortcut, "", destination);
        return shortcut;
    }

    @Test public void rejectsTraversalAndOtherDrives() {
        for (String path : new String[]{"C:\\", "D:\\Game", "C:\\ProgramData\\..\\Game", "/ProgramData/Game"}) {
            assertThrows(IOException.class, () -> GameSaveManager.normalizeSaveFolder(path));
        }
    }

    private Shortcut shortcut() throws IOException {
        Container container = new Container(1);
        container.setRootDir(temporary.newFolder());
        File file = new File(container.getRootDir(), "Game.desktop");
        Files.write(file.toPath(), "[Desktop Entry]\nName=Game\nExec=wine Game.exe\n".getBytes(StandardCharsets.UTF_8));
        return new Shortcut(container, file);
    }
}
