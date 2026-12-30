package com.winlator.cmod.container;

import android.graphics.Bitmap;
import android.os.Environment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

import static org.junit.Assert.*;

/** The library keeps every game's icon in memory: a large picture as icon is decoded small. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class, shadows = DisplayXPresentModeTest.GpuShadow.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShortcutIconTest {
    private Shortcut game(String name, int side) throws Exception {
        Container container = new Container(1);
        File root = new File(RuntimeEnvironment.getApplication().getFilesDir(), "xuser-1");
        container.setRootDir(root);
        File desktop = new File(container.getDesktopDir(), name + ".desktop");
        desktop.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(desktop)) {
            out.write("[Desktop Entry]\nName=x\nExec=wine D:\\x.exe\n".getBytes("UTF-8"));
        }
        File icon = new File(Environment.getExternalStorageDirectory(), "Winlator/icons/" + name + ".user.png");
        icon.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(icon)) {
            Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        return new Shortcut(container, desktop);
    }

    @Test public void aCoverSizedIconIsDecodedSmall() throws Exception {
        int side = game("large", 800).icon.getWidth();
        assertTrue("icon " + side + " px", side >= 192 && side < 384);
    }

    @Test public void anOrdinaryIconKeepsItsSize() throws Exception {
        assertEquals(256, game("small", 256).icon.getWidth());
    }
}
