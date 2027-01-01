package com.winlator.cmod.core

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.winlator.cmod.ui.RefreshRateSlider
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w360dp-h200dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PanelRefreshTest {
    private val rates = intArrayOf(60, 90, 120)

    @Test fun theChoiceIsAlwaysARateTheScreenHas() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication())
        fun chosen(rate: Int, has: IntArray = rates): Int {
            preferences.edit().putInt(PanelRefresh.PREF_KEY, rate).commit()
            return PanelRefresh.chosen(preferences, has)
        }
        assertEquals(0, PanelRefresh.chosen(preferences, rates))
        // The switch of older builds meant the highest rate, until the slider is used.
        preferences.edit().putBoolean("high_refresh_rate_mode", true).commit()
        assertEquals(120, PanelRefresh.chosen(preferences, rates))
        assertEquals(0, chosen(0))
        assertEquals(90, chosen(90))
        assertEquals(60, chosen(120, intArrayOf(60)))
        assertEquals(120, chosen(90, intArrayOf(60, 120)))
        assertEquals(0, chosen(90, intArrayOf()))
    }

    @Test fun drawsTheStops() {
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
            get().setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        }.setup().get()
        activity.setContent { WinZOverlayTheme { RefreshRateSlider(rates, 90) {} } }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        val view = activity.window.decorView
        val dir = System.getenv("VN_SHOTS") ?: return
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File(dir, "refresh.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
