package com.winlator.cmod.core

import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.ThemedAlertHost
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the library says after a session of the plain desktop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class DesktopSessionEndTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            setContentView(android.widget.FrameLayout(this))
        }
    }

    private fun shows(durationMs: Long, crash: CrashWatch.Kind?): Boolean {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        LastSession.recordGuestExit(activity, null, null, durationMs, null, "", crash, "", null)
        LastSession.showIfAny(activity)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        val shown = ThemedAlertHost.isShowing()
        while (ThemedAlertHost.dismissTop()) shadowOf(android.os.Looper.getMainLooper()).idle()
        return shown
    }

    @Test fun aDesktopThatClosedAtOnceIsTold() = assertTrue(shows(5_000, null))

    @Test fun aLongDesktopSessionWithACrashedProgramIsNotCalledAQuickExit() =
        assertFalse(shows(1_800_000, CrashWatch.Kind.MEMORY))
}
