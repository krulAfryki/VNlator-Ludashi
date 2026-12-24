package com.winlator.cmod.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class VnUpdatesListTest {
    @Test public void listsTheManifestWithoutWhatAaptDrops() {
        assertEquals(Arrays.asList("media/a.wmv", "vnprobe.exe"), VnUpdates.manifestList(Arrays.asList(
                "vnprobe/vnprobe.exe", "vnprobe/media/a.wmv", "vnprobe/media/.complete", "vnprobe/_x/b",
                "wine_patches/wine-11.9-arm64ec/lib/q.dll", "vnprobex/c").iterator(), "vnprobe"));
    }
}
