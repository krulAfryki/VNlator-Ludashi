package com.winlator.cmod.container;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PublicDesktopTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void allUsersShortcutMovesToTheUsersDesktop() throws Exception {
        File users = folder.newFolder("users");
        File publicDesktop = new File(users, "Public/Desktop");
        File desktop = new File(users, "xuser/Desktop");
        assertTrue(publicDesktop.mkdirs());
        assertTrue(desktop.mkdirs());
        write(new File(publicDesktop, "ゲーム.lnk"), "new");
        write(new File(publicDesktop, "Old.lnk"), "public");
        write(new File(desktop, "Old.desktop"), "mine");
        write(new File(publicDesktop, "readme.url"), "x");

        ContainerManager.adoptPublicLinks(desktop);

        assertTrue(new File(desktop, "ゲーム.lnk").isFile());
        assertFalse(new File(publicDesktop, "ゲーム.lnk").exists());
        assertTrue(new File(publicDesktop, "Old.lnk").isFile());
        assertFalse(new File(desktop, "Old.lnk").exists());
        assertEquals(1, publicDesktop.list((dir, name) -> name.endsWith(".url")).length);
    }

    @Test
    public void nothingToDoWithoutAPublicDesktop() throws Exception {
        ContainerManager.adoptPublicLinks(new File(folder.getRoot(), "users/xuser/Desktop"));
    }

    private static void write(File file, String text) throws Exception {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }
}
