package com.winlator.cmod.services;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

import com.winlator.cmod.XServerDisplayActivity;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class KeepAliveTest {
    private final Application app = RuntimeEnvironment.getApplication();

    @Test
    public void startsTheServiceOnlyWhenItMayShowItsNotification() {
        Shadows.shadowOf(app).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        assertFalse(NotificationService.startKeepAlive(app));
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        assertTrue(NotificationService.startKeepAlive(app));
        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertEquals(NotificationService.class.getName(), started.getComponent().getClassName());
    }

    /** A change that is not listed rebuilds the activity, which ends the game. */
    @Test
    public void noCommonConfigurationChangeRestartsTheGame() throws PackageManager.NameNotFoundException {
        int handled = app.getPackageManager()
                .getActivityInfo(new ComponentName(app, XServerDisplayActivity.class), 0).configChanges;
        int[] needed = {ActivityInfo.CONFIG_UI_MODE, ActivityInfo.CONFIG_SCREEN_SIZE, ActivityInfo.CONFIG_DENSITY,
                ActivityInfo.CONFIG_LOCALE, ActivityInfo.CONFIG_KEYBOARD, ActivityInfo.CONFIG_COLOR_MODE,
                ActivityInfo.CONFIG_FONT_WEIGHT_ADJUSTMENT, ActivityInfo.CONFIG_GRAMMATICAL_GENDER};
        for (int change : needed) assertEquals("config change 0x" + Integer.toHexString(change), change, handled & change);
    }
}
