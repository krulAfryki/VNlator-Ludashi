package com.winlator.cmod.winhandler;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WinHandlerPacketsTest {
    @Test
    public void helperCommandsFitAndLongOnesDoNot() {
        int helper = "C:\\vnprobe\\vndisc.exe".length();
        assertTrue(WinHandlerPackets.fits(WinHandlerPackets.EXEC_HEADER, helper, 1));
        assertFalse(WinHandlerPackets.fits(WinHandlerPackets.EXEC_HEADER, helper, "e /data/user/0/com.example/files/discs/x/disc".length()));
        assertTrue(WinHandlerPackets.fits(WinHandlerPackets.EXEC_HEADER, 51, 0));
        assertFalse(WinHandlerPackets.fits(WinHandlerPackets.EXEC_HEADER, 52, 0));
        assertFalse(WinHandlerPackets.fits(WinHandlerPackets.EXEC_HEADER, Integer.MAX_VALUE, Integer.MAX_VALUE));
    }
}
