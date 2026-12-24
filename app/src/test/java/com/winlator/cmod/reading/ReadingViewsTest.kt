package com.winlator.cmod.reading

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.xserver.Pointer
import com.winlator.cmod.xserver.XKeycode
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

/** Draws the reading controls; with VN_SHOTS=<dir> the pictures are written there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h360dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReadingViewsTest {
    class Host : AppCompatActivity() {
        lateinit var root: FrameLayout
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            root = FrameLayout(this).apply { setBackgroundColor(0xff305070.toInt()) }
            setContentView(root)
        }
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    private fun host(): Host {
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        UiStrings.install(activity)
        return activity
    }

    private fun shot(activity: Host, name: String) {
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        java.io.File(dir, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun bar(name: String, state: String) {
        val activity = host()
        val input = ReadingInput(Recorder())
        input.config = ReadingConfig.resolve(true, true, "BAR_QUICK_SAVE=F5;BAR_QUICK_LOAD=F9", "", "", "", "kirikiri")
        val quickBar = QuickBar(activity, activity.root, input, { }, state) { }
        settle()
        assertTrue(quickBar.view.width in 1..activity.root.width)
        assertTrue(quickBar.view.translationX + quickBar.view.width <= activity.root.width + 1)
        shot(activity, name)
    }

    @Test fun barLandscape() = bar("bar-landscape", "0.5,0,0")

    @Test fun barFolded() = bar("bar-folded", "1,0.5,1")

    @Test @Config(qualifiers = "w360dp-h780dp-port-xhdpi") fun barPortrait() = bar("bar-portrait", "0.5,0.7,0")

    private fun settings(name: String, open: Boolean) {
        val activity = host()
        activity.root.addView(ComposeView(activity).apply {
            setContent { WinZOverlayTheme { Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.padding(12.dp)) { ReadingControlsSettings(null, open) }
            } } }
        })
        settle()
        shot(activity, name)
    }

    @Test fun settingsLandscape() = settings("settings-landscape", false)

    @Test @Config(qualifiers = "w360dp-h1400dp-port-xhdpi") fun settingsPortrait() = settings("settings-portrait", true)

    /** What would have reached the game. */
    private class Recorder : ReadingInput.Target {
        val sent = ArrayList<String>()
        override fun key(key: XKeycode, down: Boolean) { sent.add("${key.name}${if (down) "+" else "-"}") }
        override fun button(button: Pointer.Button, down: Boolean) { sent.add("${button.name}${if (down) "+" else "-"}") }
    }

    private fun volume(code: Int, down: Boolean) = KeyEvent(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code)

    @Test fun volumeKeysAdvanceAndGoBack() {
        val game = Recorder()
        val input = ReadingInput(game)
        assertFalse("off by default", input.onVolumeKey(volume(KeyEvent.KEYCODE_VOLUME_DOWN, true)))
        input.config = ReadingConfig.resolve(true, false, null, "", "", "", null)
        assertTrue(input.onVolumeKey(volume(KeyEvent.KEYCODE_VOLUME_DOWN, true)))
        assertTrue(input.onVolumeKey(volume(KeyEvent.KEYCODE_VOLUME_DOWN, false)))
        assertTrue(input.onVolumeKey(volume(KeyEvent.KEYCODE_VOLUME_UP, true)))
        settle()
        assertEquals(listOf("KEY_ENTER+", "KEY_ENTER-", "BUTTON_SCROLL_UP+", "BUTTON_SCROLL_UP-"), game.sent.sortedBy { it.startsWith("BUTTON") })
        input.config = ReadingConfig.resolve(true, false, "VOLUME_UP=NONE", "", "", "", null)
        assertFalse(input.onVolumeKey(volume(KeyEvent.KEYCODE_VOLUME_UP, true)))
    }

    @Test fun ctrlStaysDownUntilLetGo() {
        val game = Recorder()
        val input = ReadingInput(game)
        input.config = ReadingConfig.resolve(true, false, null, "", "", "", null)
        input.start("finger", ReadingAction.CTRL_HOLD)
        input.perform(ReadingAction.CTRL_TOGGLE)
        input.stop("finger")
        assertEquals(listOf("KEY_CTRL_L+", "KEY_CTRL_L+"), game.sent)
        input.releaseAll()
        assertEquals("KEY_CTRL_L-", game.sent.last())
        assertFalse(input.ctrlLocked)
    }
}
