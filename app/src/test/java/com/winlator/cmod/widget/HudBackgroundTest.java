package com.winlator.cmod.widget;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The HUD reads nothing while the app is not on screen: it used to sample /proc and the GPU until the app was killed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HudBackgroundTest {
    @Test public void samplingStopsWithTheWindowAndComesBack() {
        Context context = RuntimeEnvironment.getApplication();
        WinlatorHUD hud = new WinlatorHUD(context);
        hud.enableByUser();
        assertNotNull(ReflectionHelpers.getField(hud, "statsThread"));
        hud.dispatchWindowVisibilityChanged(View.GONE);
        assertNull(ReflectionHelpers.getField(hud, "statsThread"));
        hud.dispatchWindowVisibilityChanged(View.VISIBLE);
        assertNotNull(ReflectionHelpers.getField(hud, "statsThread"));
        hud.disableByUser(false);
        hud.dispatchWindowVisibilityChanged(View.VISIBLE);
        assertNull(ReflectionHelpers.getField(hud, "statsThread"));
    }
}
