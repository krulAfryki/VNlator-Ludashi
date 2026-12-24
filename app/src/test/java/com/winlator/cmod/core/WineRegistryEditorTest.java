package com.winlator.cmod.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class WineRegistryEditorTest {
    private static final String HIVE = "WINE REGISTRY Version 2\n\n"
            + "[Software\\\\A] 1\n#time=1\n\"x\"=\"1\"\n\"bytes\"=hex:00,\\\n  11\n\n"
            + "[Software\\\\A\\\\B] 1\n#time=1\n\"y\"=dword:00000002\n";

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    private File hive(byte[] data) throws Exception {
        File file = folder.newFile();
        Files.write(file.toPath(), data);
        return file;
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
    }

    @Test public void editsValuesAndKeys() throws Exception {
        File file = hive(HIVE.getBytes(StandardCharsets.US_ASCII));
        try (WineRegistryEditor registry = new WineRegistryEditor(file)) {
            assertEquals("1", registry.getStringValue("Software\\A", "x"));
            assertEquals(Integer.valueOf(2), registry.getDwordValue("Software\\A\\B", "y"));
            assertNull(registry.getStringValue("Software\\A\\C", "x"));
            registry.setStringValue("Software\\A", "x", "ゴ \"q\"");
            registry.setDwordValue("Software\\A\\B", "z", 5);
            registry.setStringValue("Software\\A\\C", "new", "n");
            registry.removeValue("Software\\A", "bytes");
            assertEquals("ゴ \"q\"", registry.getStringValue("Software\\A", "x"));
            assertEquals("n", registry.getStringValue("Software\\A\\C", "new"));
        }
        String text = read(file);
        assertEquals(true, text.contains("[Software\\\\A] 1\n#time=1\n\"x\"=\"\\x30b4 \\\"q\\\"\"\n\n[Software\\\\A\\\\C]"));
        assertEquals(true, text.contains("\"y\"=dword:00000002\n\"z\"=dword:00000005"));
        assertEquals(1, folder.getRoot().listFiles().length);
    }

    /** A byte that is not UTF-8 must survive a rewrite of the file. */
    @Test public void keepsBytesItDoesNotEdit() throws Exception {
        byte[] data = (HIVE + "\"raw\"=\"\u0083\u0053\"\n").getBytes(StandardCharsets.ISO_8859_1);
        File file = hive(data);
        try (WineRegistryEditor registry = new WineRegistryEditor(file)) {
            registry.setStringValue("Software\\A", "x", "1");
        }
        assertArrayEquals(data, Files.readAllBytes(file.toPath()));
    }

    @Test public void noKeyIsCreatedWhenNotAsked() throws Exception {
        File file = hive(HIVE.getBytes(StandardCharsets.US_ASCII));
        try (WineRegistryEditor registry = new WineRegistryEditor(file)) {
            registry.setCreateKeyIfNotExist(false);
            registry.setDwordValue("Software\\Missing", "Start", 4);
        }
        assertEquals(HIVE, read(file));
    }
}
