package com.winlator.cmod.core;

import com.winlator.cmod.widget.NativeX11View;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.xserver.XServer;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Types text into the game character by character, for scripts the game's US keyboard has no keys for
 * (name entry in Japanese). Each character is pressed as an X keysym.
 */
public final class TextInput {
    /** Games that read the keyboard once per frame need both states to last longer than one frame. */
    private static final int HOLD_MS = 25;
    private static final int KEYSYM_ENTER = 0xff0d;
    private static final ExecutorService typing = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "VnTextInput");
        thread.setDaemon(true);
        return thread;
    });

    private TextInput() {}

    /** X keysym of a character: Latin-1 as it is, everything else in the Unicode range. 0 = cannot be typed. */
    public static int keysym(int codePoint) {
        if (codePoint == '\n') return KEYSYM_ENTER;
        if (codePoint < 0x20 || codePoint >= 0x7f && codePoint < 0xa0) return 0;
        return codePoint < 0x100 ? codePoint : 0x01000000 | codePoint;
    }

    public static void type(XServer xServer, XServerRendererView view, String text) {
        if (xServer == null || text == null || text.isEmpty()) return;
        int[] codePoints = text.replace("\r\n", "\n").codePoints().toArray();
        typing.execute(() -> {
            try {
                for (int codePoint : codePoints) {
                    int keysym = keysym(codePoint);
                    if (keysym == 0) continue;
                    press(xServer, view, keysym, true);
                    Thread.sleep(HOLD_MS);
                    press(xServer, view, keysym, false);
                    Thread.sleep(HOLD_MS);
                }
            }
            catch (InterruptedException ignored) {
            }
        });
    }

    private static void press(XServer xServer, XServerRendererView view, int keysym, boolean down) {
        if (view instanceof NativeX11View) ((NativeX11View) view).injectKeysym(keysym, down);
        else xServer.injectKeysym(keysym, down);
    }
}
