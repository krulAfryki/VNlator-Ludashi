package com.winlator.cmod.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import com.winlator.cmod.core.LogShare
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w800dp-h400dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LogPickerTest {
    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))

    @Test fun aHundredGamesInLandscape() {
        val activity = Robolectric.buildActivity(ThemedAlertHostTest.Host::class.java).setup().get()
        UiStrings.install(activity)
        val names = listOf("Ever17 - the out of infinity", "素晴らしき日々 ～不連続存在～ Full Voice HD Edition remaster", "Muv-Luv")
        val targets = List(100) { i ->
            val session = LogShare.Session(1_766_000_000_000L - i * 90_000_000L, emptyList())
            LogShare.Target.OfGame(names.getOrElse(i) { "Game $i" }, LogShare.Game(File("g$i"), List(1 + i % 4) { session }), null)
        } + LogShare.Target.Probe(1_765_000_000_000L, 40_000)
        ThemedAlertHost.custom(activity, true) { dismiss -> LogPicker(targets, dismiss) { } }
        settle()
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS")
        if (dir != null) {
            val view = activity.window.decorView
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(dir, "share-logs.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue(ThemedAlertHost.dismissTop())
        settle()
    }
}
