package com.winlator.cmod.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DesktopPathTest {
    /** An installer's .lnk becomes an entry: the path read back must be the one written, spaces included. */
    @Test public void spacesSurviveTheExecLine() {
        String path = "C:\\Program Files (x86)\\My Maker\\ゲーム 体験版\\Game.exe";
        assertEquals(path, StringUtils.unescape(StringUtils.escapeFileDOSPath(path)));
    }
}
