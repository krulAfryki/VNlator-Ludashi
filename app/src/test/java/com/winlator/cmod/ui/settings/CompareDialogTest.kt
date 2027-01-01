package com.winlator.cmod.ui.settings

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.testlab.CompatDiff
import com.winlator.cmod.testlab.CompatEntry
import com.winlator.cmod.testlab.GameStatus
import com.winlator.cmod.testlab.MovieState
import com.winlator.cmod.testlab.TestStatus
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Draws the comparison of this phone with the public list; with VN_SHOTS=<dir> also as a PNG. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, qualifiers = "w800dp-h400dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompareDialogTest {
    @Test fun drawsBothSides() {
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
            get().setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        }.setup().get()
        val rows = listOf(
            CompatDiff(CompatEntry("Evenicle", status = TestStatus.WORKS, movies = MovieState.WORKS), GameStatus()),
            CompatDiff(CompatEntry("Chrono Clock", status = TestStatus.BROKEN, note = "Crash after the first window"), GameStatus(TestStatus.WORKS)))
        activity.setContent { WinZOverlayTheme { CompareDialog(rows, null, true, false, {}, {}, {}) } }
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
        val dialog = ShadowDialog.getLatestDialog()
        assertNotNull(dialog)
        val view = dialog.window!!.decorView
        val dir = System.getenv("VN_SHOTS") ?: return
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File(dir, "compare.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
