package com.winlator.cmod.ui.library

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.core.ExeFile
import com.winlator.cmod.core.LastStart
import com.winlator.cmod.core.MissingRuntime
import com.winlator.cmod.ui.UiStrings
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

/** The "Last start" card of the game page (VN_SHOTS=<dir> keeps a picture). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class, qualifiers = "w400dp-h800dp-port-xhdpi",
    shadows = [com.winlator.cmod.container.DisplayXPresentModeTest.GpuShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LastStartCardTest {
    class Host : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.AppTheme)
            super.onCreate(savedInstanceState)
            UiStrings.install(this)
            setContent {
                WinZTheme {
                    Surface {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            states.forEach { LastStartCard(shortcut, state = it) }
                        }
                    }
                }
            }
        }
    }

    companion object {
        lateinit var shortcut: Shortcut
        var states = emptyList<LastStartState>()
    }

    @Test fun loadsAndDraws() {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.filesDir, "container").apply { mkdirs() }
        val container = Container(1).apply { rootDir = root }
        val file = File(root, "Moon.desktop")
        file.writeText("[Desktop Entry]\nName=Moonlight Story\nExec=wine \"D:\\\\nowhere\\\\moon.exe\"\n")
        shortcut = Shortcut(container, file)
        assertNull(LastStartState.load(context, shortcut)) // nothing after a normal session

        val mfc = MissingRuntime.Suggestion("mfc140u.dll", "moon.exe", "vcredist2022_dll", "Visual C++ 2015-2022 runtime")
        LastStart.store(shortcut, LastStart.Report(LastStart.End.NO_WINDOW,
            LastStart.Facts(52, false, false, missing = mfc)))
        val loaded = LastStartState.load(context, shortcut)!!
        assertEquals(listOf(LastStart.Why.EXE_GONE, LastStart.Why.COMPONENT), loaded.reasons.map { it.why })
        assertNull(loaded.next) // another emulator would not bring the file back

        fun state(report: LastStart.Report, reasons: List<LastStart.Reason>, next: String = "") = LastStartState(report, reasons,
            if (next.isEmpty()) null else com.winlator.cmod.core.StartHelp.Setup("FEXCore", "a", "b"), next, false, false, null as ExeFile?)
        states = listOf(
            state(LastStart.Report(LastStart.End.NO_WINDOW, LastStart.Facts(52, false, false, missing = mfc)),
                listOf(LastStart.Reason(LastStart.Why.COMPONENT, mfc.label, mfc.dll))),
            state(LastStart.Report(LastStart.End.HUNG, LastStart.Facts(260, false, true)),
                listOf(LastStart.Reason(LastStart.Why.DDRAW)), "FEXCore, Compatibility"))
        com.winlator.cmod.ComposeQueue.wake()
        val activity = Robolectric.buildActivity(Host::class.java).setup().get()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
            Thread.sleep(50)
        }
        val view = activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        val dir = System.getProperty("vn.shots") ?: System.getenv("VN_SHOTS") ?: return
        File(dir, "last-start.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
