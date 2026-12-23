package com.winlator.cmod.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h400dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemedAlertHostTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            setContentView(android.widget.FrameLayout(this).apply { setBackgroundColor(0xff305070.toInt()) })
        }
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    private fun shot(activity: ComponentActivity, name: String) {
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        java.io.File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun backClosesTheTopmostPopupOnly() {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        var exited = false
        assertFalse(ThemedAlertHost.dismissTop())
        ThemedAlertHost.confirm(activity, activity.getString(R.string.vn_exit_title, "Subahibi"), activity.getString(R.string.vn_exit_message),
            activity.getString(R.string.ui_exit), { exited = true }, true)
        settle()
        shot(activity, "exit")
        var picked = -1
        ThemedAlertHost.pick(activity, activity.getString(R.string.vn_ddraw_title),
            activity.getString(R.string.vn_ddraw_black, "Akatsuki no Goei Trinity") + " " + activity.getString(R.string.vn_ddraw_advice),
            listOf(ThemedAlertHost.Choice("cnc-ddraw", activity.getString(R.string.vn_ddraw_cnc)),
                ThemedAlertHost.Choice("dd7to9", activity.getString(R.string.vn_ddraw_dd7to9)),
                ThemedAlertHost.Choice("D7VK 2.2", activity.getString(R.string.vn_ddraw_d7vk))), 0,
            activity.getString(R.string.vn_ddraw_use_close), activity.getString(R.string.vn_ddraw_keep)) { picked = it }
        settle()
        shot(activity, "ddraw")
        assertTrue(ThemedAlertHost.isShowing())
        assertTrue(ThemedAlertHost.dismissTop())
        settle()
        assertTrue("the exit question is still there", ThemedAlertHost.isShowing())
        assertTrue(ThemedAlertHost.dismissTop())
        settle()
        assertFalse(ThemedAlertHost.isShowing())
        assertFalse(ThemedAlertHost.dismissTop())
        assertFalse(exited)
        assertEquals(-1, picked)
    }

    @Test fun allCoresFitWithoutScrolling() {
        assertEquals(8, cpuColumns(8, 520f))
        assertEquals(4, cpuColumns(8, 272f))
        assertEquals(5, cpuColumns(10, 300f))
        assertEquals(1, cpuColumns(1, 20f))
    }

    private fun showCores(name: String) {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        ThemedAlertHost.cpuPicker(activity, "Doki Doki Literature Club Plus.exe", List(8) { it > 5 }) { }
        settle()
        shot(activity, name)
        assertTrue(ThemedAlertHost.dismissTop())
        settle()
    }

    @Test fun coresInLandscape() = showCores("cpu-landscape")

    @Test @Config(qualifiers = "w360dp-h780dp-port-xhdpi") fun coresInPortrait() = showCores("cpu-portrait")

    @Test fun screenOffer() {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        ThemedAlertHost.pick(activity, activity.getString(R.string.vn_screen_title),
            activity.getString(R.string.vn_screen_message_window, "Slow Damage", "1280x720"),
            listOf(ThemedAlertHost.Choice(activity.getString(R.string.vn_screen_fit), activity.getString(R.string.vn_screen_fit_about)),
                ThemedAlertHost.Choice(activity.getString(R.string.vn_screen_larger, "1600x900"), activity.getString(R.string.vn_screen_larger_about))), 0,
            activity.getString(R.string.vn_screen_apply), activity.getString(R.string.vn_screen_keep)) { }
        settle()
        shot(activity, "screen")
        assertTrue(ThemedAlertHost.dismissTop())
        settle()
    }
}
