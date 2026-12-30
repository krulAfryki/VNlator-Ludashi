package com.winlator.cmod;

import android.content.Context;
import android.content.SharedPreferences;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.OtherProgram;
import com.winlator.cmod.core.PlayClock;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;

/** A patch or installer run with "Run program" is not a game that was played. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class,
        shadows = com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow.class)
public class HelperRunPlaytimeTest {
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = XServerDisplayActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void call(Object target, String name) throws Exception {
        Method method = XServerDisplayActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private SharedPreferences played(boolean helper) throws Exception {
        XServerDisplayActivity activity = Robolectric.buildActivity(XServerDisplayActivity.class).get();
        Container container = new Container(1);
        container.setRootDir(new File(activity.getFilesDir(), "xuser-1"));
        File desktop = new File(activity.getCacheDir(), "g" + helper + ".desktop");
        try (FileOutputStream out = new FileOutputStream(desktop)) {
            out.write(("[Desktop Entry]\nName=setup.exe\nExec=wine D:\\setup.exe\n"
                    + (helper ? "\n[Extra Data]\n" + OtherProgram.EXTRA + "=1\n" : "")).getBytes("UTF-8"));
        }
        SharedPreferences prefs = activity.getSharedPreferences("playtime_" + helper, Context.MODE_PRIVATE);
        set(activity, "playtimePrefs", prefs);
        set(activity, "shortcut", new Shortcut(container, desktop));
        set(activity, "shortcutName", "setup.exe");
        Field clock = XServerDisplayActivity.class.getDeclaredField("playClock");
        clock.setAccessible(true);
        ((PlayClock) clock.get(activity)).start(System.currentTimeMillis() - 60_000);
        call(activity, "incrementPlayCount");
        call(activity, "savePlaytimeData");
        return prefs;
    }

    @Test public void aGameIsCounted() throws Exception {
        assertEquals(1, played(false).getInt("setup.exe_play_count", 0));
    }

    @Test public void aPatchIsNot() throws Exception {
        SharedPreferences prefs = played(true);
        assertEquals(0, prefs.getInt("setup.exe_play_count", 0));
        assertEquals(0L, prefs.getLong("setup.exe_playtime", 0));
    }
}
