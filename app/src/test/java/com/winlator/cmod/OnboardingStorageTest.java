package com.winlator.cmod;

import android.content.Intent;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = android.app.Application.class)
public class OnboardingStorageTest {
    public static class Refused extends OnboardingActivity {
        @Override
        boolean allFilesAllowed() {
            return false;
        }
    }

    /** Coming back from Android's "all files access" page without allowing it must not open that page again. */
    @Test
    public void refusingAllFilesAccessDoesNotReopenTheSettingsPage() {
        OnboardingActivity activity = Robolectric.buildActivity(Refused.class).get();
        activity.setTheme(R.style.AppTheme);
        activity.setContentView(new FrameLayout(activity));
        activity.onActivityResult(823, 0, (Intent) null);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        // The explanation is on the page: a view on top of the page's own.
        assertEquals(2, ((android.view.ViewGroup) activity.findViewById(android.R.id.content)).getChildCount());
    }
}
