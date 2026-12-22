package com.winlator.cmod.core;

/**
 * Decides which clipboard texts move between Android and the guest, so that a text served to the guest does not come
 * back and overwrite what the user copied on Android in the meantime.
 */
public final class ClipboardSync {
    private String lastServed;

    /** Android text given to the guest; returns it with Windows line ends. */
    public synchronized String serveToGuest(String androidText) {
        String text = androidText == null ? "" : normalize(androidText);
        lastServed = text;
        return text.replace("\n", "\r\n");
    }

    /**
     * Text the guest put on its clipboard. Returns what to write to the Android clipboard, or null to leave it:
     * empty, unchanged, or the Android text we gave the guest earlier coming back.
     */
    public synchronized String acceptFromGuest(String guestText, String androidText) {
        String text = normalize(guestText);
        if (text.isEmpty() || text.equals(lastServed)) return null;
        if (androidText != null && text.equals(normalize(androidText))) return null;
        lastServed = null;
        return text;
    }

    private static String normalize(String text) {
        return text.replace("\0", "").replace("\r\n", "\n");
    }
}
