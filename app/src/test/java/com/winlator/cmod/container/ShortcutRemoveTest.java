package com.winlator.cmod.container;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

public class ShortcutRemoveTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void theLinkGoesWithTheEntry() throws IOException {
        File entry = temp.newFile("Game v1.2.desktop");
        File link = temp.newFile("Game v1.2.lnk");
        File other = temp.newFile("Game v1.lnk");
        assertTrue(Shortcut.removeFiles(entry));
        assertFalse(entry.exists());
        assertFalse(link.exists());
        assertTrue(other.exists());
    }
}
