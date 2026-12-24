package com.winlator.cmod.xenvironment;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class SharedInstallTest {
    private static ImageFsInstaller.InstallationProgressListener record(List<String> out) {
        return new ImageFsInstaller.InstallationProgressListener() {
            @Override public void onProgress(int progress) { out.add("p" + progress); }
            @Override public void onFinished(boolean success) { out.add("done " + success); }
        };
    }

    @Test public void aRecreatedScreenJoinsTheRunningInstallation() {
        SharedInstall install = new SharedInstall();
        List<String> first = new ArrayList<>(), second = new ArrayList<>();
        assertTrue(install.start(record(first)));
        install.progress(40);
        assertFalse("must not unpack again", install.start(record(second)));
        install.progress(88);
        install.finish(true);
        assertEquals(java.util.Arrays.asList("p40"), first);
        assertEquals(java.util.Arrays.asList("p40", "p88", "p100", "done true"), second);
        assertTrue("a later retry installs again", install.start(record(first)));
    }
}
