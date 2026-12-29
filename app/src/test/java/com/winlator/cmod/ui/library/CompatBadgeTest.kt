package com.winlator.cmod.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.testlab.CompatCard
import com.winlator.cmod.testlab.CompatDb
import com.winlator.cmod.testlab.CompatLibrary
import com.winlator.cmod.testlab.MovieState
import com.winlator.cmod.testlab.TestStatus
import com.winlator.cmod.ui.theme.WinZTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The badges of the compatibility test mode on the library cards and the game page (VN_SHOTS=<dir> keeps pictures). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w400dp-h800dp-port-xhdpi",
    shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompatBadgeTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            val items = shortcuts.map {
                LibraryItem(it.file.path, it.file.path, it.name, "Container", null, null, null, null, false, 0L)
            }
            val callbacks = object : LibraryCallbacks {
                override fun onOpen(shortcutPath: String) {}
                override fun onRun(shortcutPath: String) {}
                override fun onGridViewChanged(gridView: Boolean) {}
                override fun onAction(shortcutPath: String, action: String) {}
                override fun onArtworkNeeded(shortcutPath: String, kind: String) {}
            }
            setContent {
                WinZTheme {
                    Surface {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items.forEach { CompactArtworkCard(it, callbacks) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items.take(2).forEach { Box(Modifier.width(150.dp)) { CoverArtworkCard(it, callbacks) } }
                            }
                            CompatCard(shortcuts[1])
                        }
                    }
                }
            }
        }
    }

    companion object { lateinit var shortcuts: List<Shortcut> }

    @Test fun drawsBadges() {
        val context = RuntimeEnvironment.getApplication()
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(CompatDb.PREF, true).commit()
        val root = File(context.filesDir, "container").apply { mkdirs() }
        val container = Container(1).apply { rootDir = root }
        shortcuts = listOf("Sabbat of the Witch", "White Album 2", "Unknown Game").mapIndexed { i, name ->
            val file = File(root, "$name.desktop")
            file.writeText("[Desktop Entry]\nName=$name\nExec=wine \"D:\\\\x$i\\\\game.exe\"\n")
            Shortcut(container, file)
        }
        shortcuts.forEach { CompatLibrary.register(context, it) }
        val db = CompatDb.of(context)
        db.mark(CompatDb.ref(shortcuts[0]), TestStatus.WORKS, MovieState.WORKS, "")
        db.mark(CompatDb.ref(shortcuts[1]), TestStatus.BROKEN, MovieState.BROKEN, "Black screen at the opening movie")
        // The badge says what the public list says; the marks are only this phone's.
        assertEquals(TestStatus.NOT_TESTED, db.statusFor(CompatDb.ref(shortcuts[2])).status)
        db.mark(CompatDb.ref(shortcuts[2]), TestStatus.WORKS, MovieState.UNKNOWN, "")
        assertEquals(TestStatus.NOT_TESTED, db.statusFor(CompatDb.ref(shortcuts[2])).status)
        assertEquals(TestStatus.WORKS, db.statusFor(CompatDb.ref(shortcuts[1])).status)
        assertEquals(listOf("Unknown Game", "White Album 2"), db.differences().map { it.phone.title })
        // A list that says the same takes the phone's result away, another one leaves it visible.
        val written = """{"schema":1,"games":[{"title":"Sabbat of the Witch","status":"works","movies":"works"},{"title":"Unknown Game","status":"works"},{"title":"White Album 2","status":"works"}]}"""
        db.listWritten(written, shortcuts.map(CompatDb::ref))
        assertNull(db.phoneResult(CompatDb.ref(shortcuts[2])))
        assertEquals(listOf("White Album 2"), db.differences().map { it.phone.title })
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            Thread.sleep(50)
        }
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        File(dir, "compat-badges.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
